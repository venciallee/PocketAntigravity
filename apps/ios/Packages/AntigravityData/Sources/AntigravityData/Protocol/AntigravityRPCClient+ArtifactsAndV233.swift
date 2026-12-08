import Foundation

/// Artifacts, Plan/Diff review comments, Git VCS, Overview, Side Questions, Permissions, and Customizations RPCs.
extension AntigravityRPCClient {
    // MARK: - Artifacts & Turn Diff RPC (`UE11`, `UE12` + Git VCS)

    public func getArtifactSnapshots(cascadeId: String, instanceUuidOverride: String? = nil) async throws -> [ArtifactSnapshot] {
        let res = try await callUnaryJSON(
            method: "GetArtifactSnapshots",
            body: ["cascadeId": .string(cascadeId)],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: 8.0
        )
        let arr = res["artifacts"]?.arrayValue
            ?? res["artifactSnapshots"]?.arrayValue
            ?? res["snapshots"]?.arrayValue
            ?? []
        return arr.compactMap { item -> ArtifactSnapshot? in
            guard let obj = item.objectValue else { return nil }
            let path = Self.nonEmptyString(obj["artifactAbsoluteUri"]?.stringValue)
                ?? Self.nonEmptyString(obj["artifactPath"]?.stringValue)
                ?? Self.nonEmptyString(obj["path"]?.stringValue)
                ?? Self.nonEmptyString(obj["fileUri"]?.stringValue)
                ?? Self.nonEmptyString(obj["uri"]?.stringValue)
                ?? Self.nonEmptyString(obj["artifactName"]?.stringValue)
            guard let path, !path.isEmpty else { return nil }
            let metadata = obj["artifactMetadata"]?.objectValue
            let urlPayload = obj["urlArtifactPayload"]?.objectValue
            let rawKindStr = Self.nonEmptyString(obj["kind"]?.stringValue)
            let resolvedKind = ArtifactSnapshot.inferKind(
                rawKindStr: rawKindStr,
                path: path,
                hasUrlPayload: urlPayload != nil
            )
            let content = obj["content"]?.stringValue
                ?? obj["textContent"]?.stringValue
                ?? obj["body"]?.stringValue
                ?? urlPayload?["url"]?.stringValue
                ?? ""
            let title = Self.nonEmptyString(obj["title"]?.stringValue)
                ?? Self.nonEmptyString(urlPayload?["title"]?.stringValue)
                ?? Self.nonEmptyString(obj["artifactName"]?.stringValue)
                ?? (path as NSString).lastPathComponent
            let summary = Self.nonEmptyString(obj["summary"]?.stringValue)
                ?? Self.nonEmptyString(metadata?["summary"]?.stringValue)
                ?? ""
            let requestFeedback = obj["requestFeedback"]?.boolValue
                ?? metadata?["requestFeedback"]?.boolValue
                ?? false
            let rawUserFacing = obj["userFacing"]?.boolValue
                ?? metadata?["userFacing"]?.boolValue
                ?? true
            let userFacing = rawUserFacing && !ArtifactSnapshot.isInternalOrUploadedPath(path)
            let version = obj["version"]?.intValue
                ?? metadata?["version"]?.intValue
                ?? 1
            return ArtifactSnapshot(
                artifactPath: path,
                title: title,
                summary: summary,
                kind: resolvedKind.kind,
                content: content,
                requestFeedback: requestFeedback,
                userFacing: userFacing,
                version: version,
                rawKindName: resolvedKind.rawKindName
            )
        }
    }

    private static func isTextualEmbedMime(_ mime: String) -> Bool {
        let lower = mime.lowercased()
        return lower.hasPrefix("text/")
            || lower.contains("svg")
            || lower.contains("json")
            || lower.contains("javascript")
            // `application/xml` & `+xml`, but not Office `vnd.openxmlformats-*` binaries.
            || lower.hasSuffix("/xml")
            || lower.hasSuffix("+xml")
    }

    private struct ReadFileChunkResult {
        let data: Data
        let isTruncated: Bool
        let nextByteOffset: Int64?
    }

    private static func buildResolvedEmbedResource(
        uri: String,
        normalizedTarget: String,
        mime: String,
        bytes: Data,
        source: EmbedResourceSource,
        isTruncated: Bool = false,
        nextByteOffset: Int64? = nil
    ) -> ResolvedEmbedResource {
        let isTextual = isTextualEmbedMime(mime)
        let trimCount = (isTextual && isTruncated)
            ? ResolvedEmbedResource.trimIncompleteTrailingUTF8Count(bytes)
            : 0
        let cleanBytes: Data = (trimCount > 0 && trimCount < bytes.count)
            ? bytes.prefix(bytes.count - trimCount)
            : bytes
        let adjustedNextOffset: Int64? = (isTruncated && nextByteOffset != nil)
            ? max(0, nextByteOffset! - Int64(trimCount))
            : nextByteOffset
        let effectiveTruncated = isTruncated && (adjustedNextOffset ?? 0) > 0
        let text: String? = isTextual ? ResolvedEmbedResource.decodePreviewText(cleanBytes) : nil
        return ResolvedEmbedResource(
            uri: uri,
            normalizedPath: normalizedTarget,
            mimeType: mime,
            textContent: text,
            binaryData: cleanBytes,
            source: source,
            isTruncated: effectiveTruncated,
            nextByteOffset: effectiveTruncated ? adjustedNextOffset : nil
        )
    }

    private func readDesktopFileViaReadFileRPC(
        fileUri: String,
        cascadeId: String,
        maxBytes: Int,
        instanceUuidOverride: String?,
        startOffset: Int64 = 0
    ) async -> ReadFileChunkResult? {
        var accumulated = Data()
        let baseOffset = max(0, startOffset)
        var offset: Int64 = baseOffset
        var lastTruncated = false
        for _ in 0..<16 {
            if Task.isCancelled { return nil }
            var body: [String: JSONValue] = [
                "uri": .string(fileUri),
                "userInitiated": .bool(true)
            ]
            if !cascadeId.isEmpty {
                body["conversationId"] = .string(cascadeId)
            }
            if offset > 0 {
                body["offset"] = .int(Int(offset))
            }
            guard let res = try? await callUnaryJSON(
                method: "ReadFile",
                body: body,
                instanceUuidOverride: instanceUuidOverride,
                timeoutInterval: 15.0
            ) else {
                break
            }
            guard let rawContent = res["content"]?.stringValue, !rawContent.isEmpty else {
                break
            }
            let chunk: Data
            if let decoded = Data(base64Encoded: rawContent, options: .ignoreUnknownCharacters), !decoded.isEmpty {
                chunk = decoded
            } else if res["encoding"]?.stringValue?.lowercased() == "utf-8" {
                chunk = Data(rawContent.utf8)
            } else {
                break
            }
            accumulated.append(chunk)
            let truncated = res["truncated"]?.boolValue ?? false
            lastTruncated = truncated
            offset = baseOffset + Int64(accumulated.count)
            if !truncated || accumulated.count >= maxBytes {
                break
            }
        }
        guard !accumulated.isEmpty else { return nil }
        return ReadFileChunkResult(
            data: accumulated,
            isTruncated: lastTruncated,
            nextByteOffset: lastTruncated ? offset : nil
        )
    }

    private func readDirectCloudFileViaOnePlatform(
        fileUri: String,
        cascadeId: String,
        maxBytes: Int,
        startOffset: Int64 = 0
    ) async -> ReadFileChunkResult? {
        guard channel == .cloudRelay, !directOnePlatformCloudUnsupported else { return nil }
        let trimmedCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let candidates = trimmedCid.isEmpty ? [""] : buildDirectCloudConversationCandidates(for: trimmedCid)
        guard !candidates.isEmpty else { return nil }

        let baseOffset = max(0, startOffset)
        for candidate in candidates {
            var accumulated = Data()
            var offset: Int64 = baseOffset
            var foundMatch = false
            var lastTruncated = false
            for _ in 0..<16 {
                if Task.isCancelled { return nil }
                let reqBytes = DirectOnePlatformCodec.encodeReadFileRequest(
                    uri: fileUri,
                    conversationId: candidate,
                    userInitiated: true,
                    offset: offset
                )
                guard let res = try? await callDirectOnePlatformUnary(
                    rpcMethod: "ReadFile",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0,
                    allowNotFoundOn400: true
                ) else {
                    break
                }
                switch res {
                case .ok(let data):
                    foundMatch = true
                    if !trimmedCid.isEmpty && !candidate.isEmpty {
                        recordDirectCloudConversationMatch(bareOrRawId: trimmedCid, matchedId: candidate)
                    }
                    let decoded = DirectOnePlatformCodec.decodeReadFileResponse(data)
                    if decoded.content.isEmpty {
                        return accumulated.isEmpty ? nil : ReadFileChunkResult(
                            data: accumulated,
                            isTruncated: lastTruncated,
                            nextByteOffset: lastTruncated ? offset : nil
                        )
                    }
                    accumulated.append(decoded.content)
                    lastTruncated = decoded.truncated
                    offset = baseOffset + Int64(accumulated.count)
                    if !decoded.truncated || accumulated.count >= maxBytes {
                        return ReadFileChunkResult(
                            data: accumulated,
                            isTruncated: lastTruncated,
                            nextByteOffset: lastTruncated ? offset : nil
                        )
                    }
                case .notFound:
                    break
                case .unavailable:
                    return accumulated.isEmpty ? nil : ReadFileChunkResult(
                        data: accumulated,
                        isTruncated: lastTruncated,
                        nextByteOffset: lastTruncated ? offset : nil
                    )
                }
                if !foundMatch { break }
            }
            if !accumulated.isEmpty {
                return ReadFileChunkResult(
                    data: accumulated,
                    isTruncated: lastTruncated,
                    nextByteOffset: lastTruncated ? offset : nil
                )
            }
        }
        return nil
    }

    /// Resolves a host-local `file:///...` artifact (HTML widget, SVG, image, video, PDF, or Markdown)
    /// through upstream `ReadFile` (Desktop `LanguageServerService` & Cloud Direct
    /// `JetskiRemoteAgentProxyService`), Companion Bridge `ReadArtifactFile`, `GetArtifactSnapshots`,
    /// or legacy `GetRevisionArtifact` across both Direct LAN and Cloud Relay channels.
    public func fetchRemoteArtifactResource(
        uri: String,
        cascadeId: String,
        instanceUuidOverride: String? = nil,
        startOffset: Int64 = 0,
        maxBytesOverride: Int? = nil
    ) async -> ResolvedEmbedResource? {
        let normalizedTarget = ResolvedEmbedResource.normalizePath(uri)
        let targetBaseName = (normalizedTarget as NSString).lastPathComponent.lowercased()
        guard !normalizedTarget.isEmpty else { return nil }
        let fileUri = ResolvedEmbedResource.toFileURIIfLocalPath(uri)
        let mime = ResolvedEmbedResource.inferredMimeType(for: uri)
        let maxBytes = max(1, maxBytesOverride ?? ResolvedEmbedResource.maxPreviewBytes(for: uri))
        let safeOffset = max(0, startOffset)
        let isKnownCloud = channel == .cloudRelay
            && !cascadeId.isEmpty
            && isKnownCloudCascade(cascadeId, isCloudHint: false)

        // 1. Direct Cloud OnePlatform `JetskiRemoteAgentProxyService/ReadFile` for known Cloud conversations
        var triedDirectCloud = false
        if isKnownCloud {
            triedDirectCloud = true
            if let chunk = await readDirectCloudFileViaOnePlatform(
                fileUri: fileUri,
                cascadeId: cascadeId,
                maxBytes: maxBytes,
                startOffset: safeOffset
            ) {
                return Self.buildResolvedEmbedResource(
                    uri: uri,
                    normalizedTarget: normalizedTarget,
                    mime: mime,
                    bytes: chunk.data,
                    source: .remoteHost,
                    isTruncated: chunk.isTruncated,
                    nextByteOffset: chunk.nextByteOffset
                )
            }
        }

        // 2. Upstream `LanguageServerService/ReadFile` (works over Direct LAN & Official Cloud Relay!)
        if let chunk = await readDesktopFileViaReadFileRPC(
            fileUri: fileUri,
            cascadeId: cascadeId,
            maxBytes: maxBytes,
            instanceUuidOverride: instanceUuidOverride,
            startOffset: safeOffset
        ) {
            return Self.buildResolvedEmbedResource(
                uri: uri,
                normalizedTarget: normalizedTarget,
                mime: mime,
                bytes: chunk.data,
                source: .remoteHost,
                isTruncated: chunk.isTruncated,
                nextByteOffset: chunk.nextByteOffset
            )
        }

        // Offset-based continuation only works with `ReadFile`; never fall back to offset-unaware endpoints
        // that would duplicate the start of the file.
        if safeOffset > 0 {
            if channel == .cloudRelay && !triedDirectCloud && !cascadeId.isEmpty {
                if let chunk = await readDirectCloudFileViaOnePlatform(
                    fileUri: fileUri,
                    cascadeId: cascadeId,
                    maxBytes: maxBytes,
                    startOffset: safeOffset
                ) {
                    return Self.buildResolvedEmbedResource(
                        uri: uri,
                        normalizedTarget: normalizedTarget,
                        mime: mime,
                        bytes: chunk.data,
                        source: .remoteHost,
                        isTruncated: chunk.isTruncated,
                        nextByteOffset: chunk.nextByteOffset
                    )
                }
            }
            return nil
        }

        // 3. Companion Bridge / Direct LAN `ReadArtifactFile` fallback (older bridge versions)
        if channel == .directHost {
            if let res = try? await callUnaryJSON(
                method: "ReadArtifactFile",
                body: [
                    "uri": .string(fileUri),
                    "path": .string(normalizedTarget),
                    "cascadeId": .string(cascadeId)
                ],
                timeoutInterval: 8.0
            ), res["ok"]?.boolValue != false,
               let rawContent = res["content"]?.stringValue,
               !rawContent.isEmpty {
                let respMime = res["mimeType"]?.stringValue ?? mime
                let encoding = (res["encoding"]?.stringValue ?? "utf-8").lowercased()
                if encoding == "base64", let data = Data(base64Encoded: rawContent, options: .ignoreUnknownCharacters) {
                    return Self.buildResolvedEmbedResource(
                        uri: uri,
                        normalizedTarget: normalizedTarget,
                        mime: respMime,
                        bytes: data,
                        source: .remoteHost
                    )
                } else {
                    return ResolvedEmbedResource(
                        uri: uri,
                        normalizedPath: normalizedTarget,
                        mimeType: respMime,
                        textContent: rawContent,
                        binaryData: Data(rawContent.utf8),
                        source: .remoteHost
                    )
                }
            }
        }

        // 4. Upstream `LanguageServerService/GetArtifactSnapshots` (works over Direct LAN & Official Cloud Relay!)
        if !cascadeId.isEmpty,
           let snapshots = try? await getArtifactSnapshots(cascadeId: cascadeId, instanceUuidOverride: instanceUuidOverride) {
            if let matched = snapshots.first(where: { snap in
                let snapNorm = ResolvedEmbedResource.normalizePath(snap.artifactPath)
                if snapNorm == normalizedTarget { return true }
                if !targetBaseName.isEmpty && (snapNorm as NSString).lastPathComponent.lowercased() == targetBaseName {
                    return true
                }
                return false
            }), !matched.content.isEmpty {
                return ResolvedEmbedResource(
                    uri: uri,
                    normalizedPath: normalizedTarget,
                    mimeType: mime,
                    textContent: matched.content,
                    binaryData: Data(matched.content.utf8),
                    source: .artifactSnapshot
                )
            }
        }

        // 5. Fallback Direct Cloud `ReadFile` if conversation may be hosted in Cloud Relay
        if channel == .cloudRelay && !triedDirectCloud && !cascadeId.isEmpty {
            if let chunk = await readDirectCloudFileViaOnePlatform(
                fileUri: fileUri,
                cascadeId: cascadeId,
                maxBytes: maxBytes,
                startOffset: safeOffset
            ) {
                return Self.buildResolvedEmbedResource(
                    uri: uri,
                    normalizedTarget: normalizedTarget,
                    mime: mime,
                    bytes: chunk.data,
                    source: .remoteHost,
                    isTruncated: chunk.isTruncated,
                    nextByteOffset: chunk.nextByteOffset
                )
            }
        }

        // 6. Legacy `LanguageServerService/GetRevisionArtifact` fallback
        if !cascadeId.isEmpty {
            let revBodies: [[String: JSONValue]] = [
                ["cascadeId": .string(cascadeId), "artifactPath": .string(normalizedTarget)],
                ["trajectoryId": .string(cascadeId), "fileUri": .string(fileUri)]
            ]
            for reqBody in revBodies {
                if let res = try? await callUnaryJSON(
                    method: "GetRevisionArtifact",
                    body: reqBody,
                    instanceUuidOverride: instanceUuidOverride,
                    timeoutInterval: 6.0
                ) {
                    let content = res["content"]?.stringValue
                        ?? res["artifact"]?.objectValue?["content"]?.stringValue
                        ?? res["text"]?.stringValue
                    if let content, !content.isEmpty {
                        return ResolvedEmbedResource(
                            uri: uri,
                            normalizedPath: normalizedTarget,
                            mimeType: mime,
                            textContent: content,
                            binaryData: Data(content.utf8),
                            source: .artifactSnapshot
                        )
                    }
                }
            }
        }

        return nil
    }

