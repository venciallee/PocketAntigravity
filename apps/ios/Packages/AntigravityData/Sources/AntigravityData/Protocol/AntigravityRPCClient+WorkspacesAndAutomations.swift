import Foundation

/// Workspace/Project operations and Antigravity 2.0 native Automations sidecar RPCs.
extension AntigravityRPCClient {
    // MARK: - Workspace & Project Operations (`UE01`, `UE05`)

    public func getWorkspaceInfos(
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> [WorkspaceInfo] {
        let res = try await callUnaryJSON(
            method: "GetWorkspaceInfos",
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval
        )
        let items = res["workspaces"]?.arrayValue ?? res["workspaceInfos"]?.arrayValue ?? []
        return items.compactMap { item -> WorkspaceInfo? in
            guard let obj = item.objectValue else { return nil }
            guard let rawUri = obj["workspaceUri"]?.stringValue
                ?? obj["workspaceFolderAbsoluteUri"]?.stringValue else { return nil }
            if AntigravityCloudDetector.isGenericContainerURI(rawUri)
                || AntigravityCloudDetector.isPlaygroundScratchURI(rawUri) {
                return nil
            }
            let sourceHint = [obj["runtime"]?.stringValue, obj["source"]?.stringValue]
                .compactMap { $0 }
                .joined(separator: " ")
            let isCloud = (obj["isCloud"]?.boolValue ?? false)
                || AntigravityCloudDetector.isCloudWorkspaceURI(rawUri, sourceHint: sourceHint)
            let uri = AntigravityCloudDetector.normalizeWorkspaceURI(rawUri, isCloud: isCloud)
            guard !uri.isEmpty else { return nil }
            let fallbackName: String
            if uri.hasPrefix("cloud://") {
                let tail = uri.replacingOccurrences(of: "cloud://", with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                fallbackName = (tail as NSString).lastPathComponent.isEmpty ? tail : (tail as NSString).lastPathComponent
            } else if uri.contains("://"), let parsedURL = URL(string: uri), !parsedURL.lastPathComponent.isEmpty {
                fallbackName = parsedURL.lastPathComponent
            } else {
                fallbackName = (uri.replacingOccurrences(of: "file://", with: "") as NSString).lastPathComponent
            }
            let name = obj["displayName"]?.stringValue ?? fallbackName
            guard !AntigravityCloudDetector.isNoProjectSlug(name) else { return nil }
            let branch = obj["activeBranch"]?.stringValue ?? obj["gitBranch"]?.stringValue ?? "main"
            let files = obj["indexedFiles"]?.arrayValue?.compactMap(\.stringValue) ?? []
            let rawLocalProjectId: String? = [
                obj["localProjectId"]?.stringValue,
                obj["projectId"]?.stringValue,
                obj["project_id"]?.stringValue
            ].compactMap(Self.nonEmptyString).first.flatMap { pid in
                pid.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) == .orderedSame ? nil : pid
            }
            return WorkspaceInfo(
                workspaceUri: uri,
                displayName: name,
                activeBranch: branch,
                indexedFiles: files,
                isCloud: isCloud,
                localProjectId: isCloud ? nil : rawLocalProjectId,
                originInstanceUuid: instanceUuidOverride ?? resolvedInstanceUuid,
                originHostName: isCloud ? "Antigravity" : originHostName
            )
        }
    }

    public func createProjectWorkspace(draft: NewProjectDraft) async throws -> ProjectWorkspace {
        let isCloud = draft.runsOn == .cloud
        let slug = draft.resolvedProjectName()
        let effectiveGithubRepo: GitHubRepoItem? = {
            guard isCloud else { return nil }
            if draft.source == .noResource || draft.source == .driveFolder { return nil }
            return draft.selectedRepo
        }()
        let effectiveDriveLinks: [String] = {
            guard isCloud else { return [] }
            if draft.source == .noResource { return [] }
            if draft.source == .githubRepo && draft.driveResourceLinks.isEmpty { return [] }
            return draft.driveResourceLinks
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        }()
        let repoName = effectiveGithubRepo?.fullName ?? slug
        if channel == .cloudRelay && isCloud {
            let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
            let newProjectId = UUID().uuidString.lowercased()
            if !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("CreateProject") {
                let startTs = Date()
                let reqBytes = DirectOnePlatformCodec.encodeCreateProjectRequest(
                    projectId: newProjectId,
                    title: slug,
                    setupScript: draft.envSetupScript,
                    githubRepoFullName: effectiveGithubRepo?.fullName,
                    driveLinks: effectiveDriveLinks
                )
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "CreateProject",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0
                )
                switch res {
                case .ok(let payload):
                    let decoded = DirectOnePlatformCodec.decodeCreateProjectResponse(payload)
                    let finalId = decoded?.id ?? newProjectId
                    let finalName = decoded?.name ?? slug
                    let cloudUri = decoded?.workspaceUri ?? "cloud://\(repoName)"
                    let created = ProjectWorkspace(
                        id: finalId,
                        name: finalName,
                        pathDisplay: cloudUri,
                        workspaceUri: cloudUri,
                        runtime: .cloud,
                        hostName: "Antigravity",
                        activeBranch: decoded?.activeBranch ?? effectiveGithubRepo?.defaultBranch ?? "main",
                        cloudProjectId: finalId,
                        originInstanceUuid: nil
                    )
                    cachedCloudProjectsById[finalId] = created
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudProject(directCloud) create OK id=\(String(finalId.prefix(24))) t=\(ms)ms")
                    return created
                case .notFound(let detail):
                    if !allowDesktopFallback {
                        throw makeDirectCloudRPCError(operation: "create project", reason: detail)
                    }
                case .unavailable(let reason):
                    if !allowDesktopFallback {
                        throw makeDirectCloudRPCError(
                            operation: "create project",
                            reason: reason,
                            timedOut: reason == "timeout"
                        )
                    }
                }
            } else if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "create project", reason: "disabled")
            }

