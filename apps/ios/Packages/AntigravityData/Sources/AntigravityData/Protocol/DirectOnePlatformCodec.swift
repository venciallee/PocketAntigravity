import Foundation

/// Binary Protobuf encoder/decoder & streaming frame parser for direct 1-hop Google OnePlatform
/// `https://aicode.clients6.google.com/$rpc/google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/*`
/// RPCs, matching Chrome Remote Control's `RemoteAgents` (`Mc2QKe`) wire format.
///
/// Covers:
/// - Cloud conversations & projects: `ListConversations`, `ListProjects`, `CreateProject`,
///   `ListAvailableResources`, `UpsertConversationConfig`, `DeleteConversation`
/// - Cloud automations (Remote Triggers): `ListTriggers`, `CreateTrigger`, `UpdateTrigger`,
///   `RunTrigger`, `DeleteTrigger`
/// - Cloud messaging, interactions & streaming: `EnsureEnvironment`, `StartCascade`,
///   `SendUserCascadeMessage`, `HandleCascadeUserInteraction`, `CancelCascade`,
///   `StreamAgentStateUpdates` + incremental `PbStreamFrameParser`
public enum DirectOnePlatformCodec: Sendable {
    public static let cloudTriggerIdPrefix = "cloud:"
    public static let cloudTriggerOriginUuid = "cloud:aicode"
    public static let standaloneProjectId = "outside-of-project"

    public static func isCloudTriggerAutomationId(
        _ automationId: String,
        originInstanceUuid: String? = nil
    ) -> Bool {
        originInstanceUuid == cloudTriggerOriginUuid || automationId.hasPrefix(cloudTriggerIdPrefix)
    }

    public static func stripCloudTriggerPrefix(_ automationId: String) -> String {
        if automationId.hasPrefix(cloudTriggerIdPrefix) {
            return String(automationId.dropFirst(cloudTriggerIdPrefix.count))
        }
        return automationId
    }

    // MARK: - Protobuf Wire Primitives

    internal struct ProtoWriter {
        var data = Data()

        mutating func writeTag(fieldNumber: Int, wireType: Int) {
            let raw = (UInt64(fieldNumber) << 3) | (UInt64(wireType) & 0x07)
            data.append(contentsOf: ProtobufStepCodec.encodeVarint(raw))
        }

        mutating func writeVarintField(_ fieldNumber: Int, _ value: UInt64, writeIfZero: Bool = false) {
            if value == 0 && !writeIfZero { return }
            writeTag(fieldNumber: fieldNumber, wireType: 0)
            data.append(contentsOf: ProtobufStepCodec.encodeVarint(value))
        }