    public func sendPlanReviewComments(cascadeId: String, comments: [PlanInlineComment]) async throws {
        let encodedComments: [JSONValue] = comments.map { c in
            .object([
                "id": .string(c.id),
                "targetFilePath": .string(c.targetFilePath),
                "quotedSpan": .string(c.quotedSpan),
                "body": .string(c.body)
            ])
        }
        _ = try await callUnaryJSON(
            method: "SendPlanReviewComments",
            body: [
                "cascadeId": .string(cascadeId),
                "comments": .array(encodedComments)
            ]
        )
    }

    public func getTurnDiff(
        cascadeId: String,
        turnNumber: Int?,
        compareMode: DiffCompareMode = .turn,
        instanceUuidOverride: String? = nil,
        stepIndex: Int? = nil,
        isCloudHint: Bool = false
    ) async throws -> [FilePatchDiff] {
        let trimmedCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isCloud = channel == .cloudRelay
            && !trimmedCid.isEmpty
            && isKnownCloudCascade(trimmedCid, isCloudHint: isCloudHint)

        // 1. Direct Cloud OnePlatform `JetskiRemoteAgentProxyService/GetTurnDiff` for Cloud conversations
        if isCloud && !directOnePlatformCloudUnsupported {
            let candidates = buildDirectCloudConversationCandidates(for: trimmedCid)
            var lastErrorDetail: String?
            for candidate in candidates {
                let reqBytes = DirectOnePlatformCodec.encodeGetTurnDiffRequest(
                    conversationId: candidate,
                    stepIndex: stepIndex,
                    statsOnly: false
                )
                let directRes = try await callDirectOnePlatformUnary(
                    rpcMethod: "GetTurnDiff",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0,
                    allowNotFoundOn400: true
                )
                switch directRes {
                case .ok(let data):
                    if !candidate.isEmpty {
                        recordDirectCloudConversationMatch(bareOrRawId: trimmedCid, matchedId: candidate)
                    }
                    let decoded = DirectOnePlatformCodec.decodeGetTurnDiffResponse(data)
                    return decoded.fileDiffs.compactMap { entry -> FilePatchDiff? in
                        guard !entry.isArtifactFile else { return nil }
                        return Self.buildFilePatchDiffFromContents(
                            path: entry.uri,
                            originalContents: entry.originalContents,
                            modifiedContents: entry.modifiedContents,
                            explicitAdditions: entry.additions,
                            explicitDeletions: entry.deletions,
                            defaultTurn: turnNumber ?? 1,
                            defaultScope: compareMode
                        )
                    }
                case .notFound(let detail):
                    lastErrorDetail = detail
                    continue
                case .unavailable(let detail):
                    lastErrorDetail = detail
                    break
                }
            }
            let hasReachableDesktop = selectReachableRelayUuid(
                preferred: instanceUuidOverride,
                allowCrossHostFailover: true
            ) != nil
            if !hasReachableDesktop {
                throw AntigravityRPCError.httpError(
                    statusCode: 503,
                    body: lastErrorDetail ?? "Cloud GetTurnDiff unavailable"
                )
            }
        }

        // 2. Upstream Desktop `LanguageServerService/GetTrajectoryFileDiffs` for full-conversation changed files
        if stepIndex == nil {
            do {
                let trajectoryRes = try await callUnaryJSON(
                    method: "GetTrajectoryFileDiffs",
                    body: ["conversationId": .string(trimmedCid)],
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: isCloud
                )
                return Self.parseFilePatchDiffs(
                    from: trajectoryRes,
                    defaultTurn: turnNumber ?? 1,
                    defaultScope: compareMode
                )
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                    throw error
                }
            }
        }