            var projectObj: [String: JSONValue] = [
                "id": .string(newProjectId),
                "name": .string(slug),
                "backendType": .string("BACKEND_TYPE_REMOTE_AICODE")
            ]
            var resourceEntries: [JSONValue] = []
            if let repo = effectiveGithubRepo {
                resourceEntries.append(
                    .object([
                        "remoteResource": .object([
                            "type": .string("github"),
                            "name": .string(repo.fullName),
                            "displayName": .string(repo.fullName)
                        ])
                    ])
                )
            }
            for link in effectiveDriveLinks {
                resourceEntries.append(
                    .object([
                        "remoteResource": .object([
                            "type": .string("google_drive"),
                            "name": .string(link),
                            "displayName": .string(link)
                        ])
                    ])
                )
            }
            if !resourceEntries.isEmpty {
                projectObj["projectResources"] = .object(["resources": .array(resourceEntries)])
            }
            if !draft.envSetupScript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                projectObj["envSetupScript"] = .string(draft.envSetupScript)
            }
            let res = try await callUnaryJSON(
                method: "CreateProject",
                body: [
                    "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                    "project": .object(projectObj)
                ]
            )
            let returnedProj = res["project"]?.objectValue
            let finalId = Self.nonEmptyString(returnedProj?["id"]?.stringValue) ?? newProjectId
            let finalName = Self.nonEmptyString(returnedProj?["name"]?.stringValue) ?? slug
            let cloudUri = "cloud://\(repoName)"
            let created = ProjectWorkspace(
                id: finalId,
                name: finalName,
                pathDisplay: cloudUri,
                workspaceUri: cloudUri,
                runtime: .cloud,
                hostName: "Antigravity",
                activeBranch: effectiveGithubRepo?.defaultBranch ?? "main",
                cloudProjectId: finalId,
                originInstanceUuid: resolvedInstanceUuid
            )
            cachedCloudProjectsById[finalId] = created
            return created
        }

        let targetInstanceOverride: String? = isCloud
            ? nil
            : Self.nonEmptyString(draft.targetHostId)
        let resolvedHostName: String = {
            if isCloud { return "Antigravity" }
            let explicit = draft.targetHostName.trimmingCharacters(in: .whitespacesAndNewlines)
            return explicit.isEmpty ? (targetHostName.isEmpty ? initialHostName : targetHostName) : explicit
        }()
        let trimmedFolder = isCloud ? "" : draft.localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines)
        let folderUri: String? = (!isCloud && !trimmedFolder.isEmpty)
            ? RemoteFolderPathUtils.pathToFileUri(trimmedFolder)
            : nil

        // Real Antigravity Desktop LanguageServerService uses `CreateProject` (`BACKEND_TYPE_LOCAL`).
        // Try it first and fall back to Companion Bridge `CreateProjectWorkspace` only on 404/501/unimplemented.
        if !isCloud {
            let newProjectId = UUID().uuidString.lowercased()
            var projectObj: [String: JSONValue] = [
                "id": .string(newProjectId),
                "name": .string(slug),
                "backendType": .string("BACKEND_TYPE_LOCAL")
            ]
            if let folderUri {
                projectObj["projectResources"] = .object([
                    "resources": .array([
                        .object(["folderUri": .string(folderUri)])
                    ])
                ])
            }
            do {
                let res = try await callUnaryJSON(
                    method: "CreateProject",
                    body: [
                        "backend": .string("BACKEND_TYPE_LOCAL"),
                        "project": .object(projectObj)
                    ],
                    instanceUuidOverride: targetInstanceOverride
                )
                let returnedProj = res["project"]?.objectValue
                let finalId = Self.nonEmptyString(returnedProj?["id"]?.stringValue) ?? newProjectId
                let finalName = Self.nonEmptyString(returnedProj?["name"]?.stringValue) ?? slug
                let resolvedUri = folderUri ?? draft.resolvedLocalWorkspaceURI(slug: slug)
                let resolvedPath = !trimmedFolder.isEmpty
                    ? RemoteFolderPathUtils.fileUriToPath(resolvedUri)
                    : draft.resolvedLocalPathDisplay(slug: slug)
                return ProjectWorkspace(
                    id: finalId,
                    name: finalName,
                    pathDisplay: resolvedPath,
                    workspaceUri: resolvedUri,
                    runtime: draft.runsOn,
                    hostName: resolvedHostName,
                    activeBranch: "main",
                    localProjectId: finalId,
                    originInstanceUuid: targetInstanceOverride ?? resolvedInstanceUuid
                )
            } catch {
                if !Self.isMethodUnimplementedError(error) {
                    throw error
                }
            }
        }

        var body: [String: JSONValue] = [
            "name": .string(slug),
            "runtime": .string(isCloud ? "cloud" : "local")
        ]
        if isCloud {
            body["source"] = .string(draft.source.rawValue)
            body["repository"] = .string(repoName)
            if !effectiveDriveLinks.isEmpty {
                body["googleDriveLinks"] = .array(effectiveDriveLinks.map(JSONValue.string))
            }
            if !draft.uploadedFilePaths.isEmpty {
                body["uploadedFilePaths"] = .array(draft.uploadedFilePaths.map(JSONValue.string))
            }
            if !draft.envSetupScript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                body["envSetupScript"] = .string(draft.envSetupScript)
            }
        } else {
            if !trimmedFolder.isEmpty {
                body["folderPath"] = .string(trimmedFolder)
            }
        }
        let res = try await callUnaryJSON(
            method: "CreateProjectWorkspace",
            body: body,
            instanceUuidOverride: targetInstanceOverride
        )
        let workspaceUri = res["workspaceUri"]?.stringValue
            ?? (isCloud ? "cloud://\(repoName)" : (folderUri ?? draft.resolvedLocalWorkspaceURI(slug: slug)))
        return ProjectWorkspace(
            id: slug,
            name: slug,
            pathDisplay: isCloud ? "cloud://\(repoName)" : draft.resolvedLocalPathDisplay(slug: slug),
            workspaceUri: workspaceUri,
            runtime: draft.runsOn,
            hostName: resolvedHostName,
            activeBranch: effectiveGithubRepo?.defaultBranch ?? "main",
            originInstanceUuid: isCloud ? nil : (targetInstanceOverride ?? resolvedInstanceUuid)
        )
    }

    // MARK: - Remote Directory Browser RPCs (`GetLocalUserInfo`, `ReadDir`, `StatUri`, `CreateDirectory`)

    /// Queries the target desktop host's home directory via `LanguageServerService/GetLocalUserInfo`.
    /// Returns `nil` when unimplemented so callers can gracefully fall back to `/`.
    public func fetchRemoteHomeDirectory(instanceUuidOverride: String? = nil) async throws -> String? {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        do {
            let res = try await callUnaryJSON(
                method: "GetLocalUserInfo",
                body: [:],
                instanceUuidOverride: targetUuid,
                timeoutInterval: 8.0
            )
            let rawUri = Self.nonEmptyString(res["homeDirUri"]?.stringValue)
                ?? Self.nonEmptyString(res["home_dir_uri"]?.stringValue)
            return rawUri.map { RemoteFolderPathUtils.fileUriToPath($0) }
        } catch {
            if Self.isMethodUnimplementedError(error) {
                return nil
            }
            throw error
        }
    }

    /// Lists immediate subdirectories of `pathOrUri` on the target desktop host via `LanguageServerService/ReadDir`.
    /// Mirrors Antigravity Browser's `InteractiveFolderPicker` (directories only, excluding `.`, `..`, and self).
    public func readRemoteDirectory(
        pathOrUri: String,
        instanceUuidOverride: String? = nil
    ) async throws -> [RemoteDirectoryEntry] {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        let res = try await callUnaryJSON(
            method: "ReadDir",
            body: [
                "uri": .string(requestUri),
                "userInitiated": .bool(true)
            ],
            instanceUuidOverride: targetUuid,
            timeoutInterval: 10.0
        )
        let entries = res["entries"]?.arrayValue ?? []
        let mapped: [RemoteDirectoryEntry] = entries.compactMap { elem in
            guard let obj = elem.objectValue else { return nil }
            let rawType = obj["fileType"] ?? obj["file_type"]
            guard Self.isDirectoryFileType(rawType) else { return nil }
            guard let entryUri = Self.nonEmptyString(obj["uri"]?.stringValue) else { return nil }
            let entryPath = RemoteFolderPathUtils.fileUriToPath(entryUri)
            let entryName = RemoteFolderPathUtils.basename(of: entryUri)
            guard !entryName.isEmpty, entryName != ".", entryName != "..", entryPath != normalizedPath else {
                return nil
            }
            return RemoteDirectoryEntry(
                uri: entryUri,
                path: entryPath,
                name: entryName,
                isDirectory: true
            )
        }
        return mapped.sorted { lhs, rhs in
            if lhs.isHidden != rhs.isHidden {
                return !lhs.isHidden
            }
            return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
        }
    }

    /// Checks whether `pathOrUri` exists and is a directory on the target desktop host via `LanguageServerService/StatUri`.
    public func resolveRemotePathStat(
        pathOrUri: String,
        instanceUuidOverride: String? = nil
    ) async throws -> RemotePathStat {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        do {
            let res = try await callUnaryJSON(
                method: "StatUri",
                body: [
                    "uri": .string(requestUri),
                    "userInitiated": .bool(true)
                ],
                instanceUuidOverride: targetUuid,
                timeoutInterval: 8.0
            )
            let rawType = res["fileType"] ?? res["file_type"]
            let returnedUri = Self.nonEmptyString(res["normalizedUri"]?.stringValue)
                ?? Self.nonEmptyString(res["normalized_uri"]?.stringValue)
                ?? requestUri
            return RemotePathStat(
                exists: true,
                isDirectory: Self.isDirectoryFileType(rawType),
                normalizedUri: returnedUri,
                path: RemoteFolderPathUtils.fileUriToPath(returnedUri)
            )
        } catch {
            if Self.isMissingFilesystemPathError(error) {
                return RemotePathStat(
                    exists: false,
                    isDirectory: false,
                    normalizedUri: requestUri,
                    path: normalizedPath
                )
            }
            throw error
        }
    }

    /// Creates a new directory on the target desktop host via `LanguageServerService/CreateDirectory`.
    public func createRemoteDirectory(
        pathOrUri: String,
        instanceUuidOverride: String? = nil
    ) async throws -> String {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        _ = try await callUnaryJSON(
            method: "CreateDirectory",
            body: ["uri": .string(requestUri)],
            instanceUuidOverride: targetUuid,
            timeoutInterval: 10.0
        )
        return normalizedPath
    }

    internal static func isDirectoryFileType(_ value: JSONValue?) -> Bool {
        guard let value else { return false }
        if let intVal = value.intValue {
            return intVal == 2
        }
        if let strVal = value.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
            return strVal == "2" || strVal == "FILE_TYPE_DIRECTORY" || strVal == "DIRECTORY"
        }
        return false
    }

    internal static func isMissingFilesystemPathError(_ error: Error) -> Bool {
        if case let AntigravityRPCError.httpError(code, body) = error {
            if ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: code, body: body) {
                return false
            }
            let lower = body.lowercased()
            return lower.contains("not_found")
                || lower.contains("no such file")
                || lower.contains("enoent")
                || lower.contains("does not exist")
                || lower.contains("cannot find the path")
                || lower.contains("cannot find the file")
        }
        let lower = error.localizedDescription.lowercased()
        if lower.contains("unimplemented") || lower.contains("unknown method") || lower.contains("method not found") {
            return false
        }
        return lower.contains("not_found")
            || lower.contains("no such file")
            || lower.contains("enoent")
            || lower.contains("does not exist")
            || lower.contains("cannot find the path")
            || lower.contains("cannot find the file")
    }

    public func openWorkspaceInFinder(workspaceUri: String) async throws {
        _ = try await callUnaryJSON(
            method: "OpenWorkspaceInFinder",
            body: ["workspaceUri": .string(workspaceUri)]
        )
    }


    // MARK: - Automations RPC (`UE06` — Native Antigravity 2.0 Sidecars)

    internal static func isMethodUnimplementedError(_ error: Error) -> Bool {
        guard case let AntigravityRPCError.httpError(code, body) = error else { return false }
        return ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: code, body: body)
    }

    public static func parseInt64Millis(_ value: JSONValue?) -> Int64? {
        guard let value else { return nil }
        switch value {
        case .int(let i):
            return Int64(i)
        case .double(let d):
            return Int64(d)
        case .string(let s):
            return Int64(s.trimmingCharacters(in: .whitespacesAndNewlines))
        default:
            return nil
        }
    }

    internal static func normalizeSidecarStatus(_ value: JSONValue?) -> String {
        guard let value else { return "UNSPECIFIED" }
        if let raw = value.stringValue?.uppercased() {
            if raw.contains("RUNNING") { return "RUNNING" }
            if raw.contains("STOPPED") { return "STOPPED" }
            if raw.contains("ERROR") { return "ERRORED" }
            if raw.contains("BACKOFF") { return "BACKOFF" }
            if raw.contains("STARTING") { return "STARTING" }
            return raw
        }
        if let code = value.intValue {
            switch code {
            case 1: return "RUNNING"
            case 2: return "STOPPED"
            case 3: return "ERRORED"
            case 4: return "BACKOFF"
            case 5: return "STARTING"
            default: return "UNSPECIFIED"
            }
        }
        return "UNSPECIFIED"
    }

    internal static func normalizeLocalWorkspaceUriKey(_ rawUri: String) -> String {
        let trimmed = rawUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let withScheme = trimmed.hasPrefix("/") ? "file://\(trimmed)" : trimmed
        if AntigravityCloudDetector.isCloudWorkspaceURI(withScheme)
            || AntigravityCloudDetector.isGenericContainerURI(withScheme)
            || AntigravityCloudDetector.isPlaygroundScratchURI(withScheme) {
            return ""
        }
        let decoded = (withScheme.removingPercentEncoding ?? withScheme)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return decoded.lowercased()
    }

    internal static func extractLocalWorkspaceBasename(_ normalizedUri: String) -> String {
        let clean = normalizedUri
            .replacingOccurrences(of: "file://", with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let base = (clean as NSString).lastPathComponent.trimmingCharacters(in: .whitespacesAndNewlines)
        return (!base.isEmpty && !AntigravityCloudDetector.isNoProjectSlug(base)) ? base : ""
    }

    internal static func extractLocalProjectFolderUri(from projObj: [String: JSONValue]) -> String? {
        if projObj["isCloud"]?.boolValue == true || projObj["cloud"]?.boolValue == true {
            return nil
        }
        for metaKey in ["runtime", "environment", "executionEnvironment", "hostType", "projectType", "target"] {
            let v = (projObj[metaKey]?.stringValue ?? "").lowercased()
            if !v.isEmpty && ["cloud", "remote", "jetski", "vm", "github"].contains(where: { v.contains($0) }) {
                return nil
            }
        }
        let resources: [JSONValue] = projObj["projectResources"]?.objectValue?["resources"]?.arrayValue
            ?? projObj["projectResources"]?.arrayValue
            ?? projObj["resources"]?.arrayValue
            ?? []
        for entry in resources {
            guard let resObj = entry.objectValue else { continue }
            guard let folderObj = resObj["gitFolder"]?.objectValue
                ?? resObj["localFolder"]?.objectValue
                ?? resObj["workspaceFolder"]?.objectValue else {
                continue
            }
            let candidate = [
                folderObj["folderUri"]?.stringValue,
                folderObj["workspaceUri"]?.stringValue,
                folderObj["path"]?.stringValue
            ].compactMap(Self.nonEmptyString).first
            if let candidate {
                let normalized = normalizeLocalWorkspaceUriKey(candidate)
                if !normalized.isEmpty {
                    return normalized
                }
            }
        }
        let topLevel = [
            projObj["folderUri"]?.stringValue,
            projObj["workspaceUri"]?.stringValue,
            projObj["path"]?.stringValue
        ].compactMap(Self.nonEmptyString).first
        if let topLevel {
            let normalized = normalizeLocalWorkspaceUriKey(topLevel)
            if !normalized.isEmpty {
                return normalized
            }
        }
        return nil
    }

    internal func recordObservedLocalProjects(
        workspaces: [WorkspaceInfo],
        summaries: [CascadeSummary],
        defaultInstanceUuid: String? = nil
    ) {
        for s in summaries where !s.isCloud {
            guard let pid = Self.nonEmptyString(s.localProjectId),
                  pid.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) != .orderedSame else {
                continue
            }
            let normUri = Self.normalizeLocalWorkspaceUriKey(s.workspaceUri)
            guard !normUri.isEmpty else { continue }
            let hostKey = capabilityHostKey(for: s.originInstanceUuid ?? defaultInstanceUuid)
            let uriKey = "\(hostKey)|\(normUri)"
            if let prevDate = observedLocalProjectUpdatedAtByHostAndUri[uriKey], s.updatedAt < prevDate {
                continue
            }
            cachedLocalProjectIdByHostAndUri[uriKey] = pid
            observedLocalProjectUpdatedAtByHostAndUri[uriKey] = s.updatedAt
            let base = Self.extractLocalWorkspaceBasename(normUri)
            if !base.isEmpty {
                cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] = pid
            }
        }
        for ws in workspaces where !ws.isCloud {
            guard let pid = Self.nonEmptyString(ws.localProjectId),
                  pid.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) != .orderedSame else {
                continue
            }
            let normUri = Self.normalizeLocalWorkspaceUriKey(ws.workspaceUri)
            guard !normUri.isEmpty else { continue }
            let hostKey = capabilityHostKey(for: ws.originInstanceUuid ?? defaultInstanceUuid)
            let uriKey = "\(hostKey)|\(normUri)"
            if cachedLocalProjectIdByHostAndUri[uriKey] == nil {
                cachedLocalProjectIdByHostAndUri[uriKey] = pid
            }
            let base = Self.extractLocalWorkspaceBasename(normUri)
            if !base.isEmpty && cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] == nil {
                cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] = pid
            }
        }
    }

    internal func enrichLocalWorkspacesFromCache(
        _ workspaces: [WorkspaceInfo],
        defaultInstanceUuid: String? = nil
    ) -> [WorkspaceInfo] {
        workspaces.map { ws in
            guard !ws.isCloud, (ws.localProjectId ?? "").isEmpty else { return ws }
            let normUri = Self.normalizeLocalWorkspaceUriKey(ws.workspaceUri)
            guard !normUri.isEmpty else { return ws }
            let hostKey = capabilityHostKey(for: ws.originInstanceUuid ?? defaultInstanceUuid)
            let base = Self.extractLocalWorkspaceBasename(normUri)
            let lowerName = ws.displayName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let matched = cachedLocalProjectIdByHostAndUri["\(hostKey)|\(normUri)"]
                ?? (!base.isEmpty ? cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] : nil)
                ?? (!lowerName.isEmpty ? cachedLocalProjectIdByHostAndName["\(hostKey)|\(lowerName)"] : nil)
            guard let matched else { return ws }
            var copy = ws
            copy.localProjectId = matched
            return copy
        }
    }

    internal func evictLocalProjectId(_ projectId: String, instanceUuidOverride: String? = nil) {
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        let prefix = "\(hostKey)|"
        cachedLocalProjectIdByHostAndUri = cachedLocalProjectIdByHostAndUri.filter { key, value in
            !(key.hasPrefix(prefix) && value == projectId)
        }
        cachedLocalProjectIdByHostAndName = cachedLocalProjectIdByHostAndName.filter { key, value in
            !(key.hasPrefix(prefix) && value == projectId)
        }
        lastLocalProjectFetchAtByHost.removeValue(forKey: hostKey)
    }

    internal func resolveLocalProjectIdForWorkspace(
        _ workspaceUri: String,
        instanceUuidOverride: String? = nil
    ) async -> String? {
        let normUri = Self.normalizeLocalWorkspaceUriKey(workspaceUri)
        guard !normUri.isEmpty else { return nil }
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        let uriKey = "\(hostKey)|\(normUri)"
        let base = Self.extractLocalWorkspaceBasename(normUri)
        let nameKey = !base.isEmpty ? "\(hostKey)|\(base)" : nil

        let hasAuthoritativeIndex = lastLocalProjectFetchAtByHost[hostKey].map {
            Date().timeIntervalSince($0) < 30.0
        } ?? false
        if hasAuthoritativeIndex,
           let cachedExact = cachedLocalProjectIdByHostAndUri[uriKey],
           !cachedExact.isEmpty {
            return cachedExact
        }

        await ensureLocalProjectIndex(
            instanceUuidOverride: instanceUuidOverride,
            forceRefresh: false,
            timeoutInterval: 6.0
        )
        return cachedLocalProjectIdByHostAndUri[uriKey]
            ?? (nameKey.flatMap { cachedLocalProjectIdByHostAndName[$0] })
    }

    /// Refreshes local Antigravity Desktop `Project.id <-> Project.name <-> folderUri` mapping via
    /// `ListProjects({})` + bounded-parallel `ReadProject`.
    internal func ensureLocalProjectIndex(
        instanceUuidOverride: String? = nil,
        forceRefresh: Bool = false,
        timeoutInterval: TimeInterval = 6.0
    ) async {
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        if let profile = capabilityProfilesByHost[hostKey],
           profile.isMethodKnownUnsupported("ListProjects") {
            return
        }
        if !forceRefresh,
           let lastHost = lastLocalProjectFetchAtByHost[hostKey],
           Date().timeIntervalSince(lastHost) < 30.0 {
            return
        }
        if !forceRefresh,
           instanceUuidOverride == nil,
           let last = lastLocalProjectFetchAt,
           lastLocalProjectFetchAtByHost[hostKey] != nil,
           Date().timeIntervalSince(last) < 30.0,
           !cachedLocalProjectNameById.isEmpty {
            return
        }
        guard let listResp = try? await callUnaryJSON(
            method: "ListProjects",
            body: [:],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval
        ) else {
            // Do not negative-cache transient timeouts or network failures for 30s;
            // unsupported 501 hosts are already recorded in `capabilityProfilesByHost`.
            return
        }
        let ids = (listResp["projectIds"] ?? listResp["project_ids"])?.arrayValue?.compactMap(\.stringValue).filter({
            !$0.isEmpty && !AntigravityCloudDetector.isNoProjectSlug($0)
        }) ?? []
        guard !ids.isEmpty else {
            lastLocalProjectFetchAtByHost[hostKey] = Date()
            return
        }

        struct ResolvedLocalProject: Sendable {
            let id: String
            let name: String
            let normalizedFolderUri: String?
            let updatedAt: Date
        }

        let targetIds = Array(ids.prefix(64))
        let batchSize = 4
        var idx = 0
        var resolvedEntries: [ResolvedLocalProject] = []
        while idx < targetIds.count {
            let batch = Array(targetIds[idx..<min(idx + batchSize, targetIds.count)])
            idx += batchSize
            let resolvedBatch: [ResolvedLocalProject] = await withTaskGroup(of: ResolvedLocalProject?.self) { group in
                for pid in batch {
                    group.addTask {
                        guard let readResp = try? await self.callUnaryJSON(
                            method: "ReadProject",
                            body: ["id": .string(pid)],
                            instanceUuidOverride: instanceUuidOverride,
                            timeoutInterval: timeoutInterval
                        ),
                        let projObj = readResp["project"]?.objectValue else {
                            return nil
                        }
                        let resolvedId = Self.nonEmptyString(projObj["id"]?.stringValue) ?? pid
                        let name = Self.nonEmptyString(projObj["name"]?.stringValue) ?? resolvedId
                        let folderUri = Self.extractLocalProjectFolderUri(from: projObj)
                        let updatedAt = [
                            Self.parseProtoTimestamp(projObj["updatedTime"]),
                            Self.parseProtoTimestamp(projObj["lastModifiedTime"]),
                            Self.parseProtoTimestamp(projObj["createdTime"])
                        ].compactMap { $0 }.max() ?? .distantPast
                        return ResolvedLocalProject(
                            id: resolvedId,
                            name: name,
                            normalizedFolderUri: folderUri,
                            updatedAt: updatedAt
                        )
                    }
                }
                var out: [ResolvedLocalProject] = []
                for await item in group {
                    if let item { out.append(item) }
                }
                return out
            }
            resolvedEntries.append(contentsOf: resolvedBatch)
        }
        var bestReadByUri: [String: ResolvedLocalProject] = [:]
        var idsByNormUri: [String: Set<String>] = [:]
        for entry in resolvedEntries {
            cachedLocalProjectNameById[entry.id] = entry.name
            cachedLocalProjectIdByName[entry.name.lowercased()] = entry.id
            if let normUri = entry.normalizedFolderUri, !normUri.isEmpty {
                idsByNormUri[normUri, default: []].insert(entry.id)
                if let existing = bestReadByUri[normUri] {
                    if entry.updatedAt >= existing.updatedAt {
                        bestReadByUri[normUri] = entry
                    }
                } else {
                    bestReadByUri[normUri] = entry
                }
            }
        }
        for (normUri, entry) in bestReadByUri {
            let uriKey = "\(hostKey)|\(normUri)"
            let existingObservedId = cachedLocalProjectIdByHostAndUri[uriKey]
            let matchingIdsForUri = idsByNormUri[normUri] ?? []
            let hasActiveObserved = existingObservedId != nil
                && matchingIdsForUri.contains(existingObservedId!)
                && observedLocalProjectUpdatedAtByHostAndUri[uriKey] != nil
            let chosenId = hasActiveObserved ? existingObservedId! : entry.id
            cachedLocalProjectIdByHostAndUri[uriKey] = chosenId
            let base = Self.extractLocalWorkspaceBasename(normUri)
            if !base.isEmpty && (cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] == nil || !hasActiveObserved) {
                cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] = chosenId
            }
            let lowerName = entry.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if !lowerName.isEmpty && (cachedLocalProjectIdByHostAndName["\(hostKey)|\(lowerName)"] == nil || !hasActiveObserved) {
                cachedLocalProjectIdByHostAndName["\(hostKey)|\(lowerName)"] = chosenId
            }
        }
        if !resolvedEntries.isEmpty {
            let now = Date()
            lastLocalProjectFetchAtByHost[hostKey] = now
            lastLocalProjectFetchAt = now
        }
    }

    /// Decodes a single `exa.cortex_pb.SidecarStatusInfo` JSON object into an `AutomationItem`.
    /// Returns `nil` for pure auxiliary Web UI panel sidecars (`hasWebUi: true`) or bundled non-schedule sidecars.
    public static func decodeSidecarStatusInfo(
        _ obj: [String: JSONValue],
        projectNameById: [String: String] = [:],
        originInstanceUuid: String? = nil,
        now: Date = Date()
    ) -> AutomationItem? {
        guard let sidecarId = nonEmptyString(obj["sidecarId"]?.stringValue)
            ?? nonEmptyString(obj["sidecar_id"]?.stringValue)
            ?? nonEmptyString(obj["id"]?.stringValue) else {
            return nil
        }

        let cfg = obj["config"]?.objectValue ?? [:]
        let uiCfg = obj["uiConfig"]?.objectValue ?? obj["ui_config"]?.objectValue
            ?? cfg["uiConfig"]?.objectValue ?? cfg["ui_config"]?.objectValue
        let uiViews = uiCfg?["views"]?.arrayValue ?? []
        let hasWebUI = (cfg["hasWebUi"]?.boolValue ?? cfg["has_web_ui"]?.boolValue ?? false) || !uiViews.isEmpty
        let isBundled = obj["isBundled"]?.boolValue ?? obj["is_bundled"]?.boolValue ?? false

        let builtin = (nonEmptyString(cfg["builtin"]?.stringValue) ?? nonEmptyString(obj["builtin"]?.stringValue) ?? "").lowercased()
        let command = nonEmptyString(cfg["command"]?.stringValue) ?? ""
        let args = cfg["args"]?.arrayValue?.compactMap(\.stringValue) ?? []
        let invokesAgentApi = args.count >= 3 && args.contains("agentapi") && args.contains("new-conversation")
        let isSchedule = (builtin == "schedule") || invokesAgentApi

        // Exclude Auxiliary Pane Web UI widgets and internal bundled daemons unless they are scheduled automations.
        if !isSchedule && (hasWebUI || isBundled) {
            return nil
        }

        let displayName = nonEmptyString(cfg["displayName"]?.stringValue)
            ?? nonEmptyString(cfg["display_name"]?.stringValue)
            ?? nonEmptyString(obj["name"]?.stringValue)
            ?? sidecarId
        let descriptionText = nonEmptyString(cfg["description"]?.stringValue)
            ?? nonEmptyString(obj["description"]?.stringValue)
            ?? ""

        let statusNorm = normalizeSidecarStatus(obj["status"])
        let lastError = nonEmptyString(obj["lastError"]?.stringValue) ?? nonEmptyString(obj["last_error"]?.stringValue)

        let userCfg = obj["userConfig"]?.objectValue ?? obj["user_config"]?.objectValue
        let userProjectId = nonEmptyString(userCfg?["projectId"]?.stringValue) ?? nonEmptyString(userCfg?["project_id"]?.stringValue)
        let allProjects = userCfg?["allProjects"]?.boolValue ?? userCfg?["all_projects"]?.boolValue ?? false
        let configDisabled = cfg["disabled"]?.boolValue ?? false

        // Proto3 JSON omits scalar `bool enabled = false`, so combine explicit `userConfig.enabled` with runtime `status`.
        let isEnabled: Bool = {
            if let explicitEnabled = userCfg?["enabled"]?.boolValue {
                return explicitEnabled
            }
            if configDisabled {
                return false
            }
            if statusNorm == "RUNNING" || statusNorm == "STARTING" {
                return true
            }
            if userCfg != nil {
                return false
            }
            return statusNorm != "STOPPED"
        }()

        let section: AutomationSectionKind = {
            if !isEnabled { return .paused }
            return isSchedule ? .scheduled : .alwaysOn
        }()

        let parsedArgs: (cron: String, prompt: String, modelLabel: String?) = isSchedule
            ? AutomationScheduleCodec.parseScheduleArgs(args)
            : (cron: "", prompt: "", modelLabel: nil)
        let cronExpr = parsedArgs.cron
        let promptText = parsedArgs.prompt.isEmpty ? (descriptionText.isEmpty ? displayName : descriptionText) : parsedArgs.prompt
        let modelBadge = parsedArgs.modelLabel ?? (isSchedule ? "Flash" : nil)

        // Resolve human-readable project label from `projectId`, `agentPermissions.workspaceUris`, or `allProjects`.
        let agentPerms = cfg["agentPermissions"]?.objectValue ?? cfg["agent_permissions"]?.objectValue
        let permWorkspaceUris = (agentPerms?["workspaceUris"] ?? agentPerms?["workspace_uris"])?.arrayValue?.compactMap(\.stringValue) ?? []
        let projectSlug: String = {
            if let pid = userProjectId, !pid.isEmpty,
               let resolved = projectNameById[pid], !resolved.isEmpty {
                return resolved
            }
            if let firstUri = permWorkspaceUris.first, !firstUri.isEmpty {
                let cleaned = firstUri.replacingOccurrences(of: "file://", with: "")
                let base = (cleaned as NSString).lastPathComponent
                if !base.isEmpty && base != "/" {
                    return base
                }
            }
            if let pid = userProjectId, !pid.isEmpty,
               UUID(uuidString: pid) == nil,
               AntigravityCloudDetector.nonSentinelCloudProjectId(pid) != nil {
                return pid
            }
            return allProjects ? "All projects" : "This Computer"
        }()

        let humanSchedule = isSchedule
            ? AutomationScheduleCodec.humanReadableSchedule(from: cronExpr)
            : (command.isEmpty ? "Background listener" : (command as NSString).lastPathComponent)

        let scheduleSummary: String = {
            if isSchedule {
                return "\(projectSlug) · \(humanSchedule) · \(modelBadge ?? "Flash")"
            }
            return "\(projectSlug) · Always On · \(humanSchedule)"
        }()

        let nextRunText: String = {
            if section == .paused { return "Paused" }
            if isSchedule {
                return AutomationScheduleCodec.nextFireDescription(from: cronExpr, after: now)
            }
            switch statusNorm {
            case "RUNNING": return "Listening"
            case "STARTING": return "Starting..."
            case "ERRORED", "BACKOFF": return "Error"
            default: return "Active"
            }
        }()

        let hasRuntimeError = (statusNorm == "ERRORED" || statusNorm == "BACKOFF") || (lastError != nil)
        let lastRunText: String = {
            if let lastError, !lastError.isEmpty {
                return "Error · \(String(lastError.prefix(28)))"
            }
            if statusNorm == "ERRORED" || statusNorm == "BACKOFF" {
                return "Failed · Needs review"
            }
            if section == .paused {
                return "Paused"
            }
            if let startMs = parseInt64Millis(obj["startTimeMs"] ?? obj["start_time_ms"]), startMs > 0 {
                return isSchedule ? "Scheduled · Ready" : "Running · \(AutomationScheduleCodec.relativeTimeLabel(from: startMs, now: now))"
            }
            return isSchedule ? "Scheduled · Ready" : "Active"
        }()

        return AutomationItem(
            id: sidecarId,
            title: displayName,
            projectSlug: projectSlug,
            scheduleSummary: scheduleSummary,
            section: section,
            nextRunText: nextRunText,
            lastRunText: lastRunText,
            needsReview: hasRuntimeError,
            isRunningNow: false,
            descriptionText: descriptionText,
            prompt: promptText,
            cronExpression: cronExpr,
            projectId: userProjectId,
            allProjects: allProjects,
            modelLabel: modelBadge,
            lastRunCascadeId: nil,
            lastError: lastError,
            isEnabled: isEnabled,
            isScheduleBuiltin: isSchedule,
            originInstanceUuid: originInstanceUuid
        )
    }

    public static func decodeSidecarEvent(_ obj: [String: JSONValue]) -> SidecarRunEvent? {
        let ts = parseInt64Millis(obj["timestampMs"] ?? obj["timestamp_ms"])
            ?? parseInt64Millis(obj["commandInvocationTimestampMs"] ?? obj["command_invocation_timestamp_ms"])
            ?? 0
        let err = nonEmptyString(obj["error"]?.stringValue)
        let payload = obj["payload"]?.objectValue
        let newConv = payload?["newConversation"]?.objectValue ?? payload?["new_conversation"]?.objectValue
        let convId = nonEmptyString(newConv?["conversationId"]?.stringValue)
            ?? nonEmptyString(newConv?["conversation_id"]?.stringValue)
        let prompt = nonEmptyString(newConv?["prompt"]?.stringValue)
        guard ts > 0 || convId != nil || err != nil else { return nil }
        return SidecarRunEvent(
            timestampMs: ts,
            error: err,
            conversationId: convId,
            prompt: prompt
        )
    }

    /// Builds a native `ManageSidecarRequest` (`SIDECAR_ACTION_CREATE` or `SIDECAR_ACTION_UPDATE`) JSON body.
    public static func buildManageSidecarConfigBody(
        sidecarId: String,
        action: SidecarManageAction,
        displayName: String,
        prompt: String,
        cronExpression: String,
        description: String = "",
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil
    ) -> [String: JSONValue] {
        let args = AutomationScheduleCodec.buildScheduleArgs(
            cron: cronExpression,
            prompt: prompt,
            modelArg: modelArg
        )
        var configObj: [String: JSONValue] = [
            "builtin": .string("schedule"),
            "restartPolicy": .string("always"),
            "displayName": .string(displayName),
            "args": .array(args.map { .string($0) })
        ]
        if !description.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            configObj["description"] = .string(description.trimmingCharacters(in: .whitespacesAndNewlines))
        }
        var body: [String: JSONValue] = [
            "sidecarId": .string(sidecarId),
            "action": .string(action.rawValue),
            "config": .object(configObj)
        ]
        if let projectId = nonEmptyString(projectId) {
            body["projectId"] = .string(projectId)
        } else if allProjects {
            body["allProjects"] = .bool(true)
        }
        return body
    }

    public func getSidecarEvents(
        sidecarId: String,
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval = 5.0
    ) async throws -> [SidecarRunEvent] {
        let res = try await callUnaryJSON(
            method: "GetSidecarEvents",
            body: ["sidecarId": .string(sidecarId)],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval
        )
        guard let arr = res["events"]?.arrayValue else { return [] }
        return arr.compactMap { entry -> SidecarRunEvent? in
            guard let obj = entry.objectValue else { return nil }
            return Self.decodeSidecarEvent(obj)
        }
        .sorted { $0.timestampMs > $1.timestampMs }
    }

    internal func resolveCloudProjectIdForAutomation(
        projectSlug: String,
        explicitProjectId: String? = nil
    ) -> String? {
        if let explicit = Self.nonEmptyString(explicitProjectId),
           cachedCloudProjectsById[explicit] != nil {
            return explicit
        }
        let normalized = projectSlug
            .replacingOccurrences(of: "cloud:", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
        guard !normalized.isEmpty else { return nil }
        for (pid, proj) in cachedCloudProjectsById {
            if pid.lowercased() == normalized || proj.name.lowercased() == normalized {
                return pid
            }
        }
        return nil
    }

    internal func fetchDirectCloudTriggers(
        projectNameById: [String: String],
        timeoutInterval: TimeInterval
    ) async -> (items: [AutomationItem], succeeded: Bool) {
        guard channel == .cloudRelay,
              !directOnePlatformCloudUnsupported,
              !unsupportedDirectOnePlatformMethods.contains("ListTriggers") else {
            return ([], false)
        }
        let startTs = Date()
        let callTimeout = min(timeoutInterval, 8.0)
        var combined: [AutomationItem] = []
        var seenIds = Set<String>()
        var pageToken: String? = nil
        var succeeded = false
        var lastReason = ""

        for _ in 0..<2 {
            let reqBody = ProtobufStepCodec.encodeListTriggersRequest(pageSize: 50, pageToken: pageToken)
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "ListTriggers",
                    requestBody: reqBody,
                    timeoutInterval: callTimeout
                )
                switch res {
                case .ok(let payload):
                    let decoded = DirectOnePlatformCodec.decodeListTriggersResponse(
                        payload,
                        cloudProjectsById: cachedCloudProjectsById,
                        projectNameById: projectNameById
                    )
                    succeeded = true
                    for trigger in decoded.automations where seenIds.insert(trigger.id).inserted {
                        cachedDirectCloudTriggerIds.insert(trigger.id)
                        combined.append(trigger)
                    }
                    pageToken = decoded.nextPageToken.isEmpty ? nil : decoded.nextPageToken
                case .notFound(let detail):
                    lastReason = detail
                    pageToken = nil
                case .unavailable(let reason):
                    lastReason = reason
                    pageToken = nil
                }
            } catch is CancellationError {
                return (combined, succeeded)
            } catch {
                lastReason = String(error.localizedDescription.prefix(80))
                pageToken = nil
            }
            if pageToken == nil {
                break
            }
        }

        let ms = Int(Date().timeIntervalSince(startTs) * 1000)
        if succeeded {
            Self.logStepSyncDiagnostic("CloudTriggers(directCloud) OK count=\(combined.count) t=\(ms)ms")
            return (combined, true)
        }
        Self.logStepSyncDiagnostic("CloudTriggers(directCloud) fallback reason=\(lastReason) t=\(ms)ms")
        return ([], false)
    }

    public func listAutomations(
        timeoutInterval: TimeInterval? = nil,
        includeAllOnlineLocalHosts: Bool = false
    ) async throws -> [AutomationItem] {
        var initialProjectNames = cachedLocalProjectNameById
        for (pid, proj) in cachedCloudProjectsById where initialProjectNames[pid] == nil {
            initialProjectNames[pid] = proj.name
        }
        let effectiveTimeout = timeoutInterval ?? 10.0

        // Kick off 1-hop Direct OnePlatform `ListTriggers` immediately in parallel so Cloud Automations
        // never wait on Desktop `ListProjects` / `GetSidecars` (and still load when local hosts are offline).
        async let cloudTriggersTask: (items: [AutomationItem], succeeded: Bool) = fetchDirectCloudTriggers(
            projectNameById: initialProjectNames,
            timeoutInterval: effectiveTimeout
        )

        let activeOrigin = resolvedInstanceUuid
        let activeRelayInstance = currentActiveRelayInstance()
        let hasKnownRelayRoster = !cachedRelayInstances.isEmpty
        let localTargetUuids: [String?] = {
            if channel != .cloudRelay {
                return [activeOrigin]
            }
            if includeAllOnlineLocalHosts && hasKnownRelayRoster {
                var seen = Set<String>()
                let reachable = cachedRelayInstances
                    .filter { $0.status.isReachable && !$0.uuid.isEmpty && seen.insert($0.uuid).inserted }
                    .sorted { lhs, rhs in
                        if lhs.uuid == activeOrigin && rhs.uuid != activeOrigin { return true }
                        if rhs.uuid == activeOrigin && lhs.uuid != activeOrigin { return false }
                        return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
                    }
                    .prefix(6)
                    .map { Optional($0.uuid) }
                return Array(reachable)
            }
            if let activeRelayInstance, activeRelayInstance.status.isReachable {
                return [activeRelayInstance.uuid]
            }
            if let activeOrigin, !hasKnownRelayRoster {
                return [activeOrigin]
            }
            return []
        }()

        func fetchLocalSidecars(for targetUuid: String?) async throws -> [AutomationItem] {
            await ensureLocalProjectIndex(instanceUuidOverride: targetUuid)
            var projectNameById = cachedLocalProjectNameById
            for (pid, proj) in cachedCloudProjectsById where projectNameById[pid] == nil {
                projectNameById[pid] = proj.name
            }

            let res = try await callUnaryJSON(
                method: "GetSidecars",
                body: [:],
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                timeoutInterval: effectiveTimeout
            )
            let resolvedOrigin = targetUuid ?? resolvedInstanceUuid
            let rawSidecars = res["sidecars"]?.arrayValue ?? []
            var hostItems: [AutomationItem] = rawSidecars.compactMap { entry in
                guard let obj = entry.objectValue else { return nil }
                return Self.decodeSidecarStatusInfo(
                    obj,
                    projectNameById: projectNameById,
                    originInstanceUuid: resolvedOrigin
                )
            }

            // Enrich top automations with real run history (`lastRunText` & `lastRunCascadeId`) via `GetSidecarEvents`.
            if !hostItems.isEmpty {
                let targetIds = hostItems.prefix(20).map(\.id)
                let eventsById: [String: SidecarRunEvent] = await withTaskGroup(of: (String, SidecarRunEvent?).self) { group in
                    for sid in targetIds {
                        group.addTask {
                            let events = (try? await self.getSidecarEvents(
                                sidecarId: sid,
                                instanceUuidOverride: resolvedOrigin,
                                timeoutInterval: 4.5
                            )) ?? []
                            return (sid, events.first)
                        }
                    }
                    var map: [String: SidecarRunEvent] = [:]
                    for await (sid, latest) in group {
                        if let latest {
                            map[sid] = latest
                        }
                    }
                    return map
                }

                let now = Date()
                for idx in hostItems.indices {
                    guard let latest = eventsById[hostItems[idx].id] else { continue }
                    if let cid = latest.conversationId, !cid.isEmpty {
                        hostItems[idx].lastRunCascadeId = cid
                    }
                    let rel = latest.timestampMs > 0
                        ? AutomationScheduleCodec.relativeTimeLabel(from: latest.timestampMs, now: now)
                        : "recently"
                    if let err = latest.error, !err.isEmpty {
                        hostItems[idx].lastError = err
                        hostItems[idx].needsReview = true
                        hostItems[idx].lastRunText = "Failed · \(rel)"
                    } else if hostItems[idx].lastError == nil {
                        hostItems[idx].lastRunText = "Succeeded · \(rel)"
                    }
                }
            }
            return hostItems
        }

        var localItems: [AutomationItem] = []
        var localError: Error? = nil

        if localTargetUuids.count == 1 {
            do {
                localItems = try await fetchLocalSidecars(for: localTargetUuids[0])
            } catch {
                // Only fall back to legacy `ListAutomations` on direct LAN mock/sandbox servers that don't expose `GetSidecars`.
                if channel == .directHost && Self.isMethodUnimplementedError(error) {
                    return try await listLegacyCompanionAutomations()
                }
                localError = error
            }
        } else if localTargetUuids.count > 1 {
            let results: [Result<[AutomationItem], Error>] = await withTaskGroup(of: Result<[AutomationItem], Error>.self) { group in
                for targetUuid in localTargetUuids {
                    group.addTask {
                        do {
                            return .success(try await fetchLocalSidecars(for: targetUuid))
                        } catch {
                            return .failure(error)
                        }
                    }
                }
                var collected: [Result<[AutomationItem], Error>] = []
                for await outcome in group {
                    collected.append(outcome)
                }
                return collected
            }
            for outcome in results {
                switch outcome {
                case .success(let items):
                    localItems.append(contentsOf: items)
                case .failure(let err):
                    if localError == nil {
                        localError = err
                    }
                }
            }
        }

        let cloudTriggers = await cloudTriggersTask
        // Never swallow a real local Desktop `GetSidecars` failure into an empty `[]` list just because
        // Direct Cloud `ListTriggers` returned 0 cloud triggers (`succeeded == true`) or a peer host
        // returned 0 sidecars — doing so silently wipes cached local automations to empty state.
        // Only client-side known-offline fast-skip (`503 Selected Antigravity Desktop host is offline`)
        // may legitimately resolve to `cloudTriggers.items` (which can be empty).
        let isLocalOfflineShortCircuit: Bool = {
            if case .httpError(let code, let body)? = localError as? AntigravityRPCError {
                return code == 503 && body.localizedCaseInsensitiveContains("Selected Antigravity Desktop host is offline")
            }
            return false
        }()
        if localItems.isEmpty && cloudTriggers.items.isEmpty, let localError, !isLocalOfflineShortCircuit {
            throw localError
        }

        var seenKeys = Set<String>()
        var merged: [AutomationItem] = []
        for item in cloudTriggers.items where seenKeys.insert("cloud:\(item.id)").inserted {
            merged.append(item)
        }
        for item in localItems where seenKeys.insert("\(item.originInstanceUuid ?? ""):\(item.id)").inserted {
            merged.append(item)
        }

        merged.sort { lhs, rhs in
            if lhs.section != rhs.section {
                let rank: (AutomationSectionKind) -> Int = { s in
                    switch s {
                    case .scheduled: return 0
                    case .alwaysOn: return 1
                    case .paused: return 2
                    }
                }
                return rank(lhs.section) < rank(rhs.section)
            }
            return lhs.title.localizedCaseInsensitiveCompare(rhs.title) == .orderedAscending
        }
        return merged
    }

    internal func listLegacyCompanionAutomations() async throws -> [AutomationItem] {
        let res = try await callUnaryJSON(method: "ListAutomations")
        guard let arr = res["automations"]?.arrayValue else { return [] }
        return arr.compactMap { item -> AutomationItem? in
            guard let obj = item.objectValue,
                  let id = obj["id"]?.stringValue,
                  let title = obj["title"]?.stringValue else { return nil }
            let slug = obj["projectSlug"]?.stringValue ?? "ledger-svc"
            let summary = obj["scheduleSummary"]?.stringValue ?? "\(slug) · Daily · Flash"
            let sectionRaw = (obj["section"]?.stringValue ?? AutomationSectionKind.scheduled.rawValue).uppercased()
            let section = AutomationSectionKind(rawValue: sectionRaw) ?? .scheduled
            return AutomationItem(
                id: id,
                title: title,
                projectSlug: slug,
                scheduleSummary: summary,
                section: section,
                nextRunText: obj["nextRunText"]?.stringValue ?? "Tonight, 02:00",
                lastRunText: obj["lastRunText"]?.stringValue ?? "Scheduled",
                needsReview: obj["needsReview"]?.boolValue ?? false,
                isRunningNow: obj["isRunningNow"]?.boolValue ?? false
            )
        }
    }

    public func createAutomation(prompt: String, projectSlug: String) async throws -> AutomationItem {
        let parsed = AutomationScheduleCodec.parseNaturalLanguagePrompt(prompt)
        return try await createAutomation(
            displayName: parsed.displayName,
            prompt: parsed.prompt,
            cronExpression: parsed.cronExpression,
            projectSlug: projectSlug,
            projectId: nil,
            allProjects: projectSlug.isEmpty || projectSlug == "All projects",
            modelArg: nil,
            description: "\(parsed.humanScheduleLabel): \(parsed.prompt)",
            enableImmediately: true
        )
    }

    public func createAutomation(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil,
        description: String = "",
        enableImmediately: Bool = true
    ) async throws -> AutomationItem {
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("CreateTrigger") {
            let matchedCloudProjId = resolveCloudProjectIdForAutomation(projectSlug: projectSlug, explicitProjectId: projectId)
            let hasReachableLocal = selectReachableRelayUuid(
                preferred: resolvedInstanceUuid,
                allowCrossHostFailover: true
            ) != nil
            let targetsCloud = projectSlug.lowercased().hasPrefix("cloud:")
                || projectSlug.caseInsensitiveCompare("Antigravity Cloud") == .orderedSame
                || matchedCloudProjId != nil
                || !hasReachableLocal
            if targetsCloud {
                let startTs = Date()
                let reqBytes = DirectOnePlatformCodec.encodeCreateTriggerRequest(
                    displayName: displayName,
                    prompt: prompt,
                    cronExpression: cronExpression,
                    projectId: matchedCloudProjId,
                    timeZone: TimeZone.current.identifier,
                    enabled: enableImmediately
                )
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "CreateTrigger",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0
                )
                if case .ok(let payload) = res {
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    if let decoded = DirectOnePlatformCodec.decodeSingleTriggerResponse(
                        payload,
                        cloudProjectsById: cachedCloudProjectsById
                    ) {
                        cachedDirectCloudTriggerIds.insert(decoded.id)
                        Self.logStepSyncDiagnostic("CloudTrigger(directCloud) create OK id=\(String(decoded.id.prefix(24))) t=\(ms)ms")
                        return decoded
                    }
                    let fallbackId = UUID().uuidString.lowercased()
                    cachedDirectCloudTriggerIds.insert(fallbackId)
                    let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: cronExpression)
                    let slugLabel = matchedCloudProjId.flatMap { cachedCloudProjectsById[$0]?.name } ?? "Antigravity Cloud"
                    Self.logStepSyncDiagnostic("CloudTrigger(directCloud) create OK id=\(String(fallbackId.prefix(24))) t=\(ms)ms")
                    return AutomationItem(
                        id: fallbackId,
                        title: displayName,
                        projectSlug: slugLabel,
                        scheduleSummary: "\(slugLabel) · \(humanSched) · Flash",
                        section: enableImmediately ? .scheduled : .paused,
                        nextRunText: enableImmediately ? AutomationScheduleCodec.nextFireDescription(from: cronExpression) : "Paused",
                        lastRunText: enableImmediately ? "Created just now" : "Paused · New",
                        descriptionText: description,
                        prompt: prompt,
                        cronExpression: cronExpression,
                        projectId: matchedCloudProjId,
                        allProjects: matchedCloudProjId == nil,
                        modelLabel: "Flash",
                        isEnabled: enableImmediately,
                        isScheduleBuiltin: true,
                        originInstanceUuid: DirectOnePlatformCodec.cloudTriggerOriginUuid
                    )
                }
            }
        }

        await ensureLocalProjectIndex()
        let resolvedLocalProjectId: String? = {
            if let explicit = Self.nonEmptyString(projectId),
               cachedLocalProjectNameById[explicit] != nil || !explicit.hasPrefix("projects/") {
                return explicit
            }
            let normalizedSlug = projectSlug
                .replacingOccurrences(of: "cloud:", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .lowercased()
            if !normalizedSlug.isEmpty, let match = cachedLocalProjectIdByName[normalizedSlug] {
                return match
            }
            return nil
        }()

        let sidecarId = AutomationScheduleCodec.makeSidecarId(from: displayName)
        let createBody = Self.buildManageSidecarConfigBody(
            sidecarId: sidecarId,
            action: .create,
            displayName: displayName,
            prompt: prompt,
            cronExpression: cronExpression,
            description: description,
            projectId: resolvedLocalProjectId,
            allProjects: resolvedLocalProjectId == nil && allProjects,
            modelArg: modelArg
        )

        do {
            let createResp = try await callUnaryJSON(
                method: "ManageSidecar",
                body: createBody,
                timeoutInterval: 15.0
            )
            let createdId = Self.nonEmptyString(createResp["sidecarId"]?.stringValue)
                ?? Self.nonEmptyString(createResp["sidecar_id"]?.stringValue)
                ?? sidecarId

            // Bind target project explicitly via `SIDECAR_ACTION_SET_PROJECT` so Desktop honors it even when
            // `jetski-sidecar-declared-permissions` omits project binding on initial CREATE.
            if let pid = resolvedLocalProjectId, !pid.isEmpty {
                _ = try? await callUnaryJSON(
                    method: "ManageSidecar",
                    body: [
                        "sidecarId": .string(createdId),
                        "action": .string(SidecarManageAction.setProject.rawValue),
                        "projectId": .string(pid)
                    ],
                    timeoutInterval: 10.0
                )
            } else if allProjects {
                _ = try? await callUnaryJSON(
                    method: "ManageSidecar",
                    body: [
                        "sidecarId": .string(createdId),
                        "action": .string(SidecarManageAction.setAllProjects.rawValue),
                        "allProjects": .bool(true)
                    ],
                    timeoutInterval: 10.0
                )
            }

            if enableImmediately {
                _ = try? await callUnaryJSON(
                    method: "ManageSidecar",
                    body: [
                        "sidecarId": .string(createdId),
                        "action": .string(SidecarManageAction.enable.rawValue)
                    ],
                    timeoutInterval: 10.0
                )
            }

            let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: cronExpression)
            let modelBadge = AutomationScheduleCodec.formatModelBadge(modelArg ?? "Flash")
            let slugLabel = projectSlug.isEmpty ? (allProjects ? "All projects" : "This Computer") : projectSlug
            return AutomationItem(
                id: createdId,
                title: displayName,
                projectSlug: slugLabel,
                scheduleSummary: "\(slugLabel) · \(humanSched) · \(modelBadge)",
                section: enableImmediately ? .scheduled : .paused,
                nextRunText: enableImmediately ? AutomationScheduleCodec.nextFireDescription(from: cronExpression) : "Paused",
                lastRunText: enableImmediately ? "Created just now" : "Paused · New",
                needsReview: false,
                isRunningNow: false,
                descriptionText: description,
                prompt: prompt,
                cronExpression: cronExpression,
                projectId: resolvedLocalProjectId,
                allProjects: resolvedLocalProjectId == nil && allProjects,
                modelLabel: modelBadge,
                isEnabled: enableImmediately,
                isScheduleBuiltin: true,
                originInstanceUuid: resolvedInstanceUuid
            )
        } catch {
            if channel == .directHost && Self.isMethodUnimplementedError(error) {
                let res = try await callUnaryJSON(
                    method: "CreateAutomation",
                    body: [
                        "prompt": .string(prompt),
                        "projectSlug": .string(projectSlug)
                    ]
                )
                let id = res["id"]?.stringValue ?? sidecarId
                return AutomationItem(
                    id: id,
                    title: displayName,
                    projectSlug: projectSlug,
                    scheduleSummary: "\(projectSlug) · \(AutomationScheduleCodec.humanReadableSchedule(from: cronExpression)) · Flash",
                    section: .scheduled,
                    nextRunText: AutomationScheduleCodec.nextFireDescription(from: cronExpression),
                    lastRunText: "Created just now",
                    prompt: prompt,
                    cronExpression: cronExpression
                )
            }
            throw error
        }
    }

    public func updateAutomation(
        automationId: String,
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil,
        description: String = "",
        instanceUuidOverride: String? = nil
    ) async throws {
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: instanceUuidOverride
        ) || cachedDirectCloudTriggerIds.contains(automationId)
        if channel == .cloudRelay && isCloudTrigger && !directOnePlatformCloudUnsupported {
            let startTs = Date()
            let cloudProjId = resolveCloudProjectIdForAutomation(projectSlug: projectSlug, explicitProjectId: projectId)
            let reqBytes = DirectOnePlatformCodec.encodeUpdateTriggerRequest(
                triggerId: automationId,
                displayName: displayName,
                prompt: prompt,
                cronExpression: cronExpression.isEmpty ? nil : cronExpression,
                timeZone: TimeZone.current.identifier,
                projectId: cloudProjId
            )
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "UpdateTrigger",
                requestBody: reqBytes,
                timeoutInterval: 15.0
            )
            switch res {
            case .ok:
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudTrigger(directCloud) update OK id=\(String(automationId.prefix(24))) t=\(ms)ms")
                return
            case .notFound(let detail):
                if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid {
                    throw AntigravityRPCError.httpError(statusCode: 404, body: detail)
                }
            case .unavailable:
                break
            }
        }

        let relayUuid = instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride
        await ensureLocalProjectIndex()
        let resolvedLocalProjectId: String? = {
            if let explicit = Self.nonEmptyString(projectId) { return explicit }
            let key = projectSlug.replacingOccurrences(of: "cloud:", with: "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            return cachedLocalProjectIdByName[key]
        }()

        let body = Self.buildManageSidecarConfigBody(
            sidecarId: automationId,
            action: .update,
            displayName: displayName,
            prompt: prompt,
            cronExpression: cronExpression,
            description: description,
            projectId: resolvedLocalProjectId,
            allProjects: resolvedLocalProjectId == nil && allProjects,
            modelArg: modelArg
        )
        _ = try await callUnaryJSON(
            method: "ManageSidecar",
            body: body,
            instanceUuidOverride: relayUuid,
            timeoutInterval: 15.0
        )
        if let pid = resolvedLocalProjectId, !pid.isEmpty {
            _ = try? await callUnaryJSON(
                method: "ManageSidecar",
                body: [
                    "sidecarId": .string(automationId),
                    "action": .string(SidecarManageAction.setProject.rawValue),
                    "projectId": .string(pid)
                ],
                instanceUuidOverride: relayUuid,
                timeoutInterval: 10.0
            )
        } else if allProjects {
            _ = try? await callUnaryJSON(
                method: "ManageSidecar",
                body: [
                    "sidecarId": .string(automationId),
                    "action": .string(SidecarManageAction.setAllProjects.rawValue),
                    "allProjects": .bool(true)
                ],
                instanceUuidOverride: relayUuid,
                timeoutInterval: 10.0
            )
        }
    }

    public func triggerAutomationNow(
        automationId: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: instanceUuidOverride
        ) || cachedDirectCloudTriggerIds.contains(automationId)
        if channel == .cloudRelay && isCloudTrigger && !directOnePlatformCloudUnsupported {
            let startTs = Date()
            let reqBody = ProtobufStepCodec.encodeRunTriggerRequest(triggerId: automationId)
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "RunTrigger",
                requestBody: reqBody,
                timeoutInterval: 10.0
            )
            switch res {
            case .ok:
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudTrigger(directCloud) run OK id=\(String(automationId.prefix(24))) t=\(ms)ms")
                return
            case .notFound(let detail):
                if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid {
                    throw AntigravityRPCError.httpError(statusCode: 404, body: detail)
                }
            case .unavailable:
                break
            }
        }

        do {
            _ = try await callUnaryJSON(
                method: "ManageSidecar",
                body: [
                    "sidecarId": .string(automationId),
                    "action": .string(SidecarManageAction.runNow.rawValue)
                ],
                instanceUuidOverride: instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride,
                timeoutInterval: 15.0
            )
        } catch {
            if channel == .directHost && Self.isMethodUnimplementedError(error) {
                _ = try await callUnaryJSON(
                    method: "TriggerAutomationNow",
                    body: ["automationId": .string(automationId)]
                )
                return
            }
            throw error
        }
    }

    public func setAutomationPaused(
        automationId: String,
        isPaused: Bool,
        instanceUuidOverride: String? = nil
    ) async throws {
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: instanceUuidOverride
        ) || cachedDirectCloudTriggerIds.contains(automationId)
        if channel == .cloudRelay && isCloudTrigger && !directOnePlatformCloudUnsupported {
            let startTs = Date()
            let reqBytes = DirectOnePlatformCodec.encodeUpdateTriggerStateRequest(
                triggerId: automationId,
                paused: isPaused
            )
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "UpdateTrigger",
                requestBody: reqBytes,
                timeoutInterval: 12.0
            )
            switch res {
            case .ok:
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudTrigger(directCloud) state=\(isPaused ? "paused" : "active") OK id=\(String(automationId.prefix(24))) t=\(ms)ms")
                return
            case .notFound(let detail):
                if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid {
                    throw AntigravityRPCError.httpError(statusCode: 404, body: detail)
                }
            case .unavailable:
                break
            }
        }

        let action: SidecarManageAction = isPaused ? .disable : .enable
        do {
            _ = try await callUnaryJSON(
                method: "ManageSidecar",
                body: [
                    "sidecarId": .string(automationId),
                    "action": .string(action.rawValue)
                ],
                instanceUuidOverride: instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride,
                timeoutInterval: 12.0
            )
        } catch {
            if channel == .directHost && Self.isMethodUnimplementedError(error) {
                _ = try await callUnaryJSON(
                    method: "SetAutomationPaused",
                    body: [
                        "automationId": .string(automationId),
                        "isPaused": .bool(isPaused)
                    ]
                )
                return
            }
            throw error
        }
    }

    public func deleteAutomation(
        automationId: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: instanceUuidOverride
        ) || cachedDirectCloudTriggerIds.contains(automationId)
        if channel == .cloudRelay && isCloudTrigger && !directOnePlatformCloudUnsupported {
            let startTs = Date()
            let reqBody = ProtobufStepCodec.encodeDeleteTriggerRequest(triggerId: automationId)
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "DeleteTrigger",
                requestBody: reqBody,
                timeoutInterval: 10.0
            )
            switch res {
            case .ok:
                cachedDirectCloudTriggerIds.remove(automationId)
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudTrigger(directCloud) delete OK id=\(String(automationId.prefix(24))) t=\(ms)ms")
                return
            case .notFound(let detail):
                if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid {
                    throw AntigravityRPCError.httpError(statusCode: 404, body: detail)
                }
            case .unavailable:
                break
            }
        }

        _ = try await callUnaryJSON(
            method: "ManageSidecar",
            body: [
                "sidecarId": .string(automationId),
                "action": .string(SidecarManageAction.delete.rawValue)
            ],
            instanceUuidOverride: instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride,
            timeoutInterval: 12.0
        )
    }

    public func restartAutomation(
        automationId: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        _ = try await callUnaryJSON(
            method: "ManageSidecar",
            body: [
                "sidecarId": .string(automationId),
                "action": .string(SidecarManageAction.restart.rawValue)
            ],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: 12.0
        )
    }

    /// Queries available Cloud Automation (Remote Trigger) options and offline Google OAuth consent state
    /// via 1-hop Direct OnePlatform `JetskiRemoteAgentProxyService/ListTriggerOptions` (with Desktop
    /// `LanguageServerService/ListTriggerOptions` fallback).
    ///
    /// Security: Never logs `oauthAuthorizeUri`.
    public func listCloudTriggerOptions(agentId: String? = nil) async throws -> CloudTriggerAuthState {
        let startTs = Date()
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("ListTriggerOptions") {
            let reqBytes = DirectOnePlatformCodec.encodeListTriggerOptionsRequest(agentId: agentId)
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "ListTriggerOptions",
                requestBody: reqBytes,
                timeoutInterval: 8.0
            )
            switch res {
            case .ok(let payload):
                let decoded = DirectOnePlatformCodec.decodeListTriggerOptionsResponse(payload)
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic(
                    "CloudTriggerOptions(directCloud) OK options=\(decoded.options.count) consentRequired=\(decoded.oauthConsentRequired) t=\(ms)ms"
                )
                return decoded
            case .notFound:
                unsupportedDirectOnePlatformMethods.insert("ListTriggerOptions")
            case .unavailable:
                break
            }
        }

        let canQueryDesktop = channel != .cloudRelay
            || selectReachableRelayUuid(preferred: resolvedInstanceUuid, allowCrossHostFailover: true) != nil
        guard canQueryDesktop else {
            return CloudTriggerAuthState()
        }

        var body: [String: JSONValue] = [
            "backend": .string("BACKEND_TYPE_REMOTE_AICODE")
        ]
        if let trimmed = agentId?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
            body["agentId"] = .string(trimmed)
        }
        do {
            let res = try await callUnaryJSON(
                method: "ListTriggerOptions",
                body: body,
                timeoutInterval: 8.0
            )
            return Self.decodeTriggerOptionsJSON(res)
        } catch {
            if case AntigravityRPCError.unauthorized = error {
                throw error
            }
            if Self.isMethodUnimplementedError(error) || ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                return CloudTriggerAuthState()
            }
            throw error
        }
    }

    /// Renews credentials for active Cloud Automations via 1-hop Direct OnePlatform
    /// `JetskiRemoteAgentProxyService/RenewTriggerCredentials` (with Desktop fallback).
    public func renewCloudTriggerCredentials(
        triggerIds: [String] = [],
        agentId: String? = nil
    ) async throws -> CloudTriggerRenewCredentialsResult {
        let startTs = Date()
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("RenewTriggerCredentials") {
            let reqBytes = DirectOnePlatformCodec.encodeRenewTriggerCredentialsRequest(
                triggerIds: triggerIds,
                agentId: agentId
            )
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "RenewTriggerCredentials",
                requestBody: reqBytes,
                timeoutInterval: 15.0
            )
            switch res {
            case .ok(let payload):
                let decoded = DirectOnePlatformCodec.decodeRenewTriggerCredentialsResponse(payload)
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic(
                    "CloudTriggerRenew(directCloud) OK renewed=\(decoded.renewedCount)/\(decoded.triggerCount) t=\(ms)ms"
                )
                return decoded
            case .notFound(let detail):
                throw AntigravityRPCError.httpError(statusCode: 404, body: detail)
            case .unavailable:
                break
            }
        }

        var body: [String: JSONValue] = [
            "backend": .string("BACKEND_TYPE_REMOTE_AICODE")
        ]
        if !triggerIds.isEmpty {
            let cleaned = triggerIds.map { DirectOnePlatformCodec.stripCloudTriggerPrefix($0).trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
            if !cleaned.isEmpty {
                body["triggerIds"] = .array(cleaned.map { .string($0) })
            }
        }
        if let trimmed = agentId?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
            body["agentId"] = .string(trimmed)
        }
        let res = try await callUnaryJSON(
            method: "RenewTriggerCredentials",
            body: body,
            timeoutInterval: 15.0
        )
        let renewed = res["renewedCount"]?.intValue ?? res["renewed_count"]?.intValue ?? 0
        let total = res["triggerCount"]?.intValue ?? res["trigger_count"]?.intValue ?? 0
        let refreshRequired = res["agentCredentialRefreshRequired"]?.boolValue
            ?? res["agent_credential_refresh_required"]?.boolValue
            ?? false
        return CloudTriggerRenewCredentialsResult(
            renewedCount: renewed,
            triggerCount: total,
            agentCredentialRefreshRequired: refreshRequired
        )
    }

    private static func decodeTriggerOptionsJSON(_ obj: [String: JSONValue]) -> CloudTriggerAuthState {
        let rawOptions = obj["options"]?.arrayValue
            ?? obj["triggerOptions"]?.arrayValue
            ?? obj["trigger_options"]?.arrayValue
            ?? []
        let options: [CloudTriggerOption] = rawOptions.compactMap { entry in
            guard let o = entry.objectValue,
                  let id = o["id"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !id.isEmpty else {
                return nil
            }
            let displayName = (o["displayName"]?.stringValue ?? o["display_name"]?.stringValue ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let description = (o["description"]?.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let category: Int = {
                if let intVal = o["category"]?.intValue { return intVal }
                let strVal = o["category"]?.stringValue ?? ""
                return strVal.localizedCaseInsensitiveContains("EVENT") ? 2 : 1
            }()
            let optConsent = o["oauthConsentRequired"]?.boolValue ?? o["oauth_consent_required"]?.boolValue ?? false
            let optUri = (o["oauthAuthorizeUri"]?.stringValue ?? o["oauth_authorize_uri"]?.stringValue ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return CloudTriggerOption(
                id: id,
                displayName: displayName.isEmpty ? id : displayName,
                description: description,
                category: category,
                oauthConsentRequired: optConsent,
                oauthAuthorizeUri: optConsent && !optUri.isEmpty ? optUri : nil
            )
        }
        let consent = obj["oauthConsentRequired"]?.boolValue ?? obj["oauth_consent_required"]?.boolValue ?? false
        let uri = (obj["oauthAuthorizeUri"]?.stringValue ?? obj["oauth_authorize_uri"]?.stringValue ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return CloudTriggerAuthState(
            options: options,
            oauthConsentRequired: consent,
            oauthAuthorizeUri: consent && !uri.isEmpty ? uri : nil
        )
    }

}