        mutating func writeInt32Field(_ fieldNumber: Int, _ value: Int, writeIfZero: Bool = false) {
            if value == 0 && !writeIfZero { return }
            writeTag(fieldNumber: fieldNumber, wireType: 0)
            data.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(bitPattern: Int64(value))))
        }

        mutating func writeInt64Field(_ fieldNumber: Int, _ value: Int64, writeIfZero: Bool = false) {
            if value == 0 && !writeIfZero { return }
            writeTag(fieldNumber: fieldNumber, wireType: 0)
            data.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(bitPattern: value)))
        }

        mutating func writeBoolField(_ fieldNumber: Int, _ value: Bool, writeIfFalse: Bool = false) {
            if !value && !writeIfFalse { return }
            writeTag(fieldNumber: fieldNumber, wireType: 0)
            data.append(value ? 1 : 0)
        }

        mutating func writeStringField(_ fieldNumber: Int, _ value: String?, writeIfEmpty: Bool = false) {
            guard let s = value else { return }
            if s.isEmpty && !writeIfEmpty { return }
            let bytes = Data(s.utf8)
            writeTag(fieldNumber: fieldNumber, wireType: 2)
            data.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(bytes.count)))
            data.append(bytes)
        }

        mutating func writeBytesField(_ fieldNumber: Int, _ value: Data?, writeIfEmpty: Bool = false) {
            guard let bytes = value else { return }
            if bytes.isEmpty && !writeIfEmpty { return }
            writeTag(fieldNumber: fieldNumber, wireType: 2)
            data.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(bytes.count)))
            data.append(bytes)
        }

        mutating func writeMessageField(_ fieldNumber: Int, _ payload: Data, writeIfEmpty: Bool = false) {
            if payload.isEmpty && !writeIfEmpty { return }
            writeTag(fieldNumber: fieldNumber, wireType: 2)
            data.append(contentsOf: ProtobufStepCodec.encodeVarint(UInt64(payload.count)))
            data.append(payload)
        }

        mutating func writeTimestampField(_ fieldNumber: Int, date: Date) {
            let epoch = date.timeIntervalSince1970
            guard epoch > 0 else { return }
            let secs = Int64(epoch)
            let nanos = Int((epoch - Double(secs)) * 1_000_000_000.0)
            var sub = ProtoWriter()
            sub.writeInt64Field(1, secs)
            sub.writeInt32Field(2, max(0, nanos))
            writeMessageField(fieldNumber, sub.data)
        }
    }

    private struct Reader {
        let data: Data
        var offset: Int = 0

        var hasRemaining: Bool { offset < data.count }

        mutating func readTag() -> (field: Int, wire: Int)? {
            guard let raw = ProtobufStepCodec.readVarint(from: data, offset: &offset) else { return nil }
            return (Int(raw >> 3), Int(raw & 0x07))
        }

        mutating func readVarint() -> UInt64? {
            ProtobufStepCodec.readVarint(from: data, offset: &offset)
        }

        mutating func readLengthDelimited() -> Data? {
            guard let lenU64 = readVarint() else { return nil }
            let len = Int(lenU64)
            guard len >= 0, offset + len <= data.count else {
                offset = data.count
                return nil
            }
            let slice = data.subdata(in: (data.startIndex + offset)..<(data.startIndex + offset + len))
            offset += len
            return slice
        }

        mutating func readString() -> String? {
            guard let bytes = readLengthDelimited() else { return nil }
            return String(data: bytes, encoding: .utf8)
        }

        mutating func readFloat() -> Float? {
            guard offset + 4 <= data.count else {
                offset = data.count
                return nil
            }
            let base = data.startIndex + offset
            let bits = UInt32(data[base])
                | (UInt32(data[base + 1]) << 8)
                | (UInt32(data[base + 2]) << 16)
                | (UInt32(data[base + 3]) << 24)
            offset += 4
            return Float(bitPattern: bits)
        }

        mutating func skipField(wireType: Int) {
            switch wireType {
            case 0:
                _ = readVarint()
            case 1:
                offset = min(data.count, offset + 8)
            case 2:
                if let len = readVarint() {
                    offset = min(data.count, offset + max(0, Int(len)))
                } else {
                    offset = data.count
                }
            case 5:
                offset = min(data.count, offset + 4)
            default:
                offset = data.count
            }
        }
    }

    private static func decodeTimestampDate(_ data: Data) -> Date? {
        var r = Reader(data: data)
        var secs: Int64? = nil
        var nanos: Int64 = 0
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 0):
                if let v = r.readVarint() { secs = Int64(bitPattern: v) }
            case (2, 0):
                if let v = r.readVarint() { nanos = Int64(bitPattern: v) }
            default:
                r.skipField(wireType: w)
            }
        }
        guard let secs, secs > 946_684_800 else { return nil }
        return Date(timeIntervalSince1970: TimeInterval(secs) + TimeInterval(nanos) / 1_000_000_000.0)
    }

    // MARK: - Enum Wire Mappers

    public static func permissionPresetEnumNumber(_ preset: AgentPermissionPreset?) -> Int {
        switch preset {
        case .defaultPolicy: return 1
        case .requestReview: return 2
        case .turbo: return 3
        case .auto: return 6
        case .inheritGlobal, nil: return 0
        }
    }

    public static func permissionScopeEnumNumber(_ scope: String) -> Int {
        let upper = scope.uppercased()
        if upper.contains("UNSPECIFIED") { return 0 }
        if upper.contains("ONCE") { return 1 }
        if upper.contains("CONVERSATION") || upper.contains("TURN") { return 2 }
        if upper.contains("WORKSPACE") { return 3 }
        if upper.contains("GLOBAL") || upper.contains("ALWAYS") { return 4 }
        if upper.contains("PROJECT") { return 5 }
        return 1
    }

    // MARK: - 1. Cloud Conversations (`ListConversations`)

    public struct DirectCloudConversationsPage: Sendable {
        public let summaries: [CascadeSummary]
        public let nextPageToken: String

        public init(summaries: [CascadeSummary], nextPageToken: String) {
            self.summaries = summaries
            self.nextPageToken = nextPageToken
        }
    }

    public static func encodeListConversationsRequest(
        pageSize: Int = 100,
        pageToken: String? = nil,
        projectId: String? = nil
    ) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, pageToken)
        w.writeInt32Field(2, pageSize)
        w.writeStringField(4, projectId)
        return w.data
    }

    public static func decodeListConversationsResponse(
        _ data: Data,
        cloudProjectsById: [String: ProjectWorkspace] = [:],
        now: Date = Date()
    ) -> DirectCloudConversationsPage {
        var r = Reader(data: data)
        var summaries: [CascadeSummary] = []
        var nextPageToken = ""
        while r.hasRemaining {
            guard let (field, wire) = r.readTag() else { break }
            switch (field, wire) {
            case (1, 2):
                if let sub = r.readLengthDelimited(),
                   let summary = decodeConversationSummary(sub, cloudProjectsById: cloudProjectsById, now: now) {
                    summaries.append(summary)
                }
            case (2, 2):
                nextPageToken = r.readString() ?? ""
            default:
                r.skipField(wireType: wire)
            }
        }
        return DirectCloudConversationsPage(summaries: summaries, nextPageToken: nextPageToken)
    }

    private static func decodeConversationSummary(
        _ data: Data,
        cloudProjectsById: [String: ProjectWorkspace],
        now: Date
    ) -> CascadeSummary? {
        var r = Reader(data: data)
        var summaryText = ""
        var stepCount = 0
        var lastModified: Date? = nil
        var created: Date? = nil
        var trajectoryId = ""
        var rawRunStatus = 0
        var hasWaitingSteps = false
        var primaryWorkspaceUri = ""
        var branchName: String? = nil
        var annotTitle: String? = nil
        var isArchived = false
        var isPinned = false
        var markedAsUnread = false
        var lastUserViewTime: Date? = nil
        var annotProjectId: String? = nil
        var metaProjectId: String? = nil
        var killed = false
        var lastUserInputStepIndex = 0

        while r.hasRemaining {
            guard let (field, wire) = r.readTag() else { break }
            switch (field, wire) {
            case (1, 2):
                summaryText = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (2, 0):
                stepCount = Int(r.readVarint() ?? 0)
            case (3, 2):
                if let sub = r.readLengthDelimited() { lastModified = decodeTimestampDate(sub) }
            case (4, 2):
                trajectoryId = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (5, 0):
                rawRunStatus = Int(r.readVarint() ?? 0)
            case (7, 2):
                if let sub = r.readLengthDelimited() { created = decodeTimestampDate(sub) }
            case (8, 2):
                if let sub = r.readLengthDelimited(), !sub.isEmpty { hasWaitingSteps = true }
            case (9, 2):
                if let sub = r.readLengthDelimited() {
                    let ws = decodeWorkspaceProto(sub)
                    if primaryWorkspaceUri.isEmpty && !ws.uri.isEmpty {
                        primaryWorkspaceUri = ws.uri
                    }
                    if branchName == nil, let b = ws.branch, !b.isEmpty {
                        branchName = b
                    }
                }
            case (15, 2):
                if let sub = r.readLengthDelimited() {
                    var ar = Reader(data: sub)
                    while ar.hasRemaining {
                        guard let (af, aw) = ar.readTag() else { break }
                        switch (af, aw) {
                        case (1, 2):
                            let t = (ar.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                            if !t.isEmpty { annotTitle = t }
                        case (4, 0):
                            isArchived = (ar.readVarint() ?? 0) != 0
                        case (7, 2):
                            if let ts = ar.readLengthDelimited() { lastUserViewTime = decodeTimestampDate(ts) }
                        case (8, 0):
                            markedAsUnread = (ar.readVarint() ?? 0) != 0
                        case (12, 0):
                            isPinned = (ar.readVarint() ?? 0) != 0
                        case (23, 2):
                            let p = (ar.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                            if !p.isEmpty { annotProjectId = p }
                        default:
                            ar.skipField(wireType: aw)
                        }
                    }
                }
            case (16, 0):
                lastUserInputStepIndex = Int(r.readVarint() ?? 0)
            case (17, 2):
                if let sub = r.readLengthDelimited() {
                    var mr = Reader(data: sub)
                    while mr.hasRemaining {
                        guard let (mf, mw) = mr.readTag() else { break }
                        switch (mf, mw) {
                        case (1, 2):
                            if let wsBytes = mr.readLengthDelimited() {
                                let ws = decodeWorkspaceProto(wsBytes)
                                if primaryWorkspaceUri.isEmpty && !ws.uri.isEmpty {
                                    primaryWorkspaceUri = ws.uri
                                }
                                if branchName == nil, let b = ws.branch, !b.isEmpty {
                                    branchName = b
                                }
                            }
                        case (2, 2):
                            if let ts = mr.readLengthDelimited(), created == nil {
                                created = decodeTimestampDate(ts)
                            }
                        case (7, 2):
                            let uri = (mr.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                            if primaryWorkspaceUri.isEmpty && !uri.isEmpty && !AntigravityCloudDetector.isGenericContainerURI(uri) {
                                primaryWorkspaceUri = uri
                            }
                        case (18, 2):
                            let p = (mr.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                            if !p.isEmpty { metaProjectId = p }
                        default:
                            mr.skipField(wireType: mw)
                        }
                    }
                }
            case (23, 0):
                killed = (r.readVarint() ?? 0) != 0
            default:
                r.skipField(wireType: wire)
            }
        }

        guard !trajectoryId.isEmpty else { return nil }
        if killed && rawRunStatus == 0 { return nil }

        let effectiveStepCount = max(stepCount, lastUserInputStepIndex > 0 ? lastUserInputStepIndex + 1 : 0)
        let rawProjectId: String? = AntigravityCloudDetector.nonSentinelCloudProjectId(annotProjectId)
            ?? AntigravityCloudDetector.nonSentinelCloudProjectId(metaProjectId)
        let matchedProject = resolveCloudProject(
            cloudProjectId: rawProjectId,
            workspaceUri: primaryWorkspaceUri,
            cloudProjectsById: cloudProjectsById
        )

        let effectiveWorkspaceUri: String = {
            if let matchedProject { return matchedProject.workspaceUri }
            if !primaryWorkspaceUri.isEmpty
                && !AntigravityCloudDetector.isGenericContainerURI(primaryWorkspaceUri)
                && !AntigravityCloudDetector.isPlaygroundScratchURI(primaryWorkspaceUri) {
                let normalized = AntigravityCloudDetector.normalizeWorkspaceURI(primaryWorkspaceUri, isCloud: true)
                if !AntigravityCloudDetector.isSyntheticUuidCloudUri(normalized) {
                    return normalized
                }
            }
            return ""
        }()

        let effectiveProjectSlug: String = {
            if let matchedProject { return matchedProject.name }
            if !effectiveWorkspaceUri.isEmpty {
                if let label = AntigravityCloudDetector.extractCloudLocationLabel(effectiveWorkspaceUri),
                   !label.isEmpty,
                   !AntigravityCloudDetector.isStandardHyphenatedUuid(label) {
                    return label
                }
                let last = (effectiveWorkspaceUri as NSString).lastPathComponent
                if !last.isEmpty
                    && !AntigravityCloudDetector.isNoProjectSlug(last)
                    && !AntigravityCloudDetector.isStandardHyphenatedUuid(last) {
                    return last
                }
            }
            return AntigravityCloudDetector.noProjectDisplayName
        }()
        let isUnassigned = (matchedProject == nil)
            && (rawProjectId == nil)
            && AntigravityCloudDetector.isNoProjectSlug(effectiveProjectSlug)

        let chosenTitle: String? = {
            if let annotTitle, !annotTitle.isEmpty { return annotTitle }
            if !summaryText.isEmpty { return summaryText }
            return nil
        }()
        let hasResolvedTitle = (chosenTitle != nil)
        let shortTail = String(trajectoryId.split(separator: "/").last.map(String.init)?.prefix(8) ?? trajectoryId.prefix(8))
        let displayTitle = chosenTitle ?? "Cloud Task \(shortTail)"

        let status: CortexStepStatus = {
            if hasWaitingSteps { return .waiting }
            switch rawRunStatus {
            case 2, 4: return .inProgress
            case 3: return .cancelled
            case 1: return .done
            default: return effectiveStepCount > 0 ? .done : .unspecified
            }
        }()

        let updatedAt = lastModified ?? created ?? now
        let isUnread: Bool = {
            if status == .inProgress || status == .pending { return false }
            if markedAsUnread || status == .waiting { return true }
            if let lastUserViewTime { return updatedAt.timeIntervalSince(lastUserViewTime) > 0.5 }
            return false
        }()

        let statusSubtitle = AntigravityRPCClient.buildLiveStatusSubtitle(
            status: status,
            stepCount: effectiveStepCount,
            isUnread: isUnread
        )

        return CascadeSummary(
            cascadeId: trajectoryId,
            title: displayTitle,
            projectSlug: effectiveProjectSlug,
            workspaceUri: isUnassigned ? "" : effectiveWorkspaceUri,
            branchName: isUnassigned ? "" : (branchName ?? matchedProject?.activeBranch ?? "main"),
            status: status,
            stepCount: effectiveStepCount,
            currentStepIndex: max(1, effectiveStepCount),
            totalSteps: max(1, effectiveStepCount),
            updatedAt: updatedAt,
            relativeTimeLabel: formatRelativeTimeLabel(from: updatedAt, now: now),
            statusSubtitle: statusSubtitle,
            isPinned: isPinned,
            isArchived: isArchived,
            isUnread: isUnread,
            isCloud: true,
            cloudProjectId: isUnassigned ? nil : (matchedProject?.cloudProjectId ?? matchedProject?.id ?? rawProjectId),
            originInstanceUuid: nil,
            originHostName: "Antigravity",
            lastUserViewTime: lastUserViewTime,
            hasResolvedTitle: hasResolvedTitle,
            hasAuthoritativeAnnotations: true
        )
    }

    private static func decodeWorkspaceProto(_ data: Data) -> (uri: String, branch: String?) {
        var r = Reader(data: data)
        var folderUri = ""
        var gitRootUri = ""
        var branch: String? = nil
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 2):
                folderUri = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (2, 2):
                gitRootUri = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (4, 2):
                let b = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !b.isEmpty { branch = b }
            default:
                r.skipField(wireType: w)
            }
        }
        return (folderUri.isEmpty ? gitRootUri : folderUri, branch)
    }

    private static func resolveCloudProject(
        cloudProjectId: String?,
        workspaceUri: String,
        cloudProjectsById: [String: ProjectWorkspace]
    ) -> ProjectWorkspace? {
        guard !cloudProjectsById.isEmpty else { return nil }
        let namedProjects = cloudProjectsById.values.filter { !$0.isNoProject }
        guard !namedProjects.isEmpty else { return nil }
        if let cid = AntigravityCloudDetector.nonSentinelCloudProjectId(cloudProjectId) {
            if let exact = cloudProjectsById[cid], !exact.isNoProject { return exact }
            let norm = cid.lowercased().replacingOccurrences(of: "projects/", with: "")
            if let match = namedProjects.first(where: { cp in
                let cpId = (cp.cloudProjectId ?? cp.id).lowercased().replacingOccurrences(of: "projects/", with: "")
                return cpId == norm || cp.id.lowercased().replacingOccurrences(of: "projects/", with: "") == norm
            }) {
                return match
            }
        }
        if !workspaceUri.isEmpty && !AntigravityCloudDetector.isGenericContainerURI(workspaceUri) {
            if let byUri = namedProjects.first(where: {
                $0.workspaceUri.caseInsensitiveCompare(workspaceUri) == .orderedSame
            }) {
                return byUri
            }
            if let label = AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri) {
                if let byLabel = namedProjects.first(where: { cp in
                    cp.name.caseInsensitiveCompare(label) == .orderedSame
                        || AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri)?.caseInsensitiveCompare(label) == .orderedSame
                }) {
                    return byLabel
                }
            }
        }
        return nil
    }

    // MARK: - 2. Cloud Projects & Resources (`ListProjects`, `CreateProject`, `ListAvailableResources`)

    public static func encodeListProjectsRequest() -> Data { Data() }

    public static func decodeListProjectsResponse(_ data: Data) -> [ProjectWorkspace] {
        var r = Reader(data: data)
        var projects: [ProjectWorkspace] = []
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            if f == 1 && w == 2, let sub = r.readLengthDelimited(), let proj = decodeProjectProto(sub) {
                projects.append(proj)
            } else {
                r.skipField(wireType: w)
            }
        }
        return projects
    }

    public static func decodeCreateProjectResponse(_ data: Data) -> ProjectWorkspace? {
        var r = Reader(data: data)
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            if f == 1 && w == 2, let sub = r.readLengthDelimited() {
                return decodeProjectProto(sub)
            }
            r.skipField(wireType: w)
        }
        return nil
    }

    public static func encodeCreateProjectRequest(
        projectId: String,
        title: String,
        setupScript: String = "",
        githubRepoFullName: String? = nil,
        driveLinks: [String] = []
    ) -> Data {
        var proj = ProtoWriter()
        proj.writeStringField(1, projectId)
        proj.writeStringField(2, title)
        if let repo = githubRepoFullName?.trimmingCharacters(in: .whitespacesAndNewlines), !repo.isEmpty {
            var res = ProtoWriter()
            res.writeStringField(1, "github")
            res.writeStringField(2, repo)
            res.writeStringField(3, repo)
            proj.writeMessageField(5, res.data)
        }
        for link in driveLinks {
            let trimmed = link.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            var res = ProtoWriter()
            res.writeStringField(1, "google_drive")
            res.writeStringField(2, trimmed)
            res.writeStringField(3, trimmed)
            res.writeStringField(4, trimmed)
            proj.writeMessageField(5, res.data)
        }
        let cleanedScript = setupScript.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanedScript.isEmpty {
            proj.writeStringField(7, cleanedScript)
        }

        var req = ProtoWriter()
        req.writeMessageField(1, proj.data)
        req.writeStringField(2, projectId)
        return req.data
    }

    public static func encodeListAvailableResourcesRequest(resourceType: String = "github") -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, resourceType)
        return w.data
    }

    public static func decodeListAvailableResourcesResponse(_ data: Data) -> [GitHubRepoItem] {
        var r = Reader(data: data)
        var repos: [GitHubRepoItem] = []
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            if f == 1 && w == 2, let sub = r.readLengthDelimited(), let item = decodeProjectResourceAsRepo(sub) {
                repos.append(item)
            } else {
                r.skipField(wireType: w)
            }
        }
        return repos
    }

    private static func decodeProjectProto(_ data: Data) -> ProjectWorkspace? {
        var r = Reader(data: data)
        var projectId = ""
        var title = ""
        var archived = false
        var repoDisplay: String? = nil
        var defaultBranch = "main"

        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 2):
                projectId = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (2, 2):
                title = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (4, 0):
                archived = (r.readVarint() ?? 0) != 0
            case (5, 2):
                if let sub = r.readLengthDelimited() {
                    let parsed = decodeProjectResourceLabel(sub)
                    if repoDisplay == nil, let name = parsed.name, !name.isEmpty {
                        repoDisplay = name
                    }
                    if let branch = parsed.branch, !branch.isEmpty {
                        defaultBranch = branch
                    }
                }
            default:
                r.skipField(wireType: w)
            }
        }
        guard !projectId.isEmpty, !archived, !AntigravityCloudDetector.isNoProjectSlug(projectId) else { return nil }
        if (repoDisplay?.isEmpty ?? true) && !title.isEmpty && AntigravityCloudDetector.isNoProjectSlug(title) {
            return nil
        }
        let displayName = title.isEmpty ? (repoDisplay?.split(separator: "/").last.map(String.init) ?? projectId) : title
        guard !AntigravityCloudDetector.isNoProjectSlug(displayName) else { return nil }
        let slug = repoDisplay ?? projectId
        let workspaceUri = "cloud://\(slug)"
        return ProjectWorkspace(
            id: projectId,
            name: displayName,
            pathDisplay: workspaceUri,
            workspaceUri: workspaceUri,
            runtime: .cloud,
            hostName: "Antigravity",
            activeBranch: defaultBranch,
            cloudProjectId: projectId,
            originInstanceUuid: nil
        )
    }

    private static func decodeProjectResourceLabel(_ data: Data) -> (name: String?, branch: String?) {
        var r = Reader(data: data)
        var resourceId = ""
        var displayName = ""
        var url = ""
        var defaultBranch: String? = nil
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (2, 2): resourceId = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (3, 2): displayName = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (4, 2): url = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (13, 2):
                let b = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !b.isEmpty { defaultBranch = b }
            default:
                r.skipField(wireType: w)
            }
        }
        let raw = !displayName.isEmpty ? displayName : (!resourceId.isEmpty ? resourceId : url)
        guard !raw.isEmpty else { return (nil, defaultBranch) }
        var cleaned = raw
            .replacingOccurrences(of: "https://github.com/", with: "")
            .replacingOccurrences(of: "http://github.com/", with: "")
            .replacingOccurrences(of: "cloud://", with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        if cleaned.hasSuffix(".git") {
            cleaned = String(cleaned.dropLast(4))
        }
        return (cleaned.isEmpty ? nil : cleaned, defaultBranch)
    }

    private static func decodeProjectResourceAsRepo(_ data: Data) -> GitHubRepoItem? {
        var r = Reader(data: data)
        var resourceId = ""
        var displayName = ""
        var visibility = 0
        var defaultBranch = "main"
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (2, 2): resourceId = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (3, 2): displayName = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (12, 0): visibility = Int(r.readVarint() ?? 0)
            case (13, 2):
                let b = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !b.isEmpty { defaultBranch = b }
            default:
                r.skipField(wireType: w)
            }
        }
        let fullName = !displayName.isEmpty ? displayName : resourceId
        guard !fullName.isEmpty else { return nil }
        return GitHubRepoItem(
            id: "repo-\(fullName)",
            fullName: fullName,
            visibilityLabel: visibility == 2 ? "Private" : "GitHub",
            defaultBranch: defaultBranch
        )
    }

    // MARK: - 3. Cloud Automations / Remote Triggers (`ListTriggers`, `CreateTrigger`, `UpdateTrigger`, `RunTrigger`, `DeleteTrigger`)

    public struct DirectCloudTriggersPage: Sendable {
        public let automations: [AutomationItem]
        public let nextPageToken: String

        public init(automations: [AutomationItem], nextPageToken: String) {
            self.automations = automations
            self.nextPageToken = nextPageToken
        }
    }

    public static func encodeListTriggersRequest(
        pageSize: Int = 50,
        pageToken: String? = nil
    ) -> Data {
        var w = ProtoWriter()
        w.writeInt32Field(1, pageSize)
        w.writeStringField(2, pageToken)
        return w.data
    }

    public static func decodeListTriggersResponse(
        _ data: Data,
        cloudProjectsById: [String: ProjectWorkspace] = [:],
        projectNameById: [String: String] = [:],
        now: Date = Date()
    ) -> DirectCloudTriggersPage {
        var r = Reader(data: data)
        var items: [AutomationItem] = []
        var nextPageToken = ""
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 2):
                if let sub = r.readLengthDelimited(),
                   let item = decodeTriggerProto(
                       sub,
                       cloudProjectsById: cloudProjectsById,
                       projectNameById: projectNameById,
                       now: now
                   ) {
                    items.append(item)
                }
            case (2, 2):
                nextPageToken = r.readString() ?? ""
            default:
                r.skipField(wireType: w)
            }
        }
        return DirectCloudTriggersPage(automations: items, nextPageToken: nextPageToken)
    }

    public static func decodeSingleTriggerResponse(
        _ data: Data,
        cloudProjectsById: [String: ProjectWorkspace] = [:],
        projectNameById: [String: String] = [:],
        now: Date = Date()
    ) -> AutomationItem? {
        var r = Reader(data: data)
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            if f == 1 && w == 2, let sub = r.readLengthDelimited() {
                return decodeTriggerProto(
                    sub,
                    cloudProjectsById: cloudProjectsById,
                    projectNameById: projectNameById,
                    now: now
                )
            }
            r.skipField(wireType: w)
        }
        return nil
    }

    public static func encodeCreateTriggerRequest(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectId: String? = nil,
        timeZone: String? = nil,
        enabled: Bool = true
    ) -> Data {
        let triggerData = encodeTriggerMessage(
            triggerId: nil,
            state: enabled ? 1 : 2,
            displayName: displayName,
            prompt: prompt,
            optionId: "cron",
            cronExpression: cronExpression,
            timeZone: timeZone,
            projectId: projectId
        )
        var w = ProtoWriter()
        w.writeMessageField(1, triggerData)
        return w.data
    }

    public static func encodeUpdateTriggerStateRequest(triggerId: String, paused: Bool) -> Data {
        var trig = ProtoWriter()
        trig.writeStringField(1, stripCloudTriggerPrefix(triggerId))
        trig.writeInt32Field(3, paused ? 2 : 1)
        var req = ProtoWriter()
        req.writeMessageField(1, trig.data)
        req.writeStringField(2, "state")
        return req.data
    }

    public static func encodeUpdateTriggerRequest(
        triggerId: String,
        displayName: String? = nil,
        prompt: String? = nil,
        cronExpression: String? = nil,
        timeZone: String? = nil,
        projectId: String? = nil,
        paused: Bool? = nil
    ) -> Data {
        let cleanId = stripCloudTriggerPrefix(triggerId)
        var mask: [String] = []
        if paused != nil { mask.append("state") }
        if let displayName, !displayName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { mask.append("display_name") }
        if let prompt, !prompt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { mask.append("prompt") }
        if let cronExpression, !cronExpression.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { mask.append("fields") }
        if projectId != nil { mask.append("project_id") }

        let triggerData = encodeTriggerMessage(
            triggerId: cleanId,
            state: paused.map { $0 ? 2 : 1 },
            displayName: displayName,
            prompt: prompt,
            optionId: (cronExpression?.isEmpty == false) ? "cron" : nil,
            cronExpression: cronExpression,
            timeZone: timeZone,
            projectId: projectId
        )
        var req = ProtoWriter()
        req.writeMessageField(1, triggerData)
        for path in mask {
            req.writeStringField(2, path)
        }
        return req.data
    }

    public static func encodeRunTriggerRequest(triggerId: String) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, stripCloudTriggerPrefix(triggerId))
        return w.data
    }

    public static func encodeDeleteTriggerRequest(triggerId: String, abortActiveRuns: Bool = true) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, stripCloudTriggerPrefix(triggerId))
        w.writeBoolField(2, abortActiveRuns)
        return w.data
    }

    /// `google.gca.aicode.v1alpha.ListTriggerOptionsRequest`:
    /// field 1 (`string`): `agent_id` (optional).
    public static func encodeListTriggerOptionsRequest(agentId: String? = nil) -> Data {
        var w = ProtoWriter()
        if let trimmed = agentId?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
            w.writeStringField(1, trimmed)
        }
        return w.data
    }

    /// `google.gca.aicode.v1alpha.ListTriggerOptionsResponse`:
    /// - field 1 (`repeated TriggerOption`): `trigger_options`
    /// - field 2 (`bool`): `oauth_consent_required`
    /// - field 3 (`string`): `oauth_authorize_uri`
    public static func decodeListTriggerOptionsResponse(_ data: Data) -> CloudTriggerAuthState {
        var r = Reader(data: data)
        var options: [CloudTriggerOption] = []
        var oauthConsentRequired = false
        var oauthAuthorizeUri: String? = nil
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 2):
                if let sub = r.readLengthDelimited(),
                   let opt = decodeTriggerOptionProto(sub) {
                    options.append(opt)
                }
            case (2, 0):
                oauthConsentRequired = (r.readVarint() ?? 0) != 0
            case (3, 2):
                let uri = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !uri.isEmpty { oauthAuthorizeUri = uri }
            default:
                r.skipField(wireType: w)
            }
        }
        return CloudTriggerAuthState(
            options: options,
            oauthConsentRequired: oauthConsentRequired,
            oauthAuthorizeUri: oauthConsentRequired ? oauthAuthorizeUri : nil
        )
    }

    private static func decodeTriggerOptionProto(_ data: Data) -> CloudTriggerOption? {
        var r = Reader(data: data)
        var id = ""
        var displayName = ""
        var description = ""
        var category = 1
        var oauthConsentRequired = false
        var oauthAuthorizeUri: String? = nil
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 2): id = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (2, 2): displayName = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (3, 2): description = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (4, 0): category = Int(r.readVarint() ?? 1)
            case (6, 0): oauthConsentRequired = (r.readVarint() ?? 0) != 0
            case (7, 2):
                let uri = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !uri.isEmpty { oauthAuthorizeUri = uri }
            default:
                r.skipField(wireType: w)
            }
        }
        guard !id.isEmpty else { return nil }
        return CloudTriggerOption(
            id: id,
            displayName: displayName.isEmpty ? id : displayName,
            description: description,
            category: category,
            oauthConsentRequired: oauthConsentRequired,
            oauthAuthorizeUri: oauthConsentRequired ? oauthAuthorizeUri : nil
        )
    }

    /// `google.gca.aicode.v1alpha.RenewTriggerCredentialsRequest`:
    /// - field 1 (`repeated string`): `trigger_ids`
    /// - field 2 (`string`): `agent_id`
    public static func encodeRenewTriggerCredentialsRequest(
        triggerIds: [String] = [],
        agentId: String? = nil
    ) -> Data {
        var w = ProtoWriter()
        for rawId in triggerIds {
            let clean = stripCloudTriggerPrefix(rawId).trimmingCharacters(in: .whitespacesAndNewlines)
            if !clean.isEmpty {
                w.writeStringField(1, clean)
            }
        }
        if let trimmed = agentId?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
            w.writeStringField(2, trimmed)
        }
        return w.data
    }

    /// `google.gca.aicode.v1alpha.RenewTriggerCredentialsResponse`:
    /// - field 1 (`int32`): `renewed_count`
    /// - field 2 (`int32`): `trigger_count`
    /// - field 3 (`google.protobuf.Timestamp`): `agent_credential_expire_time`
    /// - field 4 (`bool`): `agent_credential_refresh_required`
    public static func decodeRenewTriggerCredentialsResponse(_ data: Data) -> CloudTriggerRenewCredentialsResult {
        var r = Reader(data: data)
        var renewedCount = 0
        var triggerCount = 0
        var expireMs: Int64? = nil
        var refreshRequired = false
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 0): renewedCount = Int(r.readVarint() ?? 0)
            case (2, 0): triggerCount = Int(r.readVarint() ?? 0)
            case (3, 2):
                if let ts = r.readLengthDelimited(), let d = decodeTimestampDate(ts) {
                    expireMs = Int64(d.timeIntervalSince1970 * 1000.0)
                }
            case (4, 0): refreshRequired = (r.readVarint() ?? 0) != 0
            default:
                r.skipField(wireType: w)
            }
        }
        return CloudTriggerRenewCredentialsResult(
            renewedCount: renewedCount,
            triggerCount: triggerCount,
            agentCredentialExpireTimeEpochMs: expireMs,
            agentCredentialRefreshRequired: refreshRequired
        )
    }

    private static func encodeTriggerMessage(
        triggerId: String?,
        state: Int?,
        displayName: String?,
        prompt: String?,
        optionId: String?,
        cronExpression: String?,
        timeZone: String?,
        projectId: String?
    ) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, triggerId)
        if let state, state > 0 { w.writeInt32Field(3, state) }
        w.writeStringField(4, displayName)
        w.writeStringField(5, prompt)
        w.writeStringField(11, optionId)
        if let cron = cronExpression?.trimmingCharacters(in: .whitespacesAndNewlines), !cron.isEmpty {
            writeTriggerFieldEntry(into: &w, key: "expression", value: cron)
        }
        if let tz = timeZone?.trimmingCharacters(in: .whitespacesAndNewlines), !tz.isEmpty {
            writeTriggerFieldEntry(into: &w, key: "time_zone", value: tz)
        }
        if let pid = projectId?.trimmingCharacters(in: .whitespacesAndNewlines), !pid.isEmpty {
            w.writeStringField(15, pid)
        }
        return w.data
    }

    private static func writeTriggerFieldEntry(into writer: inout ProtoWriter, key: String, value: String) {
        var vals = ProtoWriter()
        vals.writeStringField(1, value)
        var entry = ProtoWriter()
        entry.writeStringField(1, key)
        entry.writeMessageField(2, vals.data)
        writer.writeMessageField(12, entry.data)
    }

    private static func decodeTriggerProto(
        _ data: Data,
        cloudProjectsById: [String: ProjectWorkspace],
        projectNameById: [String: String],
        now: Date
    ) -> AutomationItem? {
        var r = Reader(data: data)
        var triggerId = ""
        var state = 0
        var displayName = ""
        var prompt = ""
        var workspaceUri = ""
        var optionId = ""
        var summary = ""
        var projectId: String? = nil
        var interactionId: String? = nil
        var lastErrorCid: String? = nil
        var credentialExpirationMs: Int64? = nil
        var lastFired: Date? = nil
        var lastErrorCode = 0
        var modelLabel: String? = nil
        var fieldsMap: [String: String] = [:]

        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 2): triggerId = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (3, 0): state = Int(r.readVarint() ?? 0)
            case (4, 2): displayName = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (5, 2): prompt = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (6, 2):
                let uri = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if workspaceUri.isEmpty { workspaceUri = uri }
            case (8, 2):
                if let cfg = r.readLengthDelimited() {
                    var cr = Reader(data: cfg)
                    while cr.hasRemaining {
                        guard let (cf, cw) = cr.readTag() else { break }
                        switch (cf, cw) {
                        case (1, 0):
                            let mInt = Int(cr.readVarint() ?? 0)
                            if let name = ProtobufStepCodec.modelEnumName(fromProtoInt: mInt) {
                                modelLabel = shortModelBadge(name)
                            }
                        case (2, 0):
                            let tier = Int(cr.readVarint() ?? 0)
                            if modelLabel == nil {
                                switch tier {
                                case 1: modelLabel = "Flash Lite"
                                case 2: modelLabel = "Flash"
                                case 3: modelLabel = "Pro"
                                default: break
                                }
                            }
                        default:
                            cr.skipField(wireType: cw)
                        }
                    }
                }
            case (11, 2): optionId = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (12, 2):
                if let entry = r.readLengthDelimited() {
                    let (k, v) = decodeTriggerFieldMapEntry(entry)
                    if !k.isEmpty && !v.isEmpty { fieldsMap[k] = v }
                }
            case (13, 2): summary = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (14, 2):
                if let ts = r.readLengthDelimited(), let d = decodeTimestampDate(ts) {
                    credentialExpirationMs = Int64(d.timeIntervalSince1970 * 1000.0)
                }
            case (15, 2):
                if let p = AntigravityCloudDetector.nonSentinelCloudProjectId(r.readString()) {
                    projectId = p
                }
            case (16, 2):
                let cid = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !cid.isEmpty { interactionId = cid }
            case (19, 2):
                if let ts = r.readLengthDelimited() { lastFired = decodeTimestampDate(ts) }
            case (23, 0): lastErrorCode = Int(r.readVarint() ?? 0)
            case (25, 2):
                let cid = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !cid.isEmpty { lastErrorCid = cid }
            default:
                r.skipField(wireType: w)
            }
        }

        guard !triggerId.isEmpty else { return nil }
        let isActive = (state == 1 || state == 5 || state == 0)
        let isCron = optionId.caseInsensitiveCompare("cron") == .orderedSame || optionId.isEmpty || fieldsMap["expression"] != nil
        let section: AutomationSectionKind = !isActive ? .paused : (isCron ? .scheduled : .alwaysOn)
        let cronExpr = fieldsMap["expression"] ?? ""
        let timeZone = fieldsMap["time_zone"] ?? "UTC"
        let resolvedProject = resolveCloudProject(cloudProjectId: projectId, workspaceUri: workspaceUri, cloudProjectsById: cloudProjectsById)
        let projectSlug: String = {
            if let resolvedProject { return resolvedProject.name }
            if let pid = projectId, let name = projectNameById[pid], !name.isEmpty {
                return name
            }
            if !workspaceUri.isEmpty {
                if let label = AntigravityCloudDetector.extractCloudLocationLabel(workspaceUri), !label.isEmpty {
                    return label
                }
                let normalized = AntigravityCloudDetector.normalizeWorkspaceURI(workspaceUri, isCloud: true)
                if let label = AntigravityCloudDetector.extractCloudLocationLabel(normalized), !label.isEmpty {
                    return label
                }
            }
            return "Antigravity Cloud"
        }()
        let resolvedTitle = !displayName.isEmpty ? displayName : (!summary.isEmpty ? summary : (prompt.isEmpty ? triggerId : String(prompt.prefix(64))))
        let resolvedModel = modelLabel ?? "Flash"
        let scheduleLabel: String = {
            if isCron {
                if !cronExpr.isEmpty {
                    return AutomationScheduleCodec.humanReadableSchedule(from: cronExpr)
                }
                return summary.isEmpty ? "Scheduled" : summary
            }
            return optionId.isEmpty ? "Event trigger" : optionId
        }()
        let scheduleSummaryText = (!summary.isEmpty && cronExpr.isEmpty && modelLabel == nil)
            ? summary
            : "\(projectSlug) · \(scheduleLabel) · \(resolvedModel)"
        let hasError = (state == 5) || (lastErrorCode != 0)
        let lastRunText: String = {
            if hasError { return "Needs review" }
            if !isActive { return state == 3 ? "Expired" : "Paused" }
            if let lastFired { return "Ran · \(formatRelativeTimeLabel(from: lastFired, now: now))" }
            return "Cloud · Ready"
        }()
        let nextRunText: String = {
            if !isActive { return state == 3 ? "Expired" : "Paused" }
            if isCron {
                return cronExpr.isEmpty ? "Active (Cloud)" : AutomationScheduleCodec.nextFireDescription(from: cronExpr, after: now)
            }
            return "Listening"
        }()

        return AutomationItem(
            id: triggerId,
            title: resolvedTitle,
            projectSlug: projectSlug,
            scheduleSummary: scheduleSummaryText,
            section: section,
            nextRunText: nextRunText,
            lastRunText: lastRunText,
            needsReview: hasError,
            isRunningNow: false,
            descriptionText: summary.isEmpty ? prompt : summary,
            prompt: prompt.isEmpty ? resolvedTitle : prompt,
            cronExpression: cronExpr,
            projectId: projectId,
            allProjects: projectId == nil && workspaceUri.isEmpty,
            modelLabel: resolvedModel,
            lastRunCascadeId: lastErrorCid ?? interactionId,
            lastError: hasError ? "Cloud trigger error (\(lastErrorCode))" : nil,
            isEnabled: isActive,
            isScheduleBuiltin: isCron,
            originInstanceUuid: cloudTriggerOriginUuid,
            repeatsLabel: scheduleLabel,
            timezoneLabel: timeZone,
            optionId: optionId.isEmpty ? nil : optionId,
            credentialExpirationTimeEpochMs: credentialExpirationMs
        )
    }

    private static func decodeTriggerFieldMapEntry(_ data: Data) -> (String, String) {
        var r = Reader(data: data)
        var key = ""
        var firstVal = ""
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 2): key = r.readString() ?? ""
            case (2, 2):
                if let sub = r.readLengthDelimited() {
                    var vr = Reader(data: sub)
                    while vr.hasRemaining {
                        guard let (vf, vw) = vr.readTag() else { break }
                        if vf == 1 && vw == 2 && firstVal.isEmpty {
                            firstVal = vr.readString() ?? ""
                        } else {
                            vr.skipField(wireType: vw)
                        }
                    }
                }
            default:
                r.skipField(wireType: w)
            }
        }
        return (key, firstVal)
    }

    // MARK: - 4. Cloud Environment, Messaging, Interactions, Cancel & Config

    public struct EnsureEnvironmentOutcome: Sendable {
        public let vmId: String
        public let connectionState: Int // 0=UNSPECIFIED, 1=STARTING, 2=CONNECTED, 3=DISCONNECTED
        public let setupStep: Int

        public var isConnected: Bool { connectionState == 2 }

        public var setupStepLabel: String {
            switch setupStep {
            case 1: return "SETTING_UP_VM"
            case 2: return "SETTING_UP_ENVIRONMENT"
            case 3: return "CLONING_REPOSITORIES"
            case 4: return "COPYING_FILES"
            default: return isConnected ? "CONNECTED" : "STARTING"
            }
        }
    }

    public static func encodeEnsureEnvironmentAceRequest(
        projectId: String? = nil,
        vmId: String? = nil,
        cascadeId: String? = nil,
        prepareSpare: Bool = false
    ) -> Data {
        var ace = ProtoWriter()
        if let pid = AntigravityCloudDetector.nonSentinelCloudProjectId(projectId) {
            ace.writeStringField(1, pid)
        }
        ace.writeStringField(2, vmId?.trimmingCharacters(in: .whitespacesAndNewlines))
        ace.writeStringField(3, cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines))
        if prepareSpare {
            ace.writeBoolField(4, true)
        }

        var req = ProtoWriter()
        req.writeMessageField(2, ace.data, writeIfEmpty: true)
        return req.data
    }

    public static func decodeEnsureEnvironmentResponse(_ data: Data) -> EnsureEnvironmentOutcome {
        var r = Reader(data: data)
        var vmId = ""
        var connState = 0
        var setupStep = 0
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            if f == 1 && w == 2, let envBytes = r.readLengthDelimited() {
                var er = Reader(data: envBytes)
                while er.hasRemaining {
                    guard let (ef, ew) = er.readTag() else { break }
                    switch (ef, ew) {
                    case (3, 2):
                        if let aceBytes = er.readLengthDelimited() {
                            var ar = Reader(data: aceBytes)
                            while ar.hasRemaining {
                                guard let (af, aw) = ar.readTag() else { break }
                                switch (af, aw) {
                                case (1, 2): vmId = ar.readString() ?? ""
                                case (2, 0): setupStep = Int(ar.readVarint() ?? 0)
                                default: ar.skipField(wireType: aw)
                                }
                            }
                        }
                    case (4, 0):
                        connState = Int(er.readVarint() ?? 0)
                    default:
                        er.skipField(wireType: ew)
                    }
                }
            } else {
                r.skipField(wireType: w)
            }
        }
        return EnsureEnvironmentOutcome(vmId: vmId, connectionState: connState, setupStep: setupStep)
    }

    public static func encodeStartCascadeRequest(
        initialPrompt: String,
        attachments: [ComposerAttachmentChip] = [],
        modelId: String? = nil,
        isModelAlias: Bool = false,
        permissionPreset: AgentPermissionPreset? = nil,
        projectId: String? = nil,
        aceVmId: String? = nil,
        workspaceUris: [String] = [],
        title: String? = nil,
        clientMessageId: String? = nil,
        includeConfigOverrides: Bool = true
    ) -> Data {
        let cfg = includeConfigOverrides
            ? encodeConfigOverrides(modelId: modelId, isModelAlias: isModelAlias, permissionPreset: permissionPreset)
            : Data()
        var w = ProtoWriter()
        w.writeStringField(2, initialPrompt)
        for uri in workspaceUris {
            if let cleaned = ProtobufStepCodec.sanitizeDirectCloudWorkspaceUri(uri) {
                w.writeStringField(4, cleaned)
            }
        }
        w.writeMessageField(6, cfg)
        for item in encodeTextAndScopeItems(messageText: initialPrompt, attachments: attachments) {
            w.writeMessageField(7, item)
        }
        let effectiveProj = AntigravityCloudDetector.nonSentinelCloudProjectId(projectId) ?? standaloneProjectId
        w.writeStringField(9, effectiveProj)
        w.writeStringField(10, aceVmId?.trimmingCharacters(in: .whitespacesAndNewlines))
        for media in encodeInlineMedia(attachments: attachments) {
            w.writeMessageField(11, media)
        }
        w.writeStringField(12, title?.trimmingCharacters(in: .whitespacesAndNewlines))
        w.writeStringField(14, clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines))
        return w.data
    }

    public static func decodeStartCascadeResponse(_ data: Data) -> String? {
        decodeCascadeIdField1(data)
    }

    public static func encodeSendUserCascadeMessageRequest(
        cascadeId: String,
        messageText: String,
        attachments: [ComposerAttachmentChip] = [],
        modelId: String? = nil,
        isModelAlias: Bool = false,
        deliveryStrategy: Int = 0,
        clientMessageId: String? = nil,
        includeConfigOverrides: Bool = true
    ) -> Data {
        let cfg = includeConfigOverrides
            ? encodeConfigOverrides(modelId: modelId, isModelAlias: isModelAlias, permissionPreset: nil)
            : Data()
        var w = ProtoWriter()
        w.writeStringField(1, cascadeId)
        w.writeStringField(2, messageText)
        for item in encodeTextAndScopeItems(messageText: messageText, attachments: attachments) {
            w.writeMessageField(4, item)
        }
        if deliveryStrategy > 0 { w.writeInt32Field(5, deliveryStrategy) }
        w.writeMessageField(7, cfg)
        for media in encodeInlineMedia(attachments: attachments) {
            w.writeMessageField(8, media)
        }
        w.writeStringField(13, clientMessageId?.trimmingCharacters(in: .whitespacesAndNewlines))
        return w.data
    }

    public static func decodeSendUserCascadeMessageResponse(_ data: Data) -> String? {
        decodeCascadeIdField1(data)
    }

    private static func decodeCascadeIdField1(_ data: Data) -> String? {
        var r = Reader(data: data)
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            if f == 1 && w == 2 {
                let s = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                return s.isEmpty ? nil : s
            }
            r.skipField(wireType: w)
        }
        return nil
    }

    private static func encodeConfigOverrides(
        modelId: String?,
        isModelAlias: Bool,
        permissionPreset: AgentPermissionPreset?
    ) -> Data {
        var w = ProtoWriter()
        if !isModelAlias, let modelId, !modelId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            let norm = AntigravityRPCClient.normalizeProtoModelEnum(modelId)
            if let num = ProtobufStepCodec.modelEnumNumber(for: norm),
               ProtobufStepCodec.isValidDirectOnePlatformModelEnum(num) {
                w.writeInt32Field(1, num)
            }
        }
        let presetNum = permissionPresetEnumNumber(permissionPreset)
        if presetNum > 0 {
            w.writeInt32Field(4, presetNum)
        }
        return w.data
    }

    private static func encodeTextAndScopeItems(
        messageText: String,
        attachments: [ComposerAttachmentChip]
    ) -> [Data] {
        let nonMedia = attachments.filter { ($0.inlineBase64Data ?? "").isEmpty }
        guard !nonMedia.isEmpty else { return [] }
        var out: [Data] = []
        if !messageText.isEmpty {
            var tw = ProtoWriter()
            tw.writeStringField(1, messageText)
            out.append(tw.data)
        }
        for chip in nonMedia {
            let uri = chip.targetUri.isEmpty ? chip.label : chip.targetUri
            var scopeWriter = ProtoWriter()
            switch chip.kind {
            case .folder:
                var dir = ProtoWriter()
                dir.writeStringField(5, uri)
                scopeWriter.writeMessageField(2, dir.data)
            case .codeQuote:
                var flr = ProtoWriter()
                flr.writeStringField(1, uri)
                scopeWriter.writeMessageField(10, flr.data)
            case .conversationMention:
                var conv = ProtoWriter()
                conv.writeStringField(1, uri)
                conv.writeStringField(2, chip.label)
                scopeWriter.writeMessageField(23, conv.data)
            case .ruleMention, .pluginMention, .skill, .action:
                // Direct Cloud OnePlatform proto has no dedicated rule/plugin scope message;
                // preserve the typed mention cleanly as an explicit text context item instead of misclassifying it as a file.
                let tag: String = switch chip.kind {
                case .ruleMention: "rule"
                case .pluginMention: "plugin"
                case .skill: "skill"
                default: "workflow"
                }
                var tw = ProtoWriter()
                tw.writeStringField(1, "[Attached \(tag): \(chip.label)]")
                out.append(tw.data)
            default:
                var file = ProtoWriter()
                file.writeStringField(5, uri)
                scopeWriter.writeMessageField(1, file.data)
            }
            if !scopeWriter.data.isEmpty {
                var item = ProtoWriter()
                item.writeMessageField(2, scopeWriter.data)
                out.append(item.data)
            }
        }
        return out
    }

    private static func encodeInlineMedia(attachments: [ComposerAttachmentChip]) -> [Data] {
        var out: [Data] = []
        for chip in attachments {
            guard let b64 = chip.inlineBase64Data, !b64.isEmpty,
                  let rawBytes = CloudRelayJSPBCodec.decodeBase64Flexible(b64),
                  !rawBytes.isEmpty else {
                continue
            }
            let mime: String = {
                if let explicit = chip.mimeType, !explicit.isEmpty { return explicit }
                switch chip.kind {
                case .imageScreenshot: return "image/jpeg"
                case .pdfDocument: return "application/pdf"
                case .audioRecording: return "audio/m4a"
                case .videoClip: return "video/mp4"
                default: return "application/octet-stream"
                }
            }()
            var mw = ProtoWriter()
            mw.writeStringField(1, mime)
            mw.writeBytesField(2, rawBytes)
            let desc = chip.label.trimmingCharacters(in: .whitespacesAndNewlines)
            if !desc.isEmpty {
                mw.writeStringField(4, desc)
            }
            out.append(mw.data)
        }
        return out
    }

    public static func encodeHandleCascadeUserInteractionRequest(
        conversationId: String,
        payload: CascadeUserInteractionPayload
    ) -> Data {
        let interactionTrajectoryId: String = {
            let trimmed = payload.trajectoryId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return trimmed.isEmpty ? conversationId : trimmed
        }()
        var inter = ProtoWriter()
        inter.writeStringField(1, interactionTrajectoryId)
        inter.writeInt32Field(2, payload.stepIndex, writeIfZero: true)
        if let rc = payload.runCommand {
            var sub = ProtoWriter()
            sub.writeBoolField(1, rc.confirm)
            sub.writeStringField(2, rc.proposedCommandLine)
            sub.writeStringField(3, rc.submittedCommandLine)
            inter.writeMessageField(5, sub.data, writeIfEmpty: true)
        } else if let perm = payload.permission {
            var sub = ProtoWriter()
            sub.writeBoolField(1, perm.allow)
            sub.writeInt32Field(2, permissionScopeEnumNumber(perm.scope))
            if !perm.grantPatterns.isEmpty {
                var grants = ProtoWriter()
                for g in perm.grantPatterns { grants.writeStringField(1, g) }
                sub.writeMessageField(4, grants.data)
            }
            inter.writeMessageField(21, sub.data, writeIfEmpty: true)
        } else if let fp = payload.filePermission {
            var sub = ProtoWriter()
            sub.writeBoolField(1, fp.allow)
            sub.writeInt32Field(2, permissionScopeEnumNumber(fp.scope))
            sub.writeStringField(3, fp.absolutePathUri)
            inter.writeMessageField(19, sub.data, writeIfEmpty: true)
        } else if let qa = payload.askQuestion {
            var entry = ProtoWriter()
            for opt in qa.selectedOptions { entry.writeStringField(4, opt) }
            entry.writeStringField(5, qa.customResponse)
            var sub = ProtoWriter()
            sub.writeMessageField(1, entry.data, writeIfEmpty: true)
            inter.writeMessageField(22, sub.data, writeIfEmpty: true)
        } else if let confirm = payload.genericConfirm {
            let fieldNum: Int
            switch payload.kind {
            case .deploy: fieldNum = 4
            case .openBrowserUrl: fieldNum = 6
            case .runExtensionCode: fieldNum = 7
            case .executeBrowserJavascript: fieldNum = 8
            case .captureBrowserScreenshot: fieldNum = 9
            case .clickBrowserPixel: fieldNum = 10
            case .browserAction: fieldNum = 13
            case .openBrowserSetup: fieldNum = 14
            case .confirmBrowserSetup: fieldNum = 15
            case .sendCommandInput: fieldNum = 16
            case .readUrlContent: fieldNum = 17
            case .mcp: fieldNum = 18
            default: fieldNum = 23
            }
            var sub = ProtoWriter()
            sub.writeBoolField(1, payload.kind == .deploy ? !confirm : confirm)
            inter.writeMessageField(fieldNum, sub.data, writeIfEmpty: true)
        }

        var req = ProtoWriter()
        req.writeStringField(1, conversationId)
        req.writeMessageField(2, inter.data)
        return req.data
    }

    public static func encodeCancelCascadeRequest(cascadeId: String, reason: String? = nil) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, cascadeId)
        w.writeStringField(2, reason)
        return w.data
    }

    public static func encodeUpsertConversationConfigRequest(
        interactionId: String,
        pinned: Bool? = nil,
        archived: Bool? = nil,
        title: String? = nil,
        lastUserViewTime: Date? = nil
    ) -> Data {
        var paths: [String] = []
        var cfg = ProtoWriter()
        cfg.writeStringField(1, interactionId)
        if let pinned {
            cfg.writeBoolField(2, pinned)
            paths.append("pinned")
        }
        if let archived {
            cfg.writeBoolField(3, archived)
            paths.append("archived")
        }
        if let title {
            cfg.writeStringField(4, title)
            paths.append("title")
        }
        if let lastUserViewTime {
            cfg.writeTimestampField(6, date: lastUserViewTime)
            paths.append("last_user_view_time")
        }
        var mask = ProtoWriter()
        for p in paths { mask.writeStringField(1, p) }
        var req = ProtoWriter()
        req.writeMessageField(1, cfg.data)
        req.writeMessageField(2, mask.data)
        return req.data
    }

    public static func encodeDeleteConversationRequest(conversationId: String) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, conversationId)
        return w.data
    }

    /// Encodes `google.gca.aicode.v1alpha.RevertCascadeToStepRequest`:
    /// - field 1 (`string`): `conversation_id`
    /// - field 2 (`int32`): `step_index` (signed two's-complement varint; `-1` reverts step 0)
    /// - field 3 (`bool`): `conversation_only`
    /// - field 4 (`string`): `request_id`
    public static func encodeRevertCascadeToStepRequest(
        conversationId: String,
        stepIndex: Int,
        conversationOnly: Bool = false,
        requestId: String = ""
    ) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, conversationId)
        w.writeInt32Field(2, stepIndex, writeIfZero: true)
        w.writeBoolField(3, conversationOnly)
        w.writeStringField(4, requestId)
        return w.data
    }

    /// Encodes `google.gca.aicode.v1alpha.ForkConversationRequest`:
    /// - field 1 (`string`): `source_conversation_id`
    /// - field 2 (`enum .exa.language_server_pb.ForkTarget`): `target`
    /// - field 3 (`optional int32`): `fork_step_index`
    public static func encodeForkConversationRequest(
        sourceConversationId: String,
        target: ForkConversationTarget = .currentWorkspace,
        forkStepIndex: Int? = nil
    ) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, sourceConversationId)
        if target.protoValue != 0 {
            w.writeInt32Field(2, target.protoValue)
        }
        if let forkStepIndex, forkStepIndex >= 0 {
            w.writeInt32Field(3, forkStepIndex, writeIfZero: true)
        }
        return w.data
    }

    /// Decodes `google.gca.aicode.v1alpha.ForkConversationResponse`:
    /// - field 1 (`string`): `new_conversation_id`
    /// - field 2 (`string`): `new_workspace_uri`
    /// - field 3 (`string`): `new_workspace_display_name`
    /// - field 4 (`int32`): `forked_step_index`
    /// - field 5 (`string`): `new_project_id`
    /// - field 6 (`string`): `new_environment_id`
    /// - field 7 (`repeated string`): `warnings`
    public static func decodeForkConversationResponse(_ data: Data) -> ForkConversationResult {
        var r = Reader(data: data)
        var newConversationId = ""
        var newWorkspaceUri = ""
        var newWorkspaceDisplayName = ""
        var forkedStepIndex = -1
        var newProjectId = ""
        var newEnvironmentId = ""
        var warnings: [String] = []
        while r.hasRemaining {
            guard let (field, wire) = r.readTag() else { break }
            switch (field, wire) {
            case (1, 2): newConversationId = r.readString() ?? ""
            case (2, 2): newWorkspaceUri = r.readString() ?? ""
            case (3, 2): newWorkspaceDisplayName = r.readString() ?? ""
            case (4, 0): forkedStepIndex = Int(Int32(bitPattern: UInt32(truncatingIfNeeded: r.readVarint() ?? 0)))
            case (5, 2): newProjectId = r.readString() ?? ""
            case (6, 2): newEnvironmentId = r.readString() ?? ""
            case (7, 2):
                if let w = r.readString()?.trimmingCharacters(in: .whitespacesAndNewlines), !w.isEmpty {
                    warnings.append(w)
                }
            default:
                r.skipField(wireType: wire)
            }
        }
        return ForkConversationResult(
            newCascadeId: newConversationId,
            newWorkspaceUri: newWorkspaceUri,
            newWorkspaceName: newWorkspaceDisplayName,
            forkedAtStepIndex: forkedStepIndex,
            newProjectId: newProjectId,
            newEnvironmentId: newEnvironmentId,
            warnings: warnings
        )
    }

    /// Encodes `ReadFileRequest` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
    /// - field 1 (`string`): `uri`
    /// - field 2 (`string`): `conversation_id`
    /// - field 3 (`bool`): `user_initiated`
    /// - field 4 (`int64`): `offset`
    public static func encodeReadFileRequest(
        uri: String,
        conversationId: String = "",
        userInitiated: Bool = true,
        offset: Int64 = 0
    ) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, uri)
        w.writeStringField(2, conversationId)
        w.writeBoolField(3, userInitiated)
        if offset > 0 {
            w.writeInt64Field(4, offset)
        }
        return w.data
    }

    /// Encodes `GetTurnDiffRequest` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
    /// - field 1 (`string`): `conversation_id`
    /// - field 2 (`uint32`): `step_index`
    /// - field 3 (`bool`): `stats_only`
    /// - field 4 (`repeated string`): `file_uris`
    public static func encodeGetTurnDiffRequest(
        conversationId: String,
        stepIndex: Int? = nil,
        statsOnly: Bool = false,
        fileUris: [String] = []
    ) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, conversationId)
        if let stepIndex, stepIndex > 0 {
            w.writeInt32Field(2, stepIndex)
        }
        if statsOnly {
            w.writeBoolField(3, true)
        }
        for uri in fileUris where !uri.isEmpty {
            w.writeStringField(4, uri)
        }
        return w.data
    }

    public struct DecodedTurnFileDiff: Sendable, Equatable {
        public let uri: String
        public let additions: Int
        public let deletions: Int
        public let originalContents: String
        public let modifiedContents: String
        public let isArtifactFile: Bool
    }

    public struct DecodedGetTurnDiffResponse: Sendable, Equatable {
        public let fileDiffs: [DecodedTurnFileDiff]
        public let totalAdditions: Int
        public let totalDeletions: Int
        public let turnStartIndex: Int
        public let turnEndIndexExclusive: Int
    }

    /// Decodes `GetTurnDiffResponse` (`LanguageServerService` & `JetskiRemoteAgentProxyService`):
    /// - field 1 (`map<string, FileDiffData>`): `file_diffs` (entry: #1 `key`, #2 `value`)
    ///   - `FileDiffData`: #1 `additions`, #2 `deletions`, #3 `original_contents`, #4 `modified_contents`, #5 `is_artifact_file`
    /// - field 2 (`int32`): `total_additions`
    /// - field 3 (`int32`): `total_deletions`
    /// - field 5 (`int32`): `turn_start_index`
    /// - field 6 (`int32`): `turn_end_index_exclusive`
    public static func decodeGetTurnDiffResponse(_ data: Data) -> DecodedGetTurnDiffResponse {
        var r = Reader(data: data)
        var entries: [DecodedTurnFileDiff] = []
        var totalAdditions = 0
        var totalDeletions = 0
        var turnStartIndex = 0
        var turnEndIndexExclusive = 0
        while r.hasRemaining {
            guard let (field, wire) = r.readTag() else { break }
            switch (field, wire) {
            case (1, 2):
                if let entryBytes = r.readLengthDelimited(),
                   let decoded = decodeTurnDiffMapEntry(entryBytes) {
                    entries.append(decoded)
                }
            case (2, 0):
                totalAdditions = Int(r.readVarint() ?? 0)
            case (3, 0):
                totalDeletions = Int(r.readVarint() ?? 0)
            case (5, 0):
                turnStartIndex = Int(r.readVarint() ?? 0)
            case (6, 0):
                turnEndIndexExclusive = Int(r.readVarint() ?? 0)
            default:
                r.skipField(wireType: wire)
            }
        }
        return DecodedGetTurnDiffResponse(
            fileDiffs: entries,
            totalAdditions: totalAdditions,
            totalDeletions: totalDeletions,
            turnStartIndex: turnStartIndex,
            turnEndIndexExclusive: turnEndIndexExclusive
        )
    }

    private static func decodeTurnDiffMapEntry(_ data: Data) -> DecodedTurnFileDiff? {
        var r = Reader(data: data)
        var key = ""
        var valueBytes: Data?
        while r.hasRemaining {
            guard let (field, wire) = r.readTag() else { break }
            switch (field, wire) {
            case (1, 2):
                key = r.readString() ?? ""
            case (2, 2):
                valueBytes = r.readLengthDelimited()
            default:
                r.skipField(wireType: wire)
            }
        }
        guard !key.isEmpty else { return nil }
        var additions = 0
        var deletions = 0
        var originalContents = ""
        var modifiedContents = ""
        var isArtifactFile = false
        if let valueBytes {
            var vr = Reader(data: valueBytes)
            while vr.hasRemaining {
                guard let (vField, vWire) = vr.readTag() else { break }
                switch (vField, vWire) {
                case (1, 0):
                    additions = Int(vr.readVarint() ?? 0)
                case (2, 0):
                    deletions = Int(vr.readVarint() ?? 0)
                case (3, 2):
                    originalContents = vr.readString() ?? ""
                case (4, 2):
                    modifiedContents = vr.readString() ?? ""
                case (5, 0):
                    isArtifactFile = (vr.readVarint() ?? 0) != 0
                default:
                    vr.skipField(wireType: vWire)
                }
            }
        }
        return DecodedTurnFileDiff(
            uri: key,
            additions: additions,
            deletions: deletions,
            originalContents: originalContents,
            modifiedContents: modifiedContents,
            isArtifactFile: isArtifactFile
        )
    }

    public struct DecodedReadFileResponse: Sendable, Equatable {
        public let content: Data
        public let truncated: Bool
    }

    /// Decodes `ReadFileResponse`:
    /// - field 1 (`bytes`): `content`
    /// - field 3 (`bool`): `truncated`
    public static func decodeReadFileResponse(_ data: Data) -> DecodedReadFileResponse {
        var r = Reader(data: data)
        var content = Data()
        var truncated = false
        while r.hasRemaining {
            guard let (field, wire) = r.readTag() else { break }
            switch (field, wire) {
            case (1, 2):
                if let bytes = r.readLengthDelimited() {
                    content.append(bytes)
                }
            case (3, 0):
                truncated = (r.readVarint() ?? 0) != 0
            default:
                r.skipField(wireType: wire)
            }
        }
        return DecodedReadFileResponse(content: content, truncated: truncated)
    }

    // MARK: - 5. Direct Cloud Streaming (`StreamAgentStateUpdates`) & `PbStreamFrameParser`

    public static func encodeStreamAgentStateUpdatesRequest(
        conversationId: String,
        trajectoryVerbosity: Int = 2,
        resumeToken: String? = nil,
        startIndex: Int? = nil,
        endIndexExclusive: Int? = nil
    ) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, conversationId)
        if startIndex != nil || endIndexExclusive != nil {
            var bounds = ProtoWriter()
            if let s = startIndex, s > 0 { bounds.writeInt32Field(1, s) }
            if let e = endIndexExclusive, e > 0 { bounds.writeInt32Field(2, e) }
            w.writeMessageField(3, bounds.data)
        }
        if trajectoryVerbosity > 0 { w.writeInt32Field(4, trajectoryVerbosity) }
        w.writeStringField(5, resumeToken)
        return w.data
    }

    public struct DecodedStreamAgentStateResponse: Sendable {
        public let update: ProtobufStepCodec.DecodedAgentStateUpdate?
        public let resumeToken: String
        public let replayingSnapshot: Bool
    }

    public static func decodeStreamAgentStateUpdatesResponse(
        _ data: Data,
        cascadeId: String
    ) -> DecodedStreamAgentStateResponse {
        var r = Reader(data: data)
        var update: ProtobufStepCodec.DecodedAgentStateUpdate? = nil
        var resumeToken = ""
        var replayingSnapshot = false
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 2):
                if let sub = r.readLengthDelimited() {
                    update = ProtobufStepCodec.decodeAgentStateUpdate(sub, cascadeId: cascadeId)
                }
            case (2, 2):
                resumeToken = r.readString() ?? ""
            case (5, 0):
                replayingSnapshot = (r.readVarint() ?? 0) != 0
            default:
                r.skipField(wireType: w)
            }
        }
        return DecodedStreamAgentStateResponse(
            update: update,
            resumeToken: resumeToken,
            replayingSnapshot: replayingSnapshot
        )
    }

    public struct DirectCloudModelOption: Sendable, Equatable {
        public let modelEnum: Int
        public let modelProtoName: String
        public let displayName: String
        public let description: String
        public let isDefault: Bool
        public let remainingFraction: Double?
        public let resetTime: Date?
        public let modelIdString: String?

        public init(
            modelEnum: Int,
            modelProtoName: String,
            displayName: String,
            description: String,
            isDefault: Bool,
            remainingFraction: Double? = nil,
            resetTime: Date? = nil,
            modelIdString: String? = nil
        ) {
            self.modelEnum = modelEnum
            self.modelProtoName = modelProtoName
            self.displayName = displayName
            self.description = description
            self.isDefault = isDefault
            self.remainingFraction = remainingFraction
            self.resetTime = resetTime
            self.modelIdString = modelIdString
        }
    }

    public struct DecodedDirectCloudModels: Sendable {
        public let options: [DirectCloudModelOption]
        public let groupedModels: [CascadeModelConfig]
        public let validModelIds: Set<String>
        public let defaultModelId: String?

        public init(
            options: [DirectCloudModelOption],
            groupedModels: [CascadeModelConfig],
            validModelIds: Set<String>,
            defaultModelId: String?
        ) {
            self.options = options
            self.groupedModels = groupedModels
            self.validModelIds = validModelIds
            self.defaultModelId = defaultModelId
        }
    }

    /// Encodes `google.gca.aicode.v1alpha.ListAvailableModelsRequest` (`execution_identity = 1`).
    public static func encodeListAvailableModelsRequest(executionIdentity: String? = nil) -> Data {
        var w = ProtoWriter()
        w.writeStringField(1, executionIdentity?.trimmingCharacters(in: .whitespacesAndNewlines))
        return w.data
    }

    /// Decodes `google.gca.aicode.v1alpha.ListAvailableModelsResponse` (`repeated ModelOption models = 1`)
    /// into both raw options and grouped `CascadeModelConfig` families ready for the model picker.
    public static func decodeListAvailableModelsResponse(_ data: Data) -> DecodedDirectCloudModels {
        var r = Reader(data: data)
        var options: [DirectCloudModelOption] = []
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            if f == 1 && w == 2, let sub = r.readLengthDelimited() {
                if let opt = decodeDirectCloudModelOption(sub) {
                    options.append(opt)
                }
            } else {
                r.skipField(wireType: w)
            }
        }
        return buildGroupedDirectCloudModels(options)
    }

    private static func decodeDirectCloudModelOption(_ data: Data) -> DirectCloudModelOption? {
        var r = Reader(data: data)
        var modelEnum = 0
        var displayName = ""
        var description = ""
        var isDefault = false
        var remainingFraction: Double? = nil
        var resetTime: Date? = nil
        var modelIdString: String? = nil
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 0):
                modelEnum = Int(r.readVarint() ?? 0)
            case (2, 2):
                displayName = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (3, 2):
                description = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            case (4, 0):
                isDefault = (r.readVarint() ?? 0) != 0
            case (5, 2):
                if let qBytes = r.readLengthDelimited() {
                    var qr = Reader(data: qBytes)
                    while qr.hasRemaining {
                        guard let (qf, qw) = qr.readTag() else { break }
                        switch (qf, qw) {
                        case (1, 5):
                            if let fval = qr.readFloat() { remainingFraction = Double(fval) }
                        case (2, 2):
                            if let ts = qr.readLengthDelimited() { resetTime = decodeTimestampDate(ts) }
                        default:
                            qr.skipField(wireType: qw)
                        }
                    }
                }
            case (6, 2):
                let s = (r.readString() ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !s.isEmpty { modelIdString = s }
            default:
                r.skipField(wireType: w)
            }
        }
        guard modelEnum > 0,
              ProtobufStepCodec.isValidDirectOnePlatformModelEnum(modelEnum),
              let protoName = ProtobufStepCodec.modelEnumName(fromProtoInt: modelEnum) else {
            return nil
        }
        let resolvedName = displayName.isEmpty ? (modelIdString ?? protoName) : displayName
        return DirectCloudModelOption(
            modelEnum: modelEnum,
            modelProtoName: protoName,
            displayName: resolvedName,
            description: description,
            isDefault: isDefault,
            remainingFraction: remainingFraction,
            resetTime: resetTime,
            modelIdString: modelIdString
        )
    }

    private static func buildGroupedDirectCloudModels(_ options: [DirectCloudModelOption]) -> DecodedDirectCloudModels {
        guard !options.isEmpty else {
            return DecodedDirectCloudModels(options: [], groupedModels: [], validModelIds: [], defaultModelId: nil)
        }
        var validIds = Set<String>()
        var explicitDefaultId: String? = nil
        var rawEntries: [CascadeModelConfig.RawModelVariantEntry] = []
        for opt in options {
            guard validIds.insert(opt.modelProtoName).inserted else { continue }
            if opt.isDefault && explicitDefaultId == nil {
                explicitDefaultId = opt.modelProtoName
            }
            let lower = opt.displayName.lowercased()
            let isOrchestrator = lower.contains("orchestrator")
            let supportsThinking = lower.contains("thinking")
                || lower.contains("neon")
                || lower.contains("carbon")
                || lower.contains("argon")
                || lower.contains("hydrogen")
                || lower.contains("opus")
            let parsedEffort: ThinkingEffortLevel = {
                if let stripped = CascadeModelConfig.stripEffortSuffix(from: opt.displayName) {
                    return stripped.effort
                }
                if lower.contains("xhigh") || lower.contains("extra") { return .extra }
                if lower.contains("low") { return .low }
                if lower.contains("medium") || lower.contains("med") { return .medium }
                return .high
            }()
            let cleanDesc: String? = (!opt.description.isEmpty && !CascadeModelConfig.isGenericBadgeLabel(opt.description))
                ? opt.description
                : nil
            let quotaSuffix: String? = opt.remainingFraction.map { frac in
                let clamped = min(1.0, max(0.0, frac))
                return "\(Int(clamped * 100.0))% left"
            }
            let baseSubtitle = cleanDesc ?? CascadeModelConfig.descriptiveSubtitle(forModelLabel: opt.displayName)
            let fullSubtitle = quotaSuffix.map { "\(baseSubtitle) · \($0)" } ?? baseSubtitle
            let cfg = CascadeModelConfig(
                modelId: opt.modelProtoName,
                displayName: opt.displayName,
                subtitle: fullSubtitle,
                hasThinkingBadge: supportsThinking,
                mode: .planning,
                agentPersona: "Default",
                effort: parsedEffort,
                isModelAlias: false,
                isOrchestrator: isOrchestrator,
                supportedEfforts: [],
                isNewBadge: false,
                isDisabled: false
            )
            rawEntries.append(
                CascadeModelConfig.RawModelVariantEntry(
                    config: cfg,
                    explicitSupportedEfforts: nil,
                    isRecommended: opt.isDefault,
                    rawDescription: cleanDesc,
                    quotaSuffix: quotaSuffix
                )
            )
        }
        let grouped = CascadeModelConfig.groupEffortVariants(rawEntries, defaultModelId: explicitDefaultId)
        let defaultId = explicitDefaultId ?? grouped.first(where: { !$0.isDisabled })?.modelId
        return DecodedDirectCloudModels(
            options: options,
            groupedModels: grouped,
            validModelIds: validIds,
            defaultModelId: defaultId
        )
    }

    public struct DecodedRpcStatus: Sendable {
        public let code: Int
        public let message: String
    }

    public static func decodeGoogleRpcStatus(_ data: Data) -> DecodedRpcStatus {
        var r = Reader(data: data)
        var code = 0
        var message = ""
        while r.hasRemaining {
            guard let (f, w) = r.readTag() else { break }
            switch (f, w) {
            case (1, 0): code = Int(r.readVarint() ?? 0)
            case (2, 2): message = r.readString() ?? ""
            default: r.skipField(wireType: w)
            }
        }
        return DecodedRpcStatus(code: code, message: message)
    }

    /// Incremental Google OnePlatform `application/x-protobuf` server-stream parser (`PbStreamParser`).
    public struct PbStreamFrameParser: Sendable {
        public enum Frame: Sendable {
            case message(Data)
            case status(DecodedRpcStatus)
        }

        private var state: Int = 0 // 0=INIT, 1=LENGTH, 2=MESSAGE, 3=INVALID
        private var currentTag: Int = 0
        private var currentLength: Int = 0
        private var lengthBytesRead: Int = 0
        private var messageBuffer = Data()

        public var isInvalid: Bool { state == 3 }

        public init() {}

        public mutating func feed(_ chunk: Data) -> [Frame] {
            guard !chunk.isEmpty, state != 3 else { return [] }
            var out: [Frame] = []
            let bytes = [UInt8](chunk)
            var i = 0
            while i < bytes.count {
                let b = Int(bytes[i])
                switch state {
                case 0:
                    if (b & 0x80) != 0 || (b & 0x07) != 2 {
                        state = 3
                        return out
                    }
                    let fieldNum = b >> 3
                    if fieldNum != 1 && fieldNum != 2 && fieldNum != 15 {
                        state = 3
                        return out
                    }
                    currentTag = fieldNum
                    currentLength = 0
                    lengthBytesRead = 0
                    state = 1
                case 1:
                    lengthBytesRead += 1
                    if lengthBytesRead == 5 && (b & 0xF0) != 0 {
                        state = 3
                        return out
                    }
                    currentLength |= (b & 0x7F) << ((lengthBytesRead - 1) * 7)
                    if (b & 0x80) == 0 {
                        if currentLength < 0 || currentLength > 64 * 1024 * 1024 {
                            state = 3
                            return out
                        }
                        if currentLength == 0 {
                            emitCurrent(into: &out)
                            state = 0
                        } else {
                            messageBuffer = Data()
                            messageBuffer.reserveCapacity(currentLength)
                            state = 2
                        }
                    }
                case 2:
                    let needed = currentLength - messageBuffer.count
                    let avail = bytes.count - i
                    let toCopy = min(needed, avail)
                    messageBuffer.append(contentsOf: bytes[i..<(i + toCopy)])
                    i += toCopy - 1
                    if messageBuffer.count == currentLength {
                        emitCurrent(into: &out)
                        state = 0
                    }
                default:
                    return out
                }
                i += 1
            }
            return out
        }

        private mutating func emitCurrent(into out: inout [Frame]) {
            switch currentTag {
            case 1: out.append(.message(messageBuffer))
            case 2: out.append(.status(DirectOnePlatformCodec.decodeGoogleRpcStatus(messageBuffer)))
            default: break
            }
            messageBuffer = Data()
            currentLength = 0
        }
    }

    // MARK: - Helpers

    private static func shortModelBadge(_ protoModel: String) -> String {
        let upper = protoModel.uppercased()
        if upper.contains("FLASH") { return "Flash" }
        if upper.contains("SONNET") { return "Sonnet" }
        if upper.contains("OPUS") { return "Opus" }
        if upper.contains("PRO") || upper.contains("M37") || upper.contains("M36") { return "Pro" }
        return "Cloud"
    }

    private static func formatRelativeTimeLabel(from date: Date, now: Date) -> String {
        let diff = max(0, Int(now.timeIntervalSince(date)))
        if diff < 60 { return "now" }
        if diff < 3600 { return "\(diff / 60)m" }
        if diff < 86_400 { return "\(diff / 3600)h" }
        return "\(diff / 86_400)d"
    }
}