        // 3. Upstream `LanguageServerService/GetTurnDiff` (or Companion Bridge / older host fallback)
        //    Uses verified proto fields `conversationId` + optional `stepIndex` only (never invented keys).
        var body: [String: JSONValue] = [
            "conversationId": .string(trimmedCid)
        ]
        if let stepIndex, stepIndex >= 0 {
            body["stepIndex"] = .int(stepIndex)
        }
        let res = try await callUnaryJSON(
            method: "GetTurnDiff",
            body: body,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: isCloud
        )
        return Self.parseFilePatchDiffs(from: res, defaultTurn: turnNumber ?? 1, defaultScope: compareMode)
    }

    internal static func parseFilePatchDiffs(
        from response: [String: JSONValue],
        defaultTurn: Int = 1,
        defaultScope: DiffCompareMode = .turn
    ) -> [FilePatchDiff] {
        // 1. Upstream `GetTurnDiffResponse`: `fileDiffs` map (`{ "<uri>": FileDiffData }`)
        if let fileDiffsMap = response["fileDiffs"]?.objectValue {
            let sortedKeys = fileDiffsMap.keys.sorted()
            return sortedKeys.compactMap { uriKey -> FilePatchDiff? in
                guard let obj = fileDiffsMap[uriKey]?.objectValue else { return nil }
                if obj["isArtifactFile"]?.boolValue == true { return nil }
                guard let path = nonEmptyString(uriKey) else { return nil }
                return buildFilePatchDiffFromContents(
                    path: path,
                    originalContents: obj["originalContents"]?.stringValue ?? obj["originalContent"]?.stringValue ?? "",
                    modifiedContents: obj["modifiedContents"]?.stringValue ?? obj["modifiedContent"]?.stringValue ?? "",
                    explicitAdditions: obj["additions"]?.intValue,
                    explicitDeletions: obj["deletions"]?.intValue,
                    defaultTurn: defaultTurn,
                    defaultScope: defaultScope
                )
            }
        }

        // 2. Upstream `GetTrajectoryFileDiffsResponse` (`diffs[]` with `uri` + `originalContent`/`modifiedContent`)
        //    and Companion Bridge / legacy format (`files[]` or `diffs[]` with `filePath`/`path` + `lines`/`hunks`/`patch`)
        guard let rawFiles = response["files"]?.arrayValue ?? response["diffs"]?.arrayValue else {
            return []
        }
        return rawFiles.compactMap { entry -> FilePatchDiff? in
            guard let obj = entry.objectValue else { return nil }
            if obj["isArtifactFile"]?.boolValue == true
                || obj["isKnowledgeFile"]?.boolValue == true
                || obj["isNoop"]?.boolValue == true {
                return nil
            }
            guard let path = nonEmptyString(
                obj["filePath"]?.stringValue
                    ?? obj["path"]?.stringValue
                    ?? obj["uri"]?.stringValue
            ) else {
                return nil
            }
            let turn = obj["turnNumber"]?.intValue ?? defaultTurn
            let hasRawContents = obj["originalContent"] != nil
                || obj["modifiedContent"] != nil
                || obj["originalContents"] != nil
                || obj["modifiedContents"] != nil
            if obj["lines"]?.arrayValue == nil
                && obj["hunks"]?.arrayValue == nil
                && obj["patch"]?.stringValue == nil
                && obj["unifiedDiff"]?.stringValue == nil
                && hasRawContents {
                let orig = obj["originalContent"]?.stringValue ?? obj["originalContents"]?.stringValue ?? ""
                let mod = obj["modifiedContent"]?.stringValue ?? obj["modifiedContents"]?.stringValue ?? ""
                return buildFilePatchDiffFromContents(
                    path: path,
                    originalContents: orig,
                    modifiedContents: mod,
                    explicitAdditions: obj["additions"]?.intValue,
                    explicitDeletions: obj["deletions"]?.intValue,
                    defaultTurn: turn,
                    defaultScope: defaultScope
                )
            }

            let statusLetter = GitFileStatusLetter(
                rawValue: (obj["statusLetter"]?.stringValue ?? obj["status"]?.stringValue ?? "M").uppercased()
            ) ?? .modified
            let isStaged = obj["isStaged"]?.boolValue ?? false
            let isReviewed = obj["isReviewed"]?.boolValue ?? false
            let scope = DiffCompareMode(rawValue: obj["compareScope"]?.stringValue ?? "") ?? defaultScope
            let hunkHeader = obj["hunkHeader"]?.stringValue ?? "@@ -1,1 +1,1 @@"

            var parsedLines: [DiffLine] = []
            if let rawLines = obj["lines"]?.arrayValue {
                for (idx, lineVal) in rawLines.enumerated() {
                    guard let lObj = lineVal.objectValue else { continue }
                    let kindStr = (lObj["kind"]?.stringValue ?? "context").lowercased()
                    let lineKind: DiffLine.Kind
                    switch kindStr {
                    case "addition", "add", "+": lineKind = .addition
                    case "deletion", "del", "-": lineKind = .deletion
                    case "hunkheader", "hunk": lineKind = .hunkHeader
                    default: lineKind = .context
                    }
                    parsedLines.append(
                        DiffLine(
                            id: lObj["id"]?.intValue ?? idx,
                            kind: lineKind,
                            oldLineNumber: lObj["oldLineNumber"]?.intValue,
                            newLineNumber: lObj["newLineNumber"]?.intValue,
                            text: lObj["text"]?.stringValue ?? "",
                            wordHighlightRange: lObj["wordHighlightRange"]?.stringValue
                        )
                    )
                }
            } else if let rawHunks = obj["hunks"]?.arrayValue {
                var runningId = 0
                for hVal in rawHunks {
                    guard let hObj = hVal.objectValue else { continue }
                    if let hdr = nonEmptyString(hObj["header"]?.stringValue) {
                        parsedLines.append(DiffLine(id: runningId, kind: .hunkHeader, text: hdr))
                        runningId += 1
                    }
                    for lineVal in hObj["lines"]?.arrayValue ?? [] {
                        guard let lObj = lineVal.objectValue else { continue }
                        let kindStr = (lObj["kind"]?.stringValue ?? "context").lowercased()
                        let lineKind: DiffLine.Kind = (kindStr == "addition" || kindStr == "+")
                            ? .addition
                            : ((kindStr == "deletion" || kindStr == "-") ? .deletion : .context)
                        parsedLines.append(
                            DiffLine(
                                id: runningId,
                                kind: lineKind,
                                oldLineNumber: lObj["oldLineNumber"]?.intValue,
                                newLineNumber: lObj["newLineNumber"]?.intValue,
                                text: lObj["text"]?.stringValue ?? ""
                            )
                        )
                        runningId += 1
                    }
                }
            } else if let rawPatch = obj["patch"]?.stringValue ?? obj["unifiedDiff"]?.stringValue {
                parsedLines = parseUnifiedDiffText(rawPatch)
            }

            let additions = obj["additions"]?.intValue ?? parsedLines.filter { $0.kind == .addition }.count
            let deletions = obj["deletions"]?.intValue ?? parsedLines.filter { $0.kind == .deletion }.count

            return FilePatchDiff(
                turnNumber: turn,
                filePath: path,
                additions: additions,
                deletions: deletions,
                hunkHeader: hunkHeader,
                isReviewed: isReviewed,
                statusLetter: statusLetter,
                isStaged: isStaged,
                compareScope: scope,
                lines: parsedLines
            )
        }
    }

    internal static func buildFilePatchDiffFromContents(
        path: String,
        originalContents: String,
        modifiedContents: String,
        explicitAdditions: Int? = nil,
        explicitDeletions: Int? = nil,
        defaultTurn: Int = 1,
        defaultScope: DiffCompareMode = .turn
    ) -> FilePatchDiff? {
        let built = FilePatchDiff.buildDiffLinesFromContents(
            original: originalContents,
            modified: modifiedContents
        )
        let additions: Int
        if let exp = explicitAdditions, exp > 0 || built.additions == 0 {
            additions = exp
        } else {
            additions = built.additions
        }
        let deletions: Int
        if let exp = explicitDeletions, exp > 0 || built.deletions == 0 {
            deletions = exp
        } else {
            deletions = built.deletions
        }
        if built.lines.isEmpty && additions == 0 && deletions == 0 {
            return nil
        }
        return FilePatchDiff(
            turnNumber: defaultTurn,
            filePath: path,
            additions: additions,
            deletions: deletions,
            hunkHeader: built.firstHunkHeader.isEmpty ? "@@ -1,1 +1,1 @@" : built.firstHunkHeader,
            isReviewed: false,
            statusLetter: built.statusLetter,
            isStaged: false,
            compareScope: defaultScope,
            lines: built.lines
        )
    }

    internal static func parseUnifiedDiffText(_ unifiedDiff: String) -> [DiffLine] {
        FilePatchDiff.parseUnifiedDiffText(unifiedDiff)
    }

    public func revertDiffHunk(cascadeId: String, filePath: String, hunkHeader: String? = nil) async throws {
        var body: [String: JSONValue] = [
            "cascadeId": .string(cascadeId),
            "filePath": .string(filePath)
        ]
        if let hunkHeader {
            body["hunkHeader"] = .string(hunkHeader)
        }
        _ = try await callUnaryJSON(method: "RevertDiffHunk", body: body)
    }

    public func sendDiffReviewComments(cascadeId: String, comments: [DiffLineComment]) async throws {
        let encoded: [JSONValue] = comments.map { c in
            .object([
                "id": .string(c.id),
                "filePath": .string(c.filePath),
                "lineNumber": .int(c.lineNumber),
                "body": .string(c.body)
            ])
        }
        _ = try await callUnaryJSON(
            method: "SendDiffReviewComments",
            body: [
                "cascadeId": .string(cascadeId),
                "comments": .array(encoded)
            ]
        )
    }

    // MARK: - Antigravity 2.0 (v2.33) Git VCS, Overview, Side Question, Permissions & Customizations RPCs

    private static func toFileURIForGit(_ filePath: String) -> String {
        let trimmed = filePath.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.lowercased().hasPrefix("file://") { return trimmed }
        if trimmed.hasPrefix("/") { return "file://\(trimmed)" }
        return trimmed
    }

    public func gitStageFile(cascadeId: String, filePath: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "GitStage",
                body: [
                    "conversationId": .string(cascadeId),
                    "uris": .array([.string(Self.toFileURIForGit(filePath))])
                ]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "GitStageFile",
            body: ["cascadeId": .string(cascadeId), "filePath": .string(filePath)]
        )
    }

    public func gitUnstageFile(cascadeId: String, filePath: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "GitUnstage",
                body: [
                    "conversationId": .string(cascadeId),
                    "uris": .array([.string(Self.toFileURIForGit(filePath))])
                ]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "GitUnstageFile",
            body: ["cascadeId": .string(cascadeId), "filePath": .string(filePath)]
        )
    }

    public func gitDiscardFile(cascadeId: String, filePath: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "GitDiscard",
                body: [
                    "conversationId": .string(cascadeId),
                    "uris": .array([.string(Self.toFileURIForGit(filePath))])
                ]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "GitDiscardFile",
            body: ["cascadeId": .string(cascadeId), "filePath": .string(filePath)]
        )
    }

    public func gitCommitChanges(cascadeId: String, draft: GitCommitDraft) async throws -> GitCommitResult {
        let res = try await callUnaryJSON(
            method: "GitCommit",
            body: [
                "conversationId": .string(cascadeId),
                "cascadeId": .string(cascadeId),
                "message": .string(draft.message),
                "includeUnstaged": .bool(draft.includeUnstaged),
                "amend": .bool(draft.amend)
            ]
        )
        return GitCommitResult(
            commitSha: Self.nonEmptyString(res["commitId"]?.stringValue)
                ?? Self.nonEmptyString(res["commit_id"]?.stringValue)
                ?? Self.nonEmptyString(res["commitSha"]?.stringValue)
                ?? String(UUID().uuidString.prefix(7)).lowercased(),
            commitMessage: res["commitMessage"]?.stringValue ?? draft.message,
            branchName: res["branchName"]?.stringValue ?? "main",
            pushed: res["pushed"]?.boolValue ?? false
        )
    }

    public func gitPushBranch(cascadeId: String, branchName: String) async throws -> Bool {
        let res = try await callUnaryJSON(
            method: "GitPush",
            body: [
                "conversationId": .string(cascadeId),
                "cascadeId": .string(cascadeId),
                "branchName": .string(branchName)
            ]
        )
        return res["pushed"]?.boolValue ?? res["ok"]?.boolValue ?? true
    }

    public func fetchConversationOverview(cascadeId: String) async throws -> ConversationOverviewSnapshot {
        let res = try await callUnaryJSON(
            method: "GetConversationOverview",
            body: ["cascadeId": .string(cascadeId)]
        )
        let subagents: [SubagentPayload] = (res["subagents"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue else { return nil }
            return SubagentPayload(
                subagentId: obj["subagentId"]?.stringValue ?? obj["id"]?.stringValue ?? UUID().uuidString,
                role: obj["role"]?.stringValue ?? "Subagent",
                typeName: obj["typeName"]?.stringValue ?? "self",
                modelLabel: obj["modelLabel"]?.stringValue ?? "Gemini 4 Hydrogen",
                status: CortexStepStatus.from(jsonName: obj["status"]?.stringValue ?? "IN_PROGRESS"),
                summary: obj["summary"]?.stringValue ?? "",
                waitingApprovalTitle: obj["waitingApprovalTitle"]?.stringValue
            )
        }
        let bgTasks: [BackgroundTaskItem] = (res["backgroundTasks"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue else { return nil }
            return BackgroundTaskItem(
                id: obj["id"]?.stringValue ?? UUID().uuidString,
                title: obj["title"]?.stringValue ?? "Background Task",
                commandSummary: obj["commandSummary"]?.stringValue ?? "",
                status: CortexStepStatus.from(jsonName: obj["status"]?.stringValue ?? "IN_PROGRESS"),
                elapsedLabel: obj["elapsedLabel"]?.stringValue ?? "running",
                canCancel: obj["canCancel"]?.boolValue ?? true
            )
        }
        let goals: [ConversationGoalItem] = (res["goals"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue else { return nil }
            return ConversationGoalItem(
                id: obj["id"]?.stringValue ?? UUID().uuidString,
                title: obj["title"]?.stringValue ?? "Goal",
                status: CortexStepStatus.from(jsonName: obj["status"]?.stringValue ?? "IN_PROGRESS"),
                progressText: obj["progressText"]?.stringValue ?? "Active"
            )
        }
        let prs: [GitHubPullRequestInfo] = (res["pullRequests"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue,
                  let repo = obj["ownerRepo"]?.stringValue,
                  let num = obj["number"]?.intValue else { return nil }
            let isMerged = (obj["merged"]?.boolValue == true)
                || !(obj["mergedAt"]?.stringValue ?? obj["merged_at"]?.stringValue ?? "").isEmpty
            let isDraft = obj["draft"]?.boolValue == true
            return GitHubPullRequestInfo(
                ownerRepo: repo,
                number: num,
                title: obj["title"]?.stringValue ?? "PR #\(num)",
                state: GitHubPullRequestInfo.PRState.normalized(
                    rawState: obj["state"]?.stringValue,
                    merged: isMerged,
                    draft: isDraft
                ),
                checksSummary: obj["checksSummary"]?.stringValue ?? "",
                url: obj["url"]?.stringValue ?? "https://github.com/\(repo)/pull/\(num)",
                additions: obj["additions"]?.intValue ?? 0,
                deletions: obj["deletions"]?.intValue ?? 0
            )
        }
        let modifiedFiles = (res["modifiedFiles"]?.arrayValue ?? []).compactMap(\.stringValue)
        let docLinks = (res["documentLinks"]?.arrayValue ?? []).compactMap(\.stringValue)

        return ConversationOverviewSnapshot(
            reviewAdditions: res["reviewAdditions"]?.intValue ?? 0,
            reviewDeletions: res["reviewDeletions"]?.intValue ?? 0,
            modifiedFiles: modifiedFiles,
            subagents: subagents,
            backgroundTasks: bgTasks,
            goals: goals,
            artifacts: [],
            documentLinks: docLinks,
            pullRequests: prs
        )
    }

    public func cancelBackgroundTask(cascadeId: String, taskId: String) async throws {
        _ = try await callUnaryJSON(
            method: "CancelBackgroundTask",
            body: ["cascadeId": .string(cascadeId), "taskId": .string(taskId)]
        )
    }

    public func stopSubagent(cascadeId: String, subagentId: String) async throws {
        let targetId = subagentId.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            _ = try await callUnaryJSON(
                method: "ForceStopCascadeTree",
                body: ["conversationId": .string(targetId.isEmpty ? cascadeId : targetId)]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "StopSubagent",
            body: ["cascadeId": .string(cascadeId), "subagentId": .string(subagentId)]
        )
    }

    public func sendSideQuestion(
        cascadeId: String,
        question: String,
        threadId: String
    ) async throws -> SideQuestionMessage {
        let res = try await callUnaryJSON(
            method: "SendSideQuestion",
            body: [
                "cascadeId": .string(cascadeId),
                "threadId": .string(threadId),
                "question": .string(question)
            ]
        )
        let answer = Self.nonEmptyString(res["answer"]?.stringValue)
            ?? Self.nonEmptyString(res["response"]?.stringValue)
            ?? "Read-only side answer for: \(question)"
        return SideQuestionMessage(isUser: false, text: answer)
    }

    /// Fetches the code-edit revert preview for rewinding a conversation to `stepIndex`
    /// (the last kept step index; pass `clickedUserStepIndex - 1` to undo a user message).
    ///
    /// - Cloud sessions derive affected files locally from `cachedSteps` (matching Antigravity
    ///   Browser `/remote`, since `JetskiRemoteAgentProxyService` has no `GetRevertPreview` RPC).
    /// - Desktop sessions call `LanguageServerService/GetRevertPreview` and gracefully fall back
    ///   to local step-derived previews when unavailable.
    public func getRevertPreview(
        cascadeId: String,
        stepIndex: Int,
        cachedSteps: [CascadeStep] = [],
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil
    ) async -> RevertPreviewResult {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloudHint: isCloud)
        if channel == .cloudRelay && isRemoteCloud {
            return RevertPreviewResult(
                files: RevertPreviewResult.deriveLocally(from: cachedSteps, targetStepIndex: stepIndex),
                supportsConversationOnly: true,
                isDerivedLocally: true
            )
        }
        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: trimmed) ?? instanceUuidOverride)
            : instanceUuidOverride
        let profile = capabilityProfile(forHostKey: capabilityHostKey(for: effectiveInstanceUuid))
        let supportsConversationOnly = profile.parsedVersion.map {
            $0 >= AntigravitySemVer(major: 2, minor: 15, patch: 0)
        } ?? true
        do {
            let res = try await callUnaryJSON(
                method: "GetRevertPreview",
                body: [
                    "cascadeId": .string(trimmed),
                    "stepIndex": .int(stepIndex)
                ],
                instanceUuidOverride: effectiveInstanceUuid,
                timeoutInterval: 8.0
            )
            let rawPreviews = res["codeEditPreviews"]?.arrayValue ?? []
            let files: [RevertFilePreview] = rawPreviews.compactMap { elem in
                guard let obj = elem.objectValue,
                      let rawUri = obj["fileUri"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !rawUri.isEmpty else {
                    return nil
                }
                let action = RevertCodeActionType.fromRawOrWire(obj["actionType"]?.stringValue)
                var additions = 0
                var deletions = 0
                if let diffLines = obj["diff"]?.objectValue?["lines"]?.arrayValue {
                    for lineVal in diffLines {
                        guard let lineObj = lineVal.objectValue,
                              let lineType = lineObj["type"]?.stringValue?.uppercased() else {
                            continue
                        }
                        if lineType.contains("INSERT") || lineType.contains("ADD") || lineType == "1" {
                            additions += 1
                        } else if lineType.contains("DELETE") || lineType.contains("REMOVE") || lineType == "2" {
                            deletions += 1
                        }
                    }
                }
                let stripped = rawUri.hasPrefix("file://") ? String(rawUri.dropFirst(7)) : rawUri
                let display = (stripped as NSString).lastPathComponent
                return RevertFilePreview(
                    fileUri: rawUri,
                    displayPath: display.isEmpty ? rawUri : display,
                    actionType: action,
                    additions: additions,
                    deletions: deletions
                )
            }
            return RevertPreviewResult(
                files: files,
                supportsConversationOnly: supportsConversationOnly,
                isDerivedLocally: false
            )
        } catch {
            let localFallback = RevertPreviewResult.deriveLocally(from: cachedSteps, targetStepIndex: stepIndex)
            let errMsg = Self.formatRevertPreviewFallbackError(error, hasLocalFiles: !localFallback.isEmpty)
            return RevertPreviewResult(
                files: localFallback,
                errorMessage: errMsg,
                supportsConversationOnly: supportsConversationOnly,
                isDerivedLocally: true
            )
        }
    }

    private static func formatRevertPreviewFallbackError(
        _ error: Error,
        hasLocalFiles: Bool
    ) -> String? {
        if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            return nil
        }
        let raw = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        let lower = raw.lowercased()
        if lower.contains("step_index out of bounds") || lower.contains("out of bounds") {
            return hasLocalFiles ? nil : "Preview unavailable while this turn is syncing."
        }
        var cleaned = raw
        if let errIdRegex = try? NSRegularExpression(pattern: #"\s*\(error ID:[^)]*\)"#, options: [.caseInsensitive]) {
            let range = NSRange(cleaned.startIndex..., in: cleaned)
            cleaned = errIdRegex.stringByReplacingMatches(in: cleaned, range: range, withTemplate: "")
        }
        if let httpRegex = try? NSRegularExpression(pattern: #"^HTTP\s+\d+:\s*"#, options: [.caseInsensitive]) {
            let range = NSRange(cleaned.startIndex..., in: cleaned)
            cleaned = httpRegex.stringByReplacingMatches(in: cleaned, range: range, withTemplate: "")
        }
        if let prefixRegex = try? NSRegularExpression(pattern: #"^failed to get revert preview:\s*"#, options: [.caseInsensitive]) {
            let range = NSRange(cleaned.startIndex..., in: cleaned)
            cleaned = prefixRegex.stringByReplacingMatches(in: cleaned, range: range, withTemplate: "")
        }
        cleaned = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)
        return cleaned.isEmpty ? "Preview unavailable." : cleaned
    }

    /// Rewinds a conversation so `stepIndex` is the last kept step index (passing
    /// `clickedUserStepIndex - 1` removes the clicked user message and all subsequent steps,
    /// matching Antigravity Browser).
    ///
    /// - Cloud sessions dispatch 1-hop Direct OnePlatform
    ///   `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/RevertCascadeToStep`.
    /// - Desktop sessions dispatch `exa.language_server_pb.LanguageServerService/RevertToCascadeStep`.
    ///   When `conversationOnly` is `true`, unknown-field stripping is disabled so older Desktop
    ///   hosts never silently strip `conversationOnly` and unexpectedly revert workspace files.
    public func revertConversationToStep(
        cascadeId: String,
        stepIndex: Int,
        conversationOnly: Bool = false,
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil
    ) async throws {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloudHint: isCloud)
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if channel == .cloudRelay && isRemoteCloud {
            if directOnePlatformCloudUnsupported {
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(operation: "revert conversation", reason: "disabled")
                }
            } else {
                let candidates = buildDirectCloudConversationCandidates(for: trimmed)
                if candidates.isEmpty && !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "revert conversation",
                        reason: "http-404:conversation-not-found"
                    )
                }
                let startTs = Date()
                let requestId = "revert-\(UUID().uuidString.lowercased())"
                var lastReason = "not-found"
                for candidate in candidates {
                    if Task.isCancelled { throw CancellationError() }
                    let bodyData = DirectOnePlatformCodec.encodeRevertCascadeToStepRequest(
                        conversationId: candidate,
                        stepIndex: stepIndex,
                        conversationOnly: conversationOnly,
                        requestId: requestId
                    )
                    do {
                        let res = try await callDirectOnePlatformUnary(
                            rpcMethod: "RevertCascadeToStep",
                            requestBody: bodyData,
                            timeoutInterval: 15.0,
                            allowNotFoundOn400: true
                        )
                        switch res {
                        case .ok:
                            recordDirectCloudConversationMatch(bareOrRawId: trimmed, matchedId: candidate)
                            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                            Self.logStepSyncDiagnostic("CloudRevert(directCloud) OK cid=\(String(trimmed.prefix(28))) step=\(stepIndex) convOnly=\(conversationOnly) t=\(ms)ms")
                            return
                        case .notFound(let detail):
                            lastReason = detail
                            continue
                        case .unavailable(let reason):
                            lastReason = reason
                            break
                        }
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch {
                        if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                            throw CancellationError()
                        }
                        lastReason = (error as? URLError)?.code == .timedOut
                            ? "timeout"
                            : String(error.localizedDescription.prefix(80))
                        break
                    }
                    if directOnePlatformCloudUnsupported
                        || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                        break
                    }
                }
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudRevert(directCloud) failed cid=\(String(trimmed.prefix(28))) reason=\(lastReason) t=\(ms)ms")
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "revert conversation",
                        reason: lastReason,
                        timedOut: lastReason == "timeout"
                    )
                }
                let allKnownDesktopsOffline = !cachedRelayInstances.isEmpty
                    && !cachedRelayInstances.contains(where: \.status.isReachable)
                if allKnownDesktopsOffline && !directOnePlatformCloudUnsupported {
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "Antigravity Cloud could not revert conversation (\(lastReason))."
                    )
                }
            }
        }

        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: trimmed) ?? instanceUuidOverride)
            : instanceUuidOverride
        var body: [String: JSONValue] = [
            "cascadeId": .string(trimmed),
            "stepIndex": .int(stepIndex)
        ]
        if conversationOnly {
            body["conversationOnly"] = .bool(true)
        }
        do {
            _ = try await callUnaryJSON(
                method: "RevertToCascadeStep",
                body: body,
                instanceUuidOverride: effectiveInstanceUuid,
                // Safety by default: NEVER silently strip `conversationOnly=true` on older hosts,
                // which would unexpectedly revert workspace files when the user opted out!
                allowStripUnknownFields: !conversationOnly
            )
        } catch let AntigravityRPCError.httpError(statusCode, errBody) where conversationOnly {
            if let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: errBody),
               unknownField.caseInsensitiveCompare("conversationOnly") == .orderedSame
                || unknownField.caseInsensitiveCompare("conversation_only") == .orderedSame {
                throw AntigravityRPCError.httpError(
                    statusCode: 400,
                    body: "This Antigravity Desktop version does not support conversation-only undo. Update Antigravity Desktop or enable 'Revert file changes'."
                )
            }
            throw AntigravityRPCError.httpError(statusCode: statusCode, body: errBody)
        }
    }

    /// Forks an existing conversation from `forkAtStepIndex` into a new independent conversation,
    /// matching Antigravity Browser 2.38.0 (`Yhd` / `ForkConversation`).
    ///
    /// - Cloud sessions dispatch 1-hop Direct OnePlatform
    ///   `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/ForkConversation`.
    /// - Desktop / Relay sessions dispatch `exa.language_server_pb.LanguageServerService/ForkConversation`
    ///   with `allowStripUnknownFields: false` so older hosts never silently drop `targetForkWorkspace`
    ///   or `forkAtStepIndex`.
    public func forkConversation(
        sourceCascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget = .currentWorkspace,
        sourceWorkspaceUris: [String] = [],
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil
    ) async throws -> ForkConversationResult {
        let trimmed = sourceCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloudHint: isCloud)
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if channel == .cloudRelay && isRemoteCloud {
            if directOnePlatformCloudUnsupported {
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(operation: "fork conversation", reason: "disabled")
                }
            } else {
                let candidates = buildDirectCloudConversationCandidates(for: trimmed)
                if candidates.isEmpty && !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "fork conversation",
                        reason: "http-404:conversation-not-found"
                    )
                }
                let startTs = Date()
                var lastReason = "not-found"
                for candidate in candidates {
                    if Task.isCancelled { throw CancellationError() }
                    let bodyData = DirectOnePlatformCodec.encodeForkConversationRequest(
                        sourceConversationId: candidate,
                        target: target,
                        forkStepIndex: forkAtStepIndex >= 0 ? forkAtStepIndex : nil
                    )
                    do {
                        let res = try await callDirectOnePlatformUnary(
                            rpcMethod: "ForkConversation",
                            requestBody: bodyData,
                            timeoutInterval: 30.0,
                            allowNotFoundOn400: true
                        )
                        switch res {
                        case .ok(let data):
                            let decoded = DirectOnePlatformCodec.decodeForkConversationResponse(data)
                            let newId = decoded.newCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
                            if newId.isEmpty {
                                throw AntigravityRPCError.httpError(
                                    statusCode: 502,
                                    body: "The server returned no conversation to fork into."
                                )
                            }
                            recordDirectCloudConversationMatch(bareOrRawId: trimmed, matchedId: candidate)
                            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                            Self.logStepSyncDiagnostic("CloudFork(directCloud) OK cid=\(String(trimmed.prefix(28))) -> \(String(newId.prefix(28))) step=\(forkAtStepIndex) target=\(target.rawValue) t=\(ms)ms")
                            return ForkConversationResult(
                                newCascadeId: newId,
                                newWorkspaceUri: decoded.newWorkspaceUri,
                                newWorkspaceName: decoded.newWorkspaceName,
                                forkedAtStepIndex: decoded.forkedAtStepIndex,
                                newProjectId: decoded.newProjectId,
                                newEnvironmentId: decoded.newEnvironmentId,
                                warnings: decoded.warnings
                            )
                        case .notFound(let detail):
                            lastReason = detail
                            continue
                        case .unavailable(let reason):
                            lastReason = reason
                            break
                        }
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch let rpcErr as AntigravityRPCError {
                        throw rpcErr
                    } catch {
                        if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                            throw CancellationError()
                        }
                        lastReason = (error as? URLError)?.code == .timedOut
                            ? "timeout"
                            : String(error.localizedDescription.prefix(80))
                        break
                    }
                    if directOnePlatformCloudUnsupported
                        || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                        break
                    }
                }
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudFork(directCloud) failed cid=\(String(trimmed.prefix(28))) reason=\(lastReason) t=\(ms)ms")
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "fork conversation",
                        reason: lastReason,
                        timedOut: lastReason == "timeout"
                    )
                }
                let allKnownDesktopsOffline = !cachedRelayInstances.isEmpty
                    && !cachedRelayInstances.contains(where: \.status.isReachable)
                if allKnownDesktopsOffline && !directOnePlatformCloudUnsupported {
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "Antigravity Cloud could not fork conversation (\(lastReason))."
                    )
                }
            }
        }

        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: trimmed) ?? instanceUuidOverride)
            : instanceUuidOverride
        var seenUris: Set<String> = []
        let cleanWorkspaceUris = sourceWorkspaceUris
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && seenUris.insert($0).inserted }
        var body: [String: JSONValue] = [
            "sourceCascadeId": .string(trimmed)
        ]
        if forkAtStepIndex >= 0 {
            body["forkAtStepIndex"] = .int(forkAtStepIndex)
        }
        if target != .unspecified {
            body["targetForkWorkspace"] = .string(target.rawValue)
        }
        if !cleanWorkspaceUris.isEmpty {
            body["sourceWorkspaceUris"] = .array(cleanWorkspaceUris.map { .string($0) })
        }

        let res = try await callUnaryJSON(
            method: "ForkConversation",
            body: body,
            instanceUuidOverride: effectiveInstanceUuid,
            // Safety by default: NEVER silently strip `targetForkWorkspace` or `forkAtStepIndex`.
            allowStripUnknownFields: false
        )
        let newCascadeId = (
            res["newCascadeId"]?.stringValue
                ?? res["new_cascade_id"]?.stringValue
                ?? res["newConversationId"]?.stringValue
                ?? res["new_conversation_id"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !newCascadeId.isEmpty else {
            throw AntigravityRPCError.httpError(
                statusCode: 502,
                body: "The server returned no conversation to fork into."
            )
        }
        let newWorkspaceUri = (
            res["newWorkspaceUri"]?.stringValue
                ?? res["new_workspace_uri"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        let newWorkspaceName = (
            res["newWorkspaceName"]?.stringValue
                ?? res["new_workspace_name"]?.stringValue
                ?? res["newWorkspaceDisplayName"]?.stringValue
                ?? res["new_workspace_display_name"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        let forkedAt = res["forkedAtStepIndex"]?.intValue
            ?? res["forked_at_step_index"]?.intValue
            ?? res["forkedStepIndex"]?.intValue
            ?? res["forked_step_index"]?.intValue
            ?? forkAtStepIndex
        let newProjectId = (
            res["newProjectId"]?.stringValue
                ?? res["new_project_id"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        let newEnvironmentId = (
            res["newEnvironmentId"]?.stringValue
                ?? res["new_environment_id"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        let warnings = (res["warnings"]?.arrayValue ?? [])
            .compactMap { $0.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        return ForkConversationResult(
            newCascadeId: newCascadeId,
            newWorkspaceUri: newWorkspaceUri,
            newWorkspaceName: newWorkspaceName,
            forkedAtStepIndex: forkedAt,
            newProjectId: newProjectId,
            newEnvironmentId: newEnvironmentId,
            warnings: warnings
        )
    }

    /// Dispatches assistant message thumbs-up / thumbs-down feedback via
    /// `LanguageServerService/RecordAnalyticsEvent`, matching Antigravity Browser's
    /// `agent_response_feedback_submitted` telemetry payload.
    public func recordResponseFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind,
        modelName: String = "",
        executionId: String = "",
        instanceUuidOverride: String? = nil
    ) async throws {
        _ = try await callUnaryJSON(
            method: "RecordAnalyticsEvent",
            body: [
                "metadata": .object([
                    "ideName": .string("antigravity")
                ]),
                "eventName": .string("agent_response_feedback_submitted"),
                "extra": .object([
                    "feedbackKind": .string(feedback.rawValue),
                    "trajectoryId": .string(cascadeId),
                    "executionId": .string(executionId),
                    "modelName": .string(modelName),
                    "stepIndex": .string(stepIndex >= 0 ? String(stepIndex) : "")
                ])
            ],
            instanceUuidOverride: instanceUuidOverride
        )
    }

    /// Builds the 4 sequential single-field `JetboxWriteState` payloads matching Antigravity Web's
    /// `Settings > General > Permissions > This computer` preset write sequence.
    public static func buildJetboxUserSettingsPayloads(
        for preset: AgentPermissionPreset
    ) -> [(fieldName: String, body: [String: JSONValue])] {
        let resolved = preset.resolvedForRuntime(isRemote: false)
        let sandboxEnabled: Bool
        let autoExecEnum: Int
        let nonWorkspacePolicyEnum: Int
        let presetEnum: Int
        switch resolved {
        case .requestReview:
            sandboxEnabled = false
            autoExecEnum = 1 // CascadeCommandsAutoExecution.OFF
            nonWorkspacePolicyEnum = 2 // AgentSettingPolicy.ASK
            presetEnum = 2 // AgentPermissionPreset.REQUEST_REVIEW
        case .defaultPolicy, .inheritGlobal:
            sandboxEnabled = true
            autoExecEnum = 4 // CascadeCommandsAutoExecution.PROCEED_IN_SANDBOX
            nonWorkspacePolicyEnum = 2 // AgentSettingPolicy.ASK
            presetEnum = 1 // AgentPermissionPreset.DEFAULT
        case .auto:
            sandboxEnabled = true
            autoExecEnum = 2 // CascadeCommandsAutoExecution.AUTO
            nonWorkspacePolicyEnum = 2 // AgentSettingPolicy.ASK
            presetEnum = 6 // AgentPermissionPreset.AUTO
        case .turbo:
            sandboxEnabled = false
            autoExecEnum = 3 // CascadeCommandsAutoExecution.EAGER
            nonWorkspacePolicyEnum = 1 // AgentSettingPolicy.ALLOW
            presetEnum = 3 // AgentPermissionPreset.TURBO
        }
        func wrap(_ fieldName: String, _ value: JSONValue) -> (fieldName: String, body: [String: JSONValue]) {
            (
                fieldName: fieldName,
                body: [
                    "userConfig": .object([
                        "userSettings": .object([
                            fieldName: value
                        ])
                    ])
                ]
            )
        }
        return [
            wrap("enableTerminalSandbox", .bool(sandboxEnabled)),
            wrap("autoExecutionPolicy", .int(autoExecEnum)),
            wrap("nonWorkspaceFileAccessPolicy", .int(nonWorkspacePolicyEnum)),
            wrap("permissionPreset", .int(presetEnum))
        ]
    }

    private actor JetboxStateSnapshotBox {
        var resolvedPreset: AgentPermissionPreset?
        var finished = false
        var streamError: Error?

        func setPreset(_ preset: AgentPermissionPreset) {
            if resolvedPreset == nil {
                resolvedPreset = preset
            }
        }

        func markFinished(error: Error? = nil) {
            finished = true
            if streamError == nil {
                streamError = error
            }
        }

        func snapshot() -> (preset: AgentPermissionPreset?, finished: Bool, error: Error?) {
            (resolvedPreset, finished, streamError)
        }
    }

    /// Fetches synced global permission settings (`This Computer` + `Remote`) from the paired Desktop host.
    /// Never swallows `401`/`403` Unauthorized errors.
    public func fetchSyncedPermissionSettings(
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil
    ) async throws -> SyncedPermissionSettingsSnapshot {
        let effectiveUuid = instanceUuidOverride ?? resolvedInstanceUuid
        let effectiveHostName = (originHostName?.isEmpty == false) ? originHostName : initialHostName

        var localPreset: AgentPermissionPreset?
        var localSynced = false
        do {
            let resp = try await callUnaryJSON(
                method: "JetboxReadUserConfig",
                body: [:],
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 6.0
            )
            if let parsed = Self.decodeLocalPermissionPresetFromUserConfig(resp) {
                localPreset = parsed
                localSynced = true
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch let auth as AntigravityRPCError {
            if case .unauthorized = auth { throw auth }
        } catch {
            // Fall through to 1-frame JetboxSubscribeToState snapshot below.
        }

        if !localSynced {
            do {
                let stream = try subscribeEnvelopeStream(
                    method: "JetboxSubscribeToState",
                    requestPayload: [:],
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false
                )
                let box = JetboxStateSnapshotBox()
                let readerTask = Task {
                    do {
                        for try await event in stream {
                            if let parsed = Self.decodeLocalPermissionPresetFromUserConfig(event) {
                                await box.setPreset(parsed)
                                await box.markFinished()
                                break
                            }
                        }
                        await box.markFinished()
                    } catch {
                        await box.markFinished(error: error)
                    }
                }
                defer { readerTask.cancel() }

                let deadline = Date().addingTimeInterval(3.0)
                while Date() < deadline {
                    let st = await box.snapshot()
                    if let preset = st.preset {
                        localPreset = preset
                        localSynced = true
                        break
                    }
                    if st.finished {
                        if let err = st.error,
                           case AntigravityRPCError.unauthorized = err {
                            throw err
                        }
                        break
                    }
                    try? await Task.sleep(nanoseconds: 40_000_000)
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
            } catch {
                // Best-effort read; leave localSynced = false.
            }
        }

        var remotePreset: AgentPermissionPreset?
        var remoteSynced = false
        do {
            let remoteResp = try await callUnaryJSON(
                method: "GetPermissionSettings",
                body: [:],
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 6.0
            )
            remotePreset = Self.decodeRemotePermissionPresetFromSettings(remoteResp)
            remoteSynced = true
        } catch is CancellationError {
            throw CancellationError()
        } catch let auth as AntigravityRPCError {
            if case .unauthorized = auth { throw auth }
        } catch {
            // Older hosts without GetPermissionSettings leave remoteSynced = false.
        }

        return SyncedPermissionSettingsSnapshot(
            localPreset: localPreset,
            remotePreset: remotePreset,
            localSyncedFromHost: localSynced,
            remoteSyncedFromHost: remoteSynced,
            hostInstanceId: effectiveUuid,
            hostName: effectiveHostName
        )
    }

    /// Writes the paired Desktop (`This Computer`) global permission preset via sequential `JetboxWriteState` updates.
    public func writeLocalPermissionPreset(
        _ preset: AgentPermissionPreset,
        instanceUuidOverride: String? = nil
    ) async throws {
        let payloads = Self.buildJetboxUserSettingsPayloads(for: preset)
        let optionalNewFields: Set<String> = ["nonWorkspaceFileAccessPolicy", "permissionPreset"]
        var coreFieldsSucceeded = 0
        for item in payloads {
            do {
                _ = try await callUnaryJSON(
                    method: "JetboxWriteState",
                    body: item.body,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 10.0,
                    allowStripUnknownFields: false
                )
                if !optionalNewFields.contains(item.fieldName) {
                    coreFieldsSucceeded += 1
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: error.localizedDescription)
                if optionalNewFields.contains(item.fieldName),
                   coreFieldsSucceeded > 0,
                   let unknownField,
                   unknownField.caseInsensitiveCompare(item.fieldName) == .orderedSame {
                    continue
                }
                throw error
            }
        }
    }

    /// Writes the `Remote` global permission preset via `UpdatePermissionSettings({ "preset": <int> })`.
    public func writeRemotePermissionPreset(
        _ preset: AgentPermissionPreset,
        instanceUuidOverride: String? = nil
    ) async throws {
        let resolved = preset.resolvedForRuntime(isRemote: true)
        _ = try await callUnaryJSON(
            method: "UpdatePermissionSettings",
            body: ["preset": .int(resolved.protoEnumInt)],
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: false,
            timeoutInterval: 10.0,
            allowStripUnknownFields: false
        )
    }

    /// Updates a conversation's per-conversation `annotations.permissionPreset` via `UpdateConversationAnnotations`
    /// (`cascadeIds` + `mergeAnnotations: true`), falling back to singular `cascadeId` or legacy `SetPermissionPreset`.
    public func setConversationPermissionPresetAnnotation(
        cascadeId: String,
        preset: AgentPermissionPreset?,
        instanceUuidOverride: String? = nil
    ) async throws {
        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: cascadeId) ?? instanceUuidOverride)
            : instanceUuidOverride
        let presetEnumInt: Int = {
            switch preset {
            case .none, .inheritGlobal: return 0
            case .some(let concrete): return concrete.protoEnumInt
            }
        }()
        let bodyWithCascadeIds: [String: JSONValue] = [
            "cascadeIds": .array([.string(cascadeId)]),
            "annotations": .object(["permissionPreset": .int(presetEnumInt)]),
            "mergeAnnotations": .bool(true)
        ]
        do {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: bodyWithCascadeIds,
                instanceUuidOverride: effectiveInstanceUuid,
                allowStripUnknownFields: false
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: error.localizedDescription),
               unknownField.caseInsensitiveCompare("cascadeIds") == .orderedSame {
                _ = try await callUnaryJSON(
                    method: "UpdateConversationAnnotations",
                    body: [
                        "cascadeId": .string(cascadeId),
                        "annotations": .object(["permissionPreset": .int(presetEnumInt)]),
                        "mergeAnnotations": .bool(true)
                    ],
                    instanceUuidOverride: effectiveInstanceUuid,
                    allowStripUnknownFields: false
                )
                return
            }
            if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                let fallbackPreset = preset ?? .inheritGlobal
                _ = try await callUnaryJSON(
                    method: "SetPermissionPreset",
                    body: [
                        "cascadeId": .string(cascadeId),
                        "preset": .string(fallbackPreset.wireValue),
                        "label": .string(fallbackPreset.rawValue)
                    ],
                    instanceUuidOverride: effectiveInstanceUuid
                )
                return
            }
            throw error
        }
    }

    public func setConversationPermissionPreset(
        cascadeId: String,
        preset: AgentPermissionPreset,
        instanceUuidOverride: String? = nil
    ) async throws {
        try await setConversationPermissionPresetAnnotation(
            cascadeId: cascadeId,
            preset: preset,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    public func fetchCustomizationsCatalog(
        workspaceUris: [String] = [],
        instanceUuidOverride: String? = nil
    ) async throws -> CustomizationsCatalog {
        let cleanedWorkspaceUris = Array(
            Set(
                workspaceUris
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty && !AntigravityCloudDetector.isCloudWorkspaceURI($0) }
            )
        ).sorted()

        let pluginsBody: [String: JSONValue] = cleanedWorkspaceUris.isEmpty
            ? [:]
            : ["workspaceUris": .array(cleanedWorkspaceUris.map { .string($0) })]

        var customAgents: [String] = []
        if let agentResp = try? await callUnaryJSON(
            method: "GetAllCustomAgentConfigs",
            body: [:],
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: false,
            timeoutInterval: 6.0
        ) {
            let rawAgents = agentResp["customAgentConfigs"]?.arrayValue
                ?? agentResp["agents"]?.arrayValue
                ?? agentResp["configs"]?.arrayValue
                ?? []
            for item in rawAgents {
                let candidate = Self.nonEmptyString(item.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["name"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["displayName"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["agent"]?.objectValue?["name"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["agent"]?.objectValue?["displayName"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["id"]?.stringValue)
                if let candidate,
                   candidate.caseInsensitiveCompare("Default") != .orderedSame,
                   !customAgents.contains(candidate) {
                    customAgents.append(candidate)
                }
            }
        }

        var getAllPluginsError: Error?
        do {
            let pluginsResp = try await callUnaryJSON(
                method: "GetAllPlugins",
                body: pluginsBody,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 12.0
            )
            return Self.parseGetAllPluginsResponse(pluginsResp, extraCustomAgents: customAgents)
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                throw error
            }
            getAllPluginsError = error
        }

        let legacyBody: [String: JSONValue] = cleanedWorkspaceUris.isEmpty
            ? [:]
            : [
                "workspaceUri": .string(cleanedWorkspaceUris[0]),
                "workspaceUris": .array(cleanedWorkspaceUris.map { .string($0) })
            ]
        do {
            let res = try await callUnaryJSON(
                method: "GetCustomizationsCatalog",
                body: legacyBody,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 10.0
            )
            return Self.parseCustomizationsCatalogResponse(res, extraCustomAgents: customAgents)
        } catch {
            throw getAllPluginsError ?? error
        }
    }

    public static func parseGetAllPluginsResponse(
        _ res: [String: JSONValue],
        extraCustomAgents: [String] = []
    ) -> CustomizationsCatalog {
        let rawPlugins = res["plugins"]?.arrayValue ?? []
        var plugins: [PluginCatalogItem] = []
        var skills: [SkillSummary] = []
        var rules: [RuleSummary] = []
        var mcpServers: [McpServerStatusItem] = []
        var hooks: [LifecycleHookItem] = []
        var customAgents: [String] = []
        var seenPluginIds: Set<String> = []
        var seenSkillNames: Set<String> = []
        var seenRuleNames: Set<String> = []
        var seenServerNames: Set<String> = []
        var seenAgentNames: Set<String> = []

        for val in rawPlugins {
            guard let obj = val.objectValue else { continue }
            let path = obj["path"]?.stringValue ?? ""
            let dirName = path
                .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                .split(separator: "/")
                .last
                .map(String.init)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let rawName = nonEmptyString(obj["name"]?.stringValue) ?? dirName
            let displayName = nonEmptyString(obj["displayName"]?.stringValue) ?? rawName
            let pluginId = nonEmptyString(obj["id"]?.stringValue) ?? (dirName.isEmpty ? rawName : dirName)
            guard !pluginId.isEmpty, !displayName.isEmpty, seenPluginIds.insert(pluginId).inserted else { continue }

            let disabled = obj["disabled"]?.boolValue ?? false
            let isEnabled = obj["isEnabled"]?.boolValue ?? !disabled
            let isBuiltIn = path.localizedCaseInsensitiveContains("/builtin/plugins/")
                || (obj["isBuiltIn"]?.boolValue == true)
                || (obj["isBuiltin"]?.boolValue == true)
            let isGlobal = obj["isGlobal"]?.boolValue ?? false
            let explicitScope = nonEmptyString(obj["scope"]?.stringValue)
            let scope = explicitScope ?? (isBuiltIn ? "Built-in" : (isGlobal ? "Global" : "Workspace"))

            let rawSkills = obj["skills"]?.arrayValue ?? []
            let rawRules = obj["rules"]?.arrayValue ?? []
            let rawAgents = obj["agents"]?.arrayValue ?? []
            let rawMcpServers = obj["mcpServers"]?.arrayValue ?? []
            let hasHooks = !(obj["hooksJson"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                || !(obj["hooks"]?.arrayValue?.isEmpty ?? true)

            var firstMcpError = nonEmptyString(obj["mcpStartupError"]?.stringValue)
            for srvVal in rawMcpServers {
                guard let srvObj = srvVal.objectValue,
                      let srvName = nonEmptyString(srvObj["name"]?.stringValue) else { continue }
                let srvErr = nonEmptyString(srvObj["errorMessage"]?.stringValue)
                    ?? nonEmptyString(srvObj["error"]?.stringValue)
                if firstMcpError == nil, let srvErr {
                    firstMcpError = srvErr
                }
                if isEnabled, seenServerNames.insert(srvName).inserted {
                    let stateStr = (srvObj["state"]?.stringValue ?? (srvErr != nil ? "error" : "connected")).lowercased()
                    let state = McpServerStatusItem.ConnectionState(rawValue: stateStr)
                        ?? (srvErr != nil ? .error : .connected)
                    mcpServers.append(
                        McpServerStatusItem(
                            name: srvName,
                            transport: nonEmptyString(srvObj["transport"]?.stringValue) ?? "stdio",
                            state: state,
                            toolCount: srvObj["toolCount"]?.intValue ?? 0,
                            errorMessage: srvErr,
                            missingCommandHint: nonEmptyString(srvObj["missingCommandHint"]?.stringValue),
                            oauthConnected: srvObj["oauthConnected"]?.boolValue ?? true
                        )
                    )
                }
            }

            if isEnabled {
                for skillVal in rawSkills {
                    guard let skillObj = skillVal.objectValue,
                          let skillName = nonEmptyString(skillObj["name"]?.stringValue),
                          seenSkillNames.insert(skillName).inserted else { continue }
                    let firstLineDesc = nonEmptyString(skillObj["description"]?.stringValue)?
                        .components(separatedBy: .newlines)
                        .first?
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    let desc = firstLineDesc.map { String($0.prefix(140)) } ?? "From plugin \(displayName)"
                    skills.append(
                        SkillSummary(
                            name: skillName,
                            description: desc,
                            scope: "Plugin",
                            isEnabled: true
                        )
                    )
                }

                for ruleVal in rawRules {
                    guard let ruleObj = ruleVal.objectValue else { continue }
                    let absPath = nonEmptyString(ruleObj["absolutePath"]?.stringValue)
                        ?? nonEmptyString(ruleObj["path"]?.stringValue)
                        ?? ""
                    let pathBasename = absPath
                        .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                        .split(separator: "/")
                        .last
                        .map(String.init)
                    guard let ruleName = nonEmptyString(ruleObj["name"]?.stringValue) ?? nonEmptyString(pathBasename),
                          seenRuleNames.insert(ruleName).inserted else { continue }
                    let preview = nonEmptyString(ruleObj["description"]?.stringValue)
                        ?? nonEmptyString(ruleObj["preview"]?.stringValue)
                        ?? "From plugin \(displayName)"
                    rules.append(
                        RuleSummary(
                            name: ruleName,
                            scope: (isGlobal || isBuiltIn) ? "Global" : "Workspace",
                            preview: String(preview.prefix(160)),
                            isActive: true
                        )
                    )
                }

                for agentVal in rawAgents {
                    let agentName = nonEmptyString(agentVal.stringValue)
                        ?? nonEmptyString(agentVal.objectValue?["agent"]?.objectValue?["name"]?.stringValue)
                        ?? nonEmptyString(agentVal.objectValue?["agent"]?.objectValue?["displayName"]?.stringValue)
                        ?? nonEmptyString(agentVal.objectValue?["name"]?.stringValue)
                        ?? nonEmptyString(agentVal.objectValue?["displayName"]?.stringValue)
                    if let agentName, seenAgentNames.insert(agentName).inserted {
                        customAgents.append(agentName)
                    }
                }

                if hasHooks {
                    hooks.append(
                        LifecycleHookItem(
                            id: "hook-\(pluginId)",
                            eventName: "PluginHook",
                            command: displayName
                        )
                    )
                }
            }

            var parts: [String] = []
            if !rawSkills.isEmpty { parts.append("\(rawSkills.count) \(rawSkills.count == 1 ? "skill" : "skills")") }
            if !rawMcpServers.isEmpty { parts.append("\(rawMcpServers.count) \(rawMcpServers.count == 1 ? "MCP server" : "MCP servers")") }
            if !rawRules.isEmpty { parts.append("\(rawRules.count) \(rawRules.count == 1 ? "rule" : "rules")") }
            if !rawAgents.isEmpty { parts.append("\(rawAgents.count) \(rawAgents.count == 1 ? "agent" : "agents")") }
            if hasHooks { parts.append("hooks") }
            let componentSummary = parts.joined(separator: " · ")

            let manifestDesc = nonEmptyString(obj["description"]?.stringValue)?
                .components(separatedBy: .newlines)
                .first?
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let summary = manifestDesc.map { String($0.prefix(160)) }
                ?? (componentSummary.isEmpty ? (isBuiltIn ? "Built-in plugin" : "Installed plugin") : componentSummary)

            let authorName = nonEmptyString(obj["author"]?.stringValue)
                ?? nonEmptyString(obj["author"]?.objectValue?["name"]?.stringValue)

            plugins.append(
                PluginCatalogItem(
                    id: pluginId,
                    name: displayName,
                    provider: authorName ?? nonEmptyString(obj["provider"]?.stringValue) ?? displayName,
                    description: summary,
                    scope: scope,
                    isInstalled: true,
                    isEnabled: isEnabled,
                    isFeaturedPartner: obj["isFeaturedPartner"]?.boolValue ?? false,
                    accountSignedIn: obj["accountSignedIn"]?.boolValue ?? false,
                    mcpStartupError: firstMcpError,
                    suggestedPrompts: Array((obj["suggestedPrompts"]?.arrayValue ?? []).compactMap(\.stringValue).prefix(3)),
                    directoryName: dirName,
                    isBuiltIn: isBuiltIn,
                    skillCount: rawSkills.count,
                    ruleCount: rawRules.count,
                    agentCount: rawAgents.count,
                    mcpServerCount: rawMcpServers.count,
                    hasHooks: hasHooks
                )
            )
        }

        for agent in extraCustomAgents {
            let cleaned = agent.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleaned.isEmpty,
               cleaned.caseInsensitiveCompare("Default") != .orderedSame,
               seenAgentNames.insert(cleaned).inserted {
                customAgents.append(cleaned)
            }
        }

        return CustomizationsCatalog(
            skills: skills,
            rules: rules,
            customAgents: customAgents,
            mcpServers: mcpServers,
            plugins: plugins,
            hooks: hooks,
            loadedTokensLabel: nonEmptyString(res["loadedTokensLabel"]?.stringValue) ?? "",
            supportsPluginToggle: res["supportsToggle"]?.boolValue == true
        )
    }

    public static func parseCustomizationsCatalogResponse(
        _ res: [String: JSONValue],
        extraCustomAgents: [String] = []
    ) -> CustomizationsCatalog {
        let skills: [SkillSummary] = (res["skills"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue, let name = nonEmptyString(obj["name"]?.stringValue) else { return nil }
            return SkillSummary(
                name: name,
                description: obj["description"]?.stringValue ?? "",
                scope: nonEmptyString(obj["scope"]?.stringValue) ?? "Workspace",
                isEnabled: obj["isEnabled"]?.boolValue ?? true
            )
        }
        let rules: [RuleSummary] = (res["rules"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue, let name = nonEmptyString(obj["name"]?.stringValue) else { return nil }
            return RuleSummary(
                name: name,
                scope: nonEmptyString(obj["scope"]?.stringValue) ?? "Workspace",
                preview: obj["preview"]?.stringValue ?? "",
                isActive: obj["isActive"]?.boolValue ?? true
            )
        }
        var agents: [String] = []
        var seenAgents: Set<String> = []
        for candidate in (res["customAgents"]?.arrayValue ?? []).compactMap(\.stringValue) + extraCustomAgents {
            let cleaned = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleaned.isEmpty,
               cleaned.caseInsensitiveCompare("Default") != .orderedSame,
               seenAgents.insert(cleaned).inserted {
                agents.append(cleaned)
            }
        }
        let servers: [McpServerStatusItem] = (res["mcpServers"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue, let name = nonEmptyString(obj["name"]?.stringValue) else { return nil }
            let state = McpServerStatusItem.ConnectionState(rawValue: (obj["state"]?.stringValue ?? "connected").lowercased()) ?? .connected
            return McpServerStatusItem(
                name: name,
                transport: nonEmptyString(obj["transport"]?.stringValue) ?? "stdio",
                state: state,
                toolCount: obj["toolCount"]?.intValue ?? 0,
                errorMessage: nonEmptyString(obj["errorMessage"]?.stringValue),
                missingCommandHint: nonEmptyString(obj["missingCommandHint"]?.stringValue),
                oauthConnected: obj["oauthConnected"]?.boolValue ?? true
            )
        }
        let plugins: [PluginCatalogItem] = (res["plugins"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue,
                  let id = nonEmptyString(obj["id"]?.stringValue),
                  let name = nonEmptyString(obj["name"]?.stringValue) else { return nil }
            let isBuiltIn = (obj["isBuiltIn"]?.boolValue == true) || (obj["isBuiltin"]?.boolValue == true)
            return PluginCatalogItem(
                id: id,
                name: name,
                provider: nonEmptyString(obj["provider"]?.stringValue) ?? name,
                description: obj["summary"]?.stringValue ?? obj["description"]?.stringValue ?? "",
                scope: nonEmptyString(obj["scope"]?.stringValue) ?? (isBuiltIn ? "Built-in" : "Global"),
                isInstalled: obj["isInstalled"]?.boolValue ?? true,
                isEnabled: obj["isEnabled"]?.boolValue ?? true,
                isFeaturedPartner: obj["isFeaturedPartner"]?.boolValue ?? false,
                accountSignedIn: obj["accountSignedIn"]?.boolValue ?? false,
                mcpStartupError: nonEmptyString(obj["mcpStartupError"]?.stringValue),
                suggestedPrompts: (obj["suggestedPrompts"]?.arrayValue ?? []).compactMap(\.stringValue),
                directoryName: nonEmptyString(obj["directoryName"]?.stringValue) ?? "",
                isBuiltIn: isBuiltIn
            )
        }
        let hooks: [LifecycleHookItem] = (res["hooks"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue,
                  let eventName = nonEmptyString(obj["eventName"]?.stringValue) ?? nonEmptyString(obj["event"]?.stringValue),
                  let cmd = nonEmptyString(obj["command"]?.stringValue) else { return nil }
            return LifecycleHookItem(
                id: nonEmptyString(obj["id"]?.stringValue) ?? UUID().uuidString,
                eventName: eventName,
                matcher: nonEmptyString(obj["matcher"]?.stringValue) ?? "*",
                command: cmd,
                timeoutSeconds: obj["timeoutSeconds"]?.intValue ?? 60,
                isValid: obj["isValid"]?.boolValue ?? true
            )
        }
        return CustomizationsCatalog(
            skills: skills,
            rules: rules,
            customAgents: agents,
            mcpServers: servers,
            plugins: plugins,
            hooks: hooks,
            loadedTokensLabel: nonEmptyString(res["loadedTokensLabel"]?.stringValue) ?? "",
            supportsPluginToggle: res["supportsToggle"]?.boolValue ?? true
        )
    }

    public func restartMcpServer(serverName: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "RefreshMcpServers",
                body: ["serverName": .string(serverName), "shallow": .bool(false)]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "RestartMcpServer",
            body: ["serverName": .string(serverName)]
        )
    }

    public func togglePlugin(
        pluginId: String,
        isEnabled: Bool,
        instanceUuidOverride: String? = nil
    ) async throws {
        _ = try await callUnaryJSON(
            method: "TogglePlugin",
            body: ["pluginId": .string(pluginId), "isEnabled": .bool(isEnabled)],
            instanceUuidOverride: instanceUuidOverride
        )
    }

    public func installMarketplacePlugin(pluginId: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "InstallCascadePlugin",
                body: [
                    "metadata": .object(["ideName": .string("antigravity")]),
                    "pluginId": .string(pluginId)
                ]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "InstallPlugin",
            body: ["pluginId": .string(pluginId)]
        )
    }

    public func searchAllConversations(query: String) async throws -> [CascadeSummary] {
        let res: [String: JSONValue]
        do {
            res = try await callUnaryJSON(
                method: "SearchConversations",
                body: ["query": .string(query), "limit": .int(20)]
            )
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
            res = try await callUnaryJSON(
                method: "SearchAllConversations",
                body: ["query": .string(query)]
            )
        }
        guard let list = res["results"]?.arrayValue ?? res["trajectories"]?.arrayValue else {
            return []
        }
        let now = Date()
        return list.compactMap { item -> CascadeSummary? in
            guard let obj = item.objectValue,
                  let id = Self.nonEmptyString(obj["cascadeId"]?.stringValue) ?? Self.nonEmptyString(obj["cascade_id"]?.stringValue),
                  let title = Self.nonEmptyString(obj["title"]?.stringValue) else { return nil }
            return CascadeSummary(
                cascadeId: id,
                title: title,
                projectSlug: Self.nonEmptyString(obj["projectSlug"]?.stringValue)
                    ?? Self.nonEmptyString(obj["workspaceName"]?.stringValue)
                    ?? Self.nonEmptyString(obj["workspace_name"]?.stringValue)
                    ?? "workspace",
                workspaceUri: obj["workspaceUri"]?.stringValue ?? obj["workspace_uri"]?.stringValue ?? "",
                branchName: obj["branchName"]?.stringValue ?? "main",
                status: CortexStepStatus.from(jsonName: obj["status"]?.stringValue ?? "DONE"),
                stepCount: obj["stepCount"]?.intValue ?? 0,
                updatedAt: now,
                relativeTimeLabel: obj["relativeTimeLabel"]?.stringValue ?? "now",
                statusSubtitle: obj["snippet"]?.stringValue ?? obj["statusSubtitle"]?.stringValue ?? "",
                isArchived: obj["archived"]?.boolValue ?? false
            )
        }
    }

    private static let readDirIgnoredDirs: Set<String> = [
        ".git", "node_modules", ".build", ".gradle", "build", "deriveddata",
        ".venv", "__pycache__", "pods", "dist", "target", ".idea",
        ".swiftpm", ".next", ".nuxt", "out", "vendor", ".cache"
    ]

    /// Searches files in the active Desktop workspace via upstream `SearchFiles`, falling back to
    /// Companion Bridge `SearchWorkspaceFiles` and then upstream `LanguageServerService/ReadDir`
    /// (bounded 2-level BFS + 60s cache) when unavailable (including Google Cloud Relay's Boq HTTP
    /// 500 `[2,"Unknown Error."]` wrapper).
    public func searchWorkspaceFiles(
        query: String,
        workspaceUri: String? = nil,
        limit: Int = 20,
        instanceUuidOverride: String? = nil
    ) async -> WorkspaceFileSearchResult {
        let cleanedWorkspace = workspaceUri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if cleanedWorkspace.hasPrefix("cloud://") {
            return .empty
        }
        let clampedLimit = max(1, min(limit, 50))
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        let currentProfile = capabilityProfile(forHostKey: hostKey)
        if currentProfile.isMethodKnownUnsupported("SearchFiles")
            && currentProfile.isMethodKnownUnsupported("SearchWorkspaceFiles") {
            if let fallbackItems = await searchWorkspaceFilesViaReadDir(
                query: query,
                workspaceUri: cleanedWorkspace,
                limit: clampedLimit,
                hostKey: hostKey,
                instanceUuidOverride: instanceUuidOverride
            ) {
                return WorkspaceFileSearchResult(files: fallbackItems)
            }
            return WorkspaceFileSearchResult(
                files: [],
                isHostUnsupported: true,
                unsupportedMessage: currentProfile.userFacingUnsupportedMessage(for: .workspaceFileSearch)
            )
        }
        var searchFilesBody: [String: JSONValue] = [
            "query": .string(query.trimmingCharacters(in: .whitespacesAndNewlines)),
            "maxResults": .int(clampedLimit),
            "includeDirectories": .bool(true)
        ]
        var legacyBody: [String: JSONValue] = [
            "query": .string(query.trimmingCharacters(in: .whitespacesAndNewlines)),
            "limit": .int(clampedLimit)
        ]
        if !cleanedWorkspace.isEmpty {
            searchFilesBody["workspaceUri"] = .string(cleanedWorkspace)
            legacyBody["workspaceUri"] = .string(cleanedWorkspace)
        }
        do {
            let res: [String: JSONValue]
            if currentProfile.isMethodKnownUnsupported("SearchFiles") {
                res = try await callUnaryJSON(
                    method: "SearchWorkspaceFiles",
                    body: legacyBody,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 4.0
                )
            } else {
                do {
                    res = try await callUnaryJSON(
                        method: "SearchFiles",
                        body: searchFilesBody,
                        instanceUuidOverride: instanceUuidOverride,
                        allowCrossHostFailover: false,
                        timeoutInterval: 4.0
                    )
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    let searchFilesUnsupported = ProtocolCompatibilityEngine.isMethodUnimplementedError(error)
                        || (channel == .cloudRelay
                            && ProtocolCompatibilityEngine.isRelayUnknownMethodFallbackError(error))
                    if !searchFilesUnsupported { throw error }
                    mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                        profile.recordMethodUnsupported("SearchFiles")
                    }
                    res = try await callUnaryJSON(
                        method: "SearchWorkspaceFiles",
                        body: legacyBody,
                        instanceUuidOverride: instanceUuidOverride,
                        allowCrossHostFailover: false,
                        timeoutInterval: 4.0
                    )
                }
            }
            let items = Self.parseSearchWorkspaceFilesResponse(res, workspaceUri: cleanedWorkspace)
            return WorkspaceFileSearchResult(files: items)
        } catch {
            let isUnsupported = ProtocolCompatibilityEngine.isMethodUnimplementedError(error)
                || (channel == .cloudRelay
                    && ProtocolCompatibilityEngine.isRelayUnknownMethodFallbackError(error))
            if isUnsupported {
                mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                    profile.recordMethodUnsupported("SearchFiles")
                    profile.recordMethodUnsupported("SearchWorkspaceFiles")
                }
                if let fallbackItems = await searchWorkspaceFilesViaReadDir(
                    query: query,
                    workspaceUri: cleanedWorkspace,
                    limit: clampedLimit,
                    hostKey: hostKey,
                    instanceUuidOverride: instanceUuidOverride
                ) {
                    return WorkspaceFileSearchResult(files: fallbackItems)
                }
                let updatedProfile = capabilityProfile(forHostKey: hostKey)
                return WorkspaceFileSearchResult(
                    files: [],
                    isHostUnsupported: true,
                    unsupportedMessage: updatedProfile.userFacingUnsupportedMessage(for: .workspaceFileSearch)
                )
            }
            return WorkspaceFileSearchResult(
                files: [],
                isHostUnsupported: false,
                unsupportedMessage: nil,
                errorMessage: ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            )
        }
    }

    private func searchWorkspaceFilesViaReadDir(
        query: String,
        workspaceUri: String,
        limit: Int,
        hostKey: String,
        instanceUuidOverride: String?
    ) async -> [WorkspaceFileSearchItem]? {
        let cleanedWs = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanedWs.isEmpty, !cleanedWs.hasPrefix("cloud://") else { return nil }
        let profile = capabilityProfile(forHostKey: hostKey)
        if profile.isMethodKnownUnsupported("ReadDir") {
            return nil
        }

        let workspacePath = RemoteFolderPathUtils.fileUriToPath(cleanedWs)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/").inverted.union(.init(charactersIn: "")))
            .isEmpty ? "" : {
                var p = RemoteFolderPathUtils.fileUriToPath(cleanedWs)
                while p.count > 1 && p.hasSuffix("/") { p.removeLast() }
                return p
            }()
        guard !workspacePath.isEmpty else { return nil }

        let cacheKey = "\(hostKey)|\(workspacePath.lowercased())"
        let now = Date()
        let allItems: [WorkspaceFileSearchItem]
        if let cached = readDirWorkspaceFileCache[cacheKey], now.timeIntervalSince(cached.fetchedAt) < 60.0 {
            allItems = cached.items
        } else {
            guard let rootEntries = await fetchReadDirMentionEntries(
                dirPath: workspacePath,
                workspaceRootPath: workspacePath,
                instanceUuidOverride: instanceUuidOverride
            ) else {
                return nil
            }
            var seen = Set<String>()
            var collected: [WorkspaceFileSearchItem] = []
            for item in rootEntries {
                if seen.insert(item.path.lowercased()).inserted {
                    collected.append(item)
                }
            }
            let subdirs = rootEntries.filter { item in
                let trimmedName = item.displayName.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased()
                return item.isDirectory
                    && !item.displayName.hasPrefix(".")
                    && !Self.readDirIgnoredDirs.contains(trimmedName)
            }.prefix(6)
            if !subdirs.isEmpty && collected.count < 250 {
                let childBatches = await withTaskGroup(of: [WorkspaceFileSearchItem].self) { group in
                    for dir in subdirs {
                        var dirPath = RemoteFolderPathUtils.fileUriToPath(dir.uri)
                        while dirPath.count > 1 && dirPath.hasSuffix("/") { dirPath.removeLast() }
                        group.addTask { [dirPath] in
                            await self.fetchReadDirMentionEntries(
                                dirPath: dirPath,
                                workspaceRootPath: workspacePath,
                                instanceUuidOverride: instanceUuidOverride
                            ) ?? []
                        }
                    }
                    var batches: [[WorkspaceFileSearchItem]] = []
                    for await batch in group {
                        batches.append(batch)
                    }
                    return batches
                }
                for batch in childBatches {
                    for item in batch {
                        if collected.count >= 250 { break }
                        if seen.insert(item.path.lowercased()).inserted {
                            collected.append(item)
                        }
                    }
                }
            }
            if readDirWorkspaceFileCache.count >= 24, let firstKey = readDirWorkspaceFileCache.keys.first {
                readDirWorkspaceFileCache.removeValue(forKey: firstKey)
            }
            readDirWorkspaceFileCache[cacheKey] = ReadDirWorkspaceFileCacheEntry(items: collected, fetchedAt: Date())
            allItems = collected
        }

        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if q.isEmpty {
            return Array(allItems.prefix(limit))
        }
        let ranked: [(Int, WorkspaceFileSearchItem)] = allItems.compactMap { item in
            guard let rank = MentionAutocompleteEngine.matchRank(
                queryLower: q,
                title: item.displayName,
                subtitle: item.path
            ) else {
                return nil
            }
            return (rank, item)
        }.sorted { lhs, rhs in
            if lhs.0 != rhs.0 { return lhs.0 < rhs.0 }
            if lhs.1.path.count != rhs.1.path.count { return lhs.1.path.count < rhs.1.path.count }
            return lhs.1.path.localizedCaseInsensitiveCompare(rhs.1.path) == .orderedAscending
        }
        return Array(ranked.prefix(limit).map(\.1))
    }

    private func fetchReadDirMentionEntries(
        dirPath: String,
        workspaceRootPath: String,
        instanceUuidOverride: String?
    ) async -> [WorkspaceFileSearchItem]? {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(dirPath)
        guard let res = try? await callUnaryJSON(
            method: "ReadDir",
            body: [
                "uri": .string(requestUri),
                "userInitiated": .bool(true)
            ],
            instanceUuidOverride: targetUuid,
            allowCrossHostFailover: false,
            timeoutInterval: 4.0
        ) else {
            return nil
        }
        guard let entries = res["entries"]?.arrayValue else {
            return nil
        }
        let rootPrefix = "\(workspaceRootPath)/"
        let mapped: [WorkspaceFileSearchItem] = entries.compactMap { elem in
            guard let obj = elem.objectValue,
                  let entryUri = Self.nonEmptyString(obj["uri"]?.stringValue) else {
                return nil
            }
            var entryPath = RemoteFolderPathUtils.fileUriToPath(entryUri)
            while entryPath.count > 1 && entryPath.hasSuffix("/") { entryPath.removeLast() }
            let entryName = RemoteFolderPathUtils.basename(of: entryUri)
            guard !entryName.isEmpty, entryName != ".", entryName != "..", entryPath != dirPath else {
                return nil
            }
            let isDir = Self.isDirectoryFileType(obj["fileType"] ?? obj["file_type"])
            if isDir && Self.readDirIgnoredDirs.contains(entryName.lowercased()) {
                return nil
            }
            let relBase = entryPath.hasPrefix(rootPrefix)
                ? String(entryPath.dropFirst(rootPrefix.count))
                : entryName
            let relPath = isDir ? "\(relBase)/" : relBase
            let displayName = isDir ? "\(entryName)/" : entryName
            return WorkspaceFileSearchItem(
                path: relPath,
                displayName: displayName,
                uri: entryUri,
                isDirectory: isDir,
                isRecent: false
            )
        }
        return mapped.sorted { lhs, rhs in
            let lHidden = lhs.displayName.hasPrefix(".")
            let rHidden = rhs.displayName.hasPrefix(".")
            if lHidden != rHidden { return !lHidden }
            if lhs.isDirectory != rhs.isDirectory { return lhs.isDirectory }
            return lhs.displayName.localizedCaseInsensitiveCompare(rhs.displayName) == .orderedAscending
        }
    }

    public static func parseSearchWorkspaceFilesResponse(
        _ resp: [String: JSONValue],
        workspaceUri: String = ""
    ) -> [WorkspaceFileSearchItem] {
        var out: [WorkspaceFileSearchItem] = []
        var seen = Set<String>()

        func resolveUri(for rawPath: String) -> String {
            if rawPath.hasPrefix("file://") || rawPath.hasPrefix("cloud://") || rawPath.hasPrefix("antigravity://") {
                return rawPath
            }
            if rawPath.hasPrefix("/") {
                return "file://\(rawPath)"
            }
            if !workspaceUri.isEmpty && !workspaceUri.hasPrefix("cloud://") {
                let base = workspaceUri
                    .replacingOccurrences(of: "file://", with: "")
                    .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                return "file:///\(base)/\(rawPath)"
            }
            return "antigravity://file/\(rawPath)"
        }

        func appendEntry(_ el: JSONValue, forceRecent: Bool) {
            if let rawStr = el.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !rawStr.isEmpty {
                guard seen.insert(rawStr.lowercased()).inserted else { return }
                let isDir = rawStr.hasSuffix("/")
                let trimmed = rawStr.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                let base = trimmed.split(separator: "/").last.map(String.init) ?? trimmed
                let displayName = isDir ? "\(base)/" : base
                out.append(
                    WorkspaceFileSearchItem(
                        path: rawStr,
                        displayName: displayName.isEmpty ? rawStr : displayName,
                        uri: resolveUri(for: rawStr),
                        isDirectory: isDir,
                        isRecent: forceRecent
                    )
                )
                return
            }
            guard let obj = el.objectValue else { return }
            let relMap = obj["workspaceUrisToRelativePaths"]?.objectValue ?? obj["workspace_uris_to_relative_paths"]?.objectValue
            let mappedRelPath: String? = {
                guard let relMap else { return nil }
                if !workspaceUri.isEmpty, let matched = nonEmptyString(relMap[workspaceUri]?.stringValue) {
                    return matched
                }
                return relMap.values.compactMap { nonEmptyString($0.stringValue) }.first
            }()
            let absUri = nonEmptyString(obj["absoluteUri"]?.stringValue) ?? nonEmptyString(obj["absolute_uri"]?.stringValue)
            let absPath = nonEmptyString(obj["absolutePathMigrateMeToUri"]?.stringValue) ?? nonEmptyString(obj["absolute_path_migrate_me_to_uri"]?.stringValue)
            guard let rawPath = mappedRelPath
                ?? nonEmptyString(obj["path"]?.stringValue)
                ?? nonEmptyString(obj["relativePath"]?.stringValue)
                ?? nonEmptyString(obj["filePath"]?.stringValue)
                ?? nonEmptyString(obj["uri"]?.stringValue)
                ?? absPath
                ?? absUri.map({ $0.hasPrefix("file://") ? String($0.dropFirst(7)) : $0 }) else { return }
            guard seen.insert(rawPath.lowercased()).inserted else { return }
            let numFiles = obj["numFiles"]?.intValue ?? obj["num_files"]?.intValue ?? 0
            let isDir = obj["isDirectory"]?.boolValue ?? obj["isDir"]?.boolValue ?? (numFiles > 0 || rawPath.hasSuffix("/"))
            let isRecent = forceRecent || (obj["isRecent"]?.boolValue == true) || (obj["recentlyOpened"]?.boolValue == true)
            let trimmed = rawPath.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let fallbackBase = trimmed.split(separator: "/").last.map(String.init) ?? trimmed
            let fallbackName = isDir ? "\(fallbackBase)/" : fallbackBase
            let displayName = nonEmptyString(obj["displayName"]?.stringValue)
                ?? nonEmptyString(obj["name"]?.stringValue)
                ?? (fallbackName.isEmpty ? rawPath : fallbackName)
            let uri = absUri
                ?? nonEmptyString(obj["uri"]?.stringValue)
                ?? resolveUri(for: rawPath)
            out.append(
                WorkspaceFileSearchItem(
                    path: rawPath,
                    displayName: displayName,
                    uri: uri,
                    isDirectory: isDir,
                    isRecent: isRecent
                )
            )
        }

        if let recentArr = resp["recentFiles"]?.arrayValue
            ?? resp["recentlyOpened"]?.arrayValue
            ?? resp["recent"]?.arrayValue {
            for el in recentArr {
                appendEntry(el, forceRecent: true)
            }
        }
        if let filesArr = resp["results"]?.arrayValue
            ?? resp["files"]?.arrayValue
            ?? resp["items"]?.arrayValue
            ?? resp["matches"]?.arrayValue {
            for el in filesArr {
                appendEntry(el, forceRecent: false)
            }
        }
        return out
    }

    // MARK: - Live Slash Commands (`GetSlashCommands`, `GetAllWorkflows`, `ListMcpPrompts`)

    private static let knownSlashCommandsByLowercase: [String: SlashCommandItem] = {
        Dictionary(uniqueKeysWithValues: SlashCommandItem.allCommands.map { ($0.command.lowercased(), $0) })
    }()

    /// Fetches live Desktop slash commands by merging upstream `GetSlashCommands`,
    /// `GetAllWorkflows`, and `ListMcpPrompts` (matching Antigravity Browser 2.38.0).
    /// Returns `nil` when all three RPCs fail or are unsupported on an older host.
    public func fetchSlashCommands(
        workspaceUris: [String] = [],
        cascadeId: String? = nil,
        instanceUuidOverride: String? = nil
    ) async throws -> [SlashCommandItem]? {
        let cleanedWorkspaceUris = Array(
            Set(
                workspaceUris
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty && !AntigravityCloudDetector.isCloudWorkspaceURI($0) }
            )
        ).sorted()
        let cleanCascadeId = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines)

        var slashReqBody: [String: JSONValue] = [:]
        if let cleanCascadeId, !cleanCascadeId.isEmpty {
            slashReqBody["cascadeId"] = .string(cleanCascadeId)
        }
        if !cleanedWorkspaceUris.isEmpty {
            slashReqBody["workspaceUris"] = .array(cleanedWorkspaceUris.map { .string($0) })
        }
        let workflowsReqBody: [String: JSONValue] = cleanedWorkspaceUris.isEmpty
            ? [:]
            : ["workspaceUris": .array(cleanedWorkspaceUris.map { .string($0) })]

        async let slashResult: [SlashCommandItem]? = {
            do {
                let resp = try await callUnaryJSON(
                    method: "GetSlashCommands",
                    body: slashReqBody,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 6.0
                )
                return Self.parseGetSlashCommandsResponse(resp)
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
                return nil
            } catch {
                return nil
            }
        }()

        async let workflowsResult: [SlashCommandItem]? = {
            do {
                let resp = try await callUnaryJSON(
                    method: "GetAllWorkflows",
                    body: workflowsReqBody,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 6.0
                )
                return Self.parseGetAllWorkflowsResponse(resp)
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
                return nil
            } catch {
                return nil
            }
        }()

        async let mcpResult: [SlashCommandItem]? = {
            do {
                let resp = try await callUnaryJSON(
                    method: "ListMcpPrompts",
                    body: [:],
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 6.0
                )
                return Self.parseListMcpPromptsResponse(resp)
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
                return nil
            } catch {
                return nil
            }
        }()

        let (slash, workflows, mcp) = try await (slashResult, workflowsResult, mcpResult)
        if slash == nil && workflows == nil && mcp == nil {
            return nil
        }
        return Self.mergeLiveSlashCommands(
            slashCommands: slash ?? [],
            workflows: workflows ?? [],
            mcpPrompts: mcp ?? []
        )
    }

    public static func parseGetSlashCommandsResponse(_ res: [String: JSONValue]) -> [SlashCommandItem] {
        guard let rawCommands = res["commands"]?.arrayValue else { return [] }
        var out: [SlashCommandItem] = []
        var seen = Set<String>()
        for entry in rawCommands {
            guard let obj = entry.objectValue else { continue }
            let info = obj["info"]?.objectValue ?? obj
            guard let rawName = nonEmptyString(info["name"]?.stringValue) ?? nonEmptyString(obj["name"]?.stringValue) else {
                continue
            }
            let cleanName = rawName.hasPrefix("/") ? String(rawName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines) : rawName
            guard !cleanName.isEmpty else { continue }
            let cmd = "/\(cleanName)"
            guard seen.insert(cmd.lowercased()).inserted else { continue }

            let known = knownSlashCommandsByLowercase[cmd.lowercased()]
            let typeStr = (info["type"]?.stringValue ?? "").uppercased()
            let typeInt = info["type"]?.intValue
            let isSkill = typeStr.contains("SKILL") || typeInt == 2
            let defPath = nonEmptyString(info["definitionPath"]?.stringValue)
                ?? nonEmptyString(info["definition_path"]?.stringValue)
                ?? ""
            let isBuiltInPath = defPath.localizedCaseInsensitiveContains("/builtin/")
            let pluginObj = info["plugin"]?.objectValue
            let pluginName = nonEmptyString(pluginObj?["name"]?.stringValue)
                ?? nonEmptyString(pluginObj?["displayName"]?.stringValue)
                ?? nonEmptyString(pluginObj?["display_name"]?.stringValue)
            let displayTitle = nonEmptyString(info["displayName"]?.stringValue)
                ?? nonEmptyString(info["display_name"]?.stringValue)
                ?? nonEmptyString(obj["title"]?.stringValue)
                ?? known?.title
                ?? cleanName
            let summary = nonEmptyString(obj["description"]?.stringValue)
                ?? known?.summary
                ?? (isSkill ? "Skill" : "Slash command")
            let scopeLabel: String? = {
                if let pluginName { return pluginName }
                if isBuiltInPath { return "Built-in" }
                if isSkill { return known?.scopeLabel ?? "Skill" }
                return known?.scopeLabel
            }()
            let icon: SemanticIcon = known?.icon ?? (isSkill ? .commandCustomSkill : .commandWorkflow)
            let category: SlashCommandCategory = {
                if isSkill { return .customSkill }
                if let known { return known.category }
                return .appAndCLI
            }()
            out.append(
                SlashCommandItem(
                    command: cmd,
                    title: displayTitle,
                    summary: summary,
                    icon: icon,
                    category: category,
                    availableInRemoteAgent: known?.availableInRemoteAgent ?? true,
                    requiresPaidPlan: known?.requiresPaidPlan ?? false,
                    aliases: known?.aliases ?? [],
                    executionKind: known?.executionKind ?? .promptPrefix,
                    availableInNewConversation: known?.availableInNewConversation ?? true,
                    scopeLabel: scopeLabel,
                    isBuiltInSkill: isSkill && (isBuiltInPath || known?.isBuiltInSkill == true)
                )
            )
        }
        return out
    }

    public static func parseGetAllWorkflowsResponse(_ res: [String: JSONValue]) -> [SlashCommandItem] {
        guard let rawWorkflows = res["workflows"]?.arrayValue else { return [] }
        var out: [SlashCommandItem] = []
        var seen = Set<String>()
        for entry in rawWorkflows {
            guard let obj = entry.objectValue else { continue }
            let disabled = obj["disableSlashCommand"]?.boolValue ?? obj["disable_slash_command"]?.boolValue ?? false
            if disabled { continue }
            guard let rawName = nonEmptyString(obj["name"]?.stringValue) else { continue }
            let cleanName = rawName.hasPrefix("/") ? String(rawName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines) : rawName
            guard !cleanName.isEmpty else { continue }
            let cmd = "/\(cleanName)"
            guard seen.insert(cmd.lowercased()).inserted else { continue }

            let known = knownSlashCommandsByLowercase[cmd.lowercased()]
            let isBuiltin = obj["isBuiltin"]?.boolValue ?? obj["is_builtin"]?.boolValue ?? false
            let pluginName = nonEmptyString(obj["pluginName"]?.stringValue) ?? nonEmptyString(obj["plugin_name"]?.stringValue)
            let displayTitle = nonEmptyString(obj["displayName"]?.stringValue)
                ?? nonEmptyString(obj["display_name"]?.stringValue)
                ?? known?.title
                ?? cleanName
            let summary = nonEmptyString(obj["description"]?.stringValue)
                ?? known?.summary
                ?? "Workflow"
            let scopeLabel = pluginName ?? (isBuiltin ? "Built-in" : "Workflow")
            out.append(
                SlashCommandItem(
                    command: cmd,
                    title: displayTitle,
                    summary: summary,
                    icon: known?.icon ?? .commandWorkflow,
                    category: known?.category ?? .appAndCLI,
                    availableInRemoteAgent: known?.availableInRemoteAgent ?? true,
                    requiresPaidPlan: known?.requiresPaidPlan ?? false,
                    aliases: known?.aliases ?? [],
                    executionKind: .promptPrefix,
                    availableInNewConversation: known?.availableInNewConversation ?? true,
                    scopeLabel: scopeLabel,
                    isBuiltInSkill: false
                )
            )
        }
        return out
    }

    public static func parseListMcpPromptsResponse(_ res: [String: JSONValue]) -> [SlashCommandItem] {
        guard let rawPrompts = res["prompts"]?.arrayValue else { return [] }
        var out: [SlashCommandItem] = []
        var seen = Set<String>()
        for entry in rawPrompts {
            guard let obj = entry.objectValue,
                  let rawName = nonEmptyString(obj["name"]?.stringValue) else { continue }
            let cleanName = rawName.hasPrefix("/") ? String(rawName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines) : rawName
            guard !cleanName.isEmpty else { continue }
            let serverName = nonEmptyString(obj["serverName"]?.stringValue)
                ?? nonEmptyString(obj["server_name"]?.stringValue)
                ?? ""
            let primaryCmd = "/\(cleanName)"
            let cmd: String
            if seen.insert(primaryCmd.lowercased()).inserted {
                cmd = primaryCmd
            } else if !serverName.isEmpty && seen.insert("/\(serverName):\(cleanName)".lowercased()).inserted {
                cmd = "/\(serverName):\(cleanName)"
            } else {
                continue
            }
            let displayTitle = nonEmptyString(obj["title"]?.stringValue) ?? cleanName
            let summary = nonEmptyString(obj["description"]?.stringValue)
                ?? (serverName.isEmpty ? "MCP prompt" : "MCP prompt from \(serverName)")
            out.append(
                SlashCommandItem(
                    command: cmd,
                    title: displayTitle,
                    summary: summary,
                    icon: .commandPlugin,
                    category: .appAndCLI,
                    availableInRemoteAgent: true,
                    executionKind: .promptPrefix,
                    availableInNewConversation: true,
                    scopeLabel: serverName.isEmpty ? "MCP" : serverName,
                    isBuiltInSkill: false
                )
            )
        }
        return out
    }

    public static func mergeLiveSlashCommands(
        slashCommands: [SlashCommandItem],
        workflows: [SlashCommandItem],
        mcpPrompts: [SlashCommandItem]
    ) -> [SlashCommandItem] {
        var merged: [SlashCommandItem] = []
        var seen = Set<String>()
        for item in slashCommands + workflows + mcpPrompts {
            if seen.insert(item.command.lowercased()).inserted {
                merged.append(item)
            }
        }
        return merged
    }

}
