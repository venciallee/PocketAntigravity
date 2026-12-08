import Foundation

// MARK: - Apple Watch Companion Verification & Domain Enums (Forward-Compatible)

/// Deterministic Apple Watch visual verification scenes (`W01` .. `W08`).
public enum WatchVerifySceneCase: String, ResilientStringEnum, CaseIterable, Identifiable {
    case sessions = "W01_SESSIONS"
    case devices = "W02_DEVICES"
    case chatStream = "W03_CHAT_STREAM"
    case artifactSummary = "W04_ARTIFACT_SUMMARY"
    case changedFilesCompact = "W05_CHANGED_FILES_COMPACT"
    case changedFilesGrouped = "W06_CHANGED_FILES_GROUPED"
    case voiceInput = "W07_VOICE_INPUT"
    case approvalNotification = "W08_APPROVAL_NOTIFICATION"

    public var id: String { rawValue }
    public static var unknownFallback: WatchVerifySceneCase { .sessions }
}

/// Session lifecycle badge shown on Apple Watch session rows (`W01`) and chat headers (`W03`).
public enum WatchSessionStatus: String, ResilientStringEnum, CaseIterable {
    case waitingApproval
    case running
    case done
    case error
    case idle

    public static var unknownFallback: WatchSessionStatus { .idle }
}

/// Hardware / runtime icon category for devices listed on `W02_DEVICES`.
public enum WatchDeviceKind: String, ResilientStringEnum, CaseIterable {
    case laptop
    case cloud
    case desktop

    public static var unknownFallback: WatchDeviceKind { .laptop }

    public var sfSymbolName: String {
        switch self {
        case .laptop: return "laptopcomputer"
        case .cloud: return "cloud"
        case .desktop: return "desktopcomputer"
        }
    }
}

/// Inline text span emphasis used inside Watch artifact summary key points (`W04`).
public enum WatchStyledSpanKind: String, ResilientStringEnum, CaseIterable {
    case plain
    case code
    case metricHighlight

    public static var unknownFallback: WatchStyledSpanKind { .plain }
}

/// Compact file diff status letter (`A` / `M` / `D` / `R`) shown in Watch Changed Files (`W05`, `W06`).
public enum WatchFileStatusLetter: String, ResilientStringEnum, CaseIterable {
    case added = "A"
    case modified = "M"
    case deleted = "D"
    case renamed = "R"

    public static var unknownFallback: WatchFileStatusLetter { .modified }
}

/// Deep-link target when handing off a Watch screen to iPhone (`W04`, `W05`, `W06`).
public enum WatchPhoneHandoffTarget: String, ResilientStringEnum, CaseIterable {
    case chat
    case artifact
    case changes

    public static var unknownFallback: WatchPhoneHandoffTarget { .chat }
}

/// Primary CTA shown on Watch Artifact Summary (`W04`): `See changes` (Walkthrough) or `Proceed` (Implementation Plan).
public enum WatchArtifactPrimaryAction: String, ResilientStringEnum, CaseIterable {
    case seeChanges
    case proceed

    public static var unknownFallback: WatchArtifactPrimaryAction { .seeChanges }

    public var buttonTitle: String {
        switch self {
        case .seeChanges: return "See changes"
        case .proceed: return "Proceed"
        }
    }
}

/// Action kinds dispatched from Apple Watch back to the paired iPhone companion over `WatchConnectivity`.
public enum WatchRemoteCommandKind: String, ResilientStringEnum, CaseIterable {
    case selectDevice
    case approveCommand
    case denyCommand
    case sendVoiceReply
    case createVoiceTask
    case proceedPlan
    case acceptAllChanges
    case openOnPhone
    case requestRefresh

    public static var unknownFallback: WatchRemoteCommandKind { .requestRefresh }

    /// Approval-class actions require an unlocked Apple Watch worn on the user's wrist.
    public var requiresWristUnlockApproval: Bool {
        switch self {
        case .approveCommand, .proceedPlan, .acceptAllChanges:
            return true
        case .selectDevice, .denyCommand, .sendVoiceReply, .createVoiceTask, .openOnPhone, .requestRefresh:
            return false
        }
    }
}

/// Real-time 3-state voice lifecycle plus audio-interruption pause/resume (`W07_VOICE_INPUT`).
public enum WatchVoiceSessionPhase: String, ResilientStringEnum, CaseIterable {
    case listening
    case thinking
    case speaking
    case interrupted
    case idle

    public static var unknownFallback: WatchVoiceSessionPhase { .idle }

    public var displayLabel: String {
        switch self {
        case .listening: return "Listening"
        case .thinking: return "Thinking"
        case .speaking: return "Talking"
        case .interrupted: return "Paused"
        case .idle: return "Ready"
        }
    }
}

/// Purpose tag for Watch -> iPhone native `SFSpeechRecognizer` audio transcription requests (Path A).
public enum WatchVoiceCapturePurpose: String, ResilientStringEnum, CaseIterable {
    case dictatePrompt
    case approvalConfirmation

    public static var unknownFallback: WatchVoiceCapturePurpose { .dictatePrompt }
}

/// Deterministic spoken approval intent parsed from bilingual transcripts ("yes/允许" vs "no/拒绝").
public enum WatchVoiceApprovalIntent: String, ResilientStringEnum, CaseIterable {
    case approve
    case deny
    case none

    public static var unknownFallback: WatchVoiceApprovalIntent { .none }
}

/// Risk tier classifying pending Watch command approvals (`W08`) to gate `Always allow` and spoken `Yes / No`.
public enum WatchApprovalRiskLevel: String, ResilientStringEnum, CaseIterable {
    case low
    case standard
    case high

    public static var unknownFallback: WatchApprovalRiskLevel { .standard }

    public var badgeTitle: String {
        switch self {
        case .low: return "Low risk"
        case .standard: return "Standard"
        case .high: return "High risk"
        }
    }

    /// Only read-only / test / lint commands may unlock `Always allow` or guarded spoken confirmation on Watch.
    public var allowsAlwaysAllow: Bool { self == .low }
    public var allowsVoiceConfirmation: Bool { self == .low }
}

/// Grant duration selected on `W08` Watch approval cards.
public enum WatchApprovalGrantScope: String, ResilientStringEnum, CaseIterable {
    case once
    case session
    case always

    public static var unknownFallback: WatchApprovalGrantScope { .once }
}

/// Complication, Smart Stack, and Action Button deep-link destinations (`pocketion-watch://...`).
public enum WatchDeepLinkRoute: Equatable, Hashable, Sendable {
    case home
    case devices
    case newVoiceTask
    case voiceReply(cascadeId: String)
    case session(cascadeId: String)
    case approval(cascadeId: String?)

    public var url: URL {
        switch self {
        case .home:
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://home")!
        case .devices:
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://devices")!
        case .newVoiceTask:
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://voice")!
        case .voiceReply(let cascadeId):
            let encoded = cascadeId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? cascadeId
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://voice/\(encoded)")!
        case .session(let cascadeId):
            let encoded = cascadeId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? cascadeId
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://session/\(encoded)")!
        case .approval(let cascadeId):
            if let cascadeId, !cascadeId.isEmpty {
                let encoded = cascadeId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? cascadeId
                return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://approval/\(encoded)")!
            }
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://approval")!
        }
    }

    public static func parse(url: URL) -> WatchDeepLinkRoute? {
        guard let scheme = url.scheme?.lowercased(),
              scheme == WatchConnectivityCodec.complicationDeepLinkScheme
                || scheme == "pocketion"
                || scheme == "pocketagy-watch"
                || scheme == "pocketagy" else {
            return nil
        }
        let host = (url.host ?? "").lowercased()
        let pathSegments = url.pathComponents.filter { $0 != "/" && !$0.isEmpty }
        let firstArg = pathSegments.first?.removingPercentEncoding

        switch host {
        case "voice", "new-voice", "dictate":
            if let firstArg, !firstArg.isEmpty, firstArg.lowercased() != "new" {
                return .voiceReply(cascadeId: firstArg)
            }
            return .newVoiceTask
        case "approval", "approve":
            return .approval(cascadeId: firstArg)
        case "session", "cascade", "chat":
            if let firstArg, !firstArg.isEmpty {
                return .session(cascadeId: firstArg)
            }
            return .home
        case "devices":
            return .devices
        case "home", "agents", "":
            return .home
        default:
            return nil
        }
    }
}

/// Pure-Swift authorization contract implemented on watchOS via `LAContext`
/// (`LAPolicy.deviceOwnerAuthenticationWithWristDetection`) so approval actions require
/// an unlocked Apple Watch worn on the user's wrist.
public protocol WatchWristUnlockAuthorizing: Sendable {
    func verifyUnlockedOnWrist(reason: String) async -> Bool
}

/// Deterministic test/verification verifier representing an unlocked Apple Watch on wrist.
public struct AlwaysAuthorizedWristVerifier: WatchWristUnlockAuthorizing {
    public init() {}

    public func verifyUnlockedOnWrist(reason: String) async -> Bool {
        true
    }
}

/// Deterministic test/verification verifier representing a locked or off-wrist Apple Watch.
public struct LockedOffWristVerifier: WatchWristUnlockAuthorizing {
    public init() {}

    public func verifyUnlockedOnWrist(reason: String) async -> Bool {
        false
    }
}

// MARK: - Apple Watch Compact Snapshot Models

/// Paired host or Cloud runtime entry rendered on `W02_DEVICES`.
public struct WatchDeviceSnapshot: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var name: String
    public var kind: WatchDeviceKind
    public var isOnline: Bool
    public var runningCount: Int
    public var lastSeenLabel: String?
    public var isSelected: Bool

    public init(
        id: String,
        name: String,
        kind: WatchDeviceKind,
        isOnline: Bool,
        runningCount: Int = 0,
        lastSeenLabel: String? = nil,
        isSelected: Bool = false
    ) {
        self.id = id
        self.name = name
        self.kind = kind
        self.isOnline = isOnline
        self.runningCount = runningCount
        self.lastSeenLabel = lastSeenLabel
        self.isSelected = isSelected
    }

    public var subtitleText: String {
        if isOnline {
            if runningCount > 0 {
                return "Online · \(runningCount) running"
            }
            return "Online · Idle"
        }
        if let lastSeenLabel, !lastSeenLabel.isEmpty {
            return "Offline · \(lastSeenLabel)"
        }
        return "Offline"
    }
}

/// Compact chat turn bubble rendered on `W03_CHAT_STREAM`.
public struct WatchChatBubbleItem: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var isUser: Bool
    public var isVoiceInput: Bool
    public var text: String

    public init(
        id: String = UUID().uuidString,
        isUser: Bool,
        isVoiceInput: Bool = false,
        text: String
    ) {
        self.id = id
        self.isUser = isUser
        self.isVoiceInput = isVoiceInput
        self.text = text
    }
}

/// Styled inline span inside a Watch artifact bullet point (`W04`).
public struct WatchStyledTextSpan: Codable, Sendable, Equatable, Hashable {
    public var text: String
    public var kind: WatchStyledSpanKind

    public init(text: String, kind: WatchStyledSpanKind = .plain) {
        self.text = text
        self.kind = kind
    }
}

/// Numbered takeaway item inside `WatchArtifactSummarySnapshot` (`W04`).
public struct WatchArtifactPoint: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var index: Int
    public var spans: [WatchStyledTextSpan]

    public init(
        id: String? = nil,
        index: Int,
        spans: [WatchStyledTextSpan]
    ) {
        self.id = id ?? "pt-\(index)"
        self.index = index
        self.spans = spans
    }

    public var plainText: String {
        spans.map(\.text).joined()
    }
}

/// Distilled walkthrough / implementation-plan artifact summary rendered on `W03` card and `W04` screen.
/// Strictly limited to title + headline + `<= 3` numbered key points + single primary action (`See changes` or `Proceed`).
public struct WatchArtifactSummarySnapshot: Codable, Sendable, Equatable, Identifiable, Hashable {
    public static let maxKeyPoints = 3

    public var id: String
    public var title: String
    public var headline: String
    public var artifactPath: String
    public var points: [WatchArtifactPoint]
    public var primaryAction: WatchArtifactPrimaryAction

    private enum CodingKeys: String, CodingKey {
        case id, title, headline, artifactPath, points, primaryAction
    }

    public init(
        id: String = "artifact-summary",
        title: String = "Walkthrough",
        headline: String,
        artifactPath: String = "/brain/walkthrough.md",
        points: [WatchArtifactPoint],
        primaryAction: WatchArtifactPrimaryAction = .seeChanges
    ) {
        self.id = id
        self.title = title
        self.headline = headline
        self.artifactPath = artifactPath
        self.points = Array(points.prefix(Self.maxKeyPoints))
        self.primaryAction = primaryAction
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decode(String.self, forKey: .id)
        self.title = try container.decode(String.self, forKey: .title)
        self.headline = try container.decode(String.self, forKey: .headline)
        self.artifactPath = try container.decode(String.self, forKey: .artifactPath)
        let decodedPoints = try container.decode([WatchArtifactPoint].self, forKey: .points)
        self.points = Array(decodedPoints.prefix(Self.maxKeyPoints))
        self.primaryAction = try container.decodeIfPresent(WatchArtifactPrimaryAction.self, forKey: .primaryAction) ?? .seeChanges
    }

    public var pointsCountLabel: String {
        let count = points.count
        return count == 1 ? "1 key point" : "\(count) key points"
    }
}

/// Single changed file row rendered in `W05` (compact list) or `W06` ("WORTH A LOOK" high-signal rows).
public struct WatchChangedFileItem: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var filePath: String
    public var statusLetter: WatchFileStatusLetter
    public var summary: String
    public var additions: Int
    public var deletions: Int
    public var isWorthALook: Bool

    public init(
        id: String? = nil,
        filePath: String,
        statusLetter: WatchFileStatusLetter = .modified,
        summary: String,
        additions: Int = 0,
        deletions: Int = 0,
        isWorthALook: Bool = false
    ) {
        self.id = id ?? filePath
        self.filePath = filePath
        self.statusLetter = statusLetter
        self.summary = summary
        self.additions = additions
        self.deletions = deletions
        self.isWorthALook = isWorthALook
    }

    public var displayName: String {
        let trimmed = filePath.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.contains("/") {
            let parts = trimmed.split(separator: "/")
            if isWorthALook && parts.count >= 2 {
                return "\(parts[parts.count - 2])/\(parts[parts.count - 1])"
            }
            return String(parts.last ?? Substring(trimmed))
        }
        return trimmed
    }
}

/// Intent-clustered group of mechanical file edits shown under `GROUPED` on `W06`.
public struct WatchFileIntentGroup: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var count: Int
    public var title: String
    public var subtitle: String
    public var filePaths: [String]

    public init(
        id: String,
        count: Int,
        title: String,
        subtitle: String,
        filePaths: [String] = []
    ) {
        self.id = id
        self.count = count
        self.title = title
        self.subtitle = subtitle
        self.filePaths = filePaths
    }
}

/// Complete changed-files triage snapshot driving both `W05` (≤ 5 files AND zero risk items -> Watch `Accept all`)
/// and `W06` (> 5 files OR any risk item -> `WORTH A LOOK` + intent-grouped clusters + iPhone review CTA).
public struct WatchChangesSnapshot: Codable, Sendable, Equatable, Hashable {
    public static let defaultCompactThreshold = 5

    public var totalFiles: Int
    public var totalAdditions: Int
    public var totalDeletions: Int
    public var compactFiles: [WatchChangedFileItem]
    public var worthALookFiles: [WatchChangedFileItem]
    public var intentGroups: [WatchFileIntentGroup]
    public var isGroupedMode: Bool

    public init(
        totalFiles: Int,
        totalAdditions: Int,
        totalDeletions: Int,
        compactFiles: [WatchChangedFileItem] = [],
        worthALookFiles: [WatchChangedFileItem] = [],
        intentGroups: [WatchFileIntentGroup] = [],
        isGroupedMode: Bool? = nil
    ) {
        self.totalFiles = totalFiles
        self.totalAdditions = totalAdditions
        self.totalDeletions = totalDeletions
        self.compactFiles = compactFiles
        self.worthALookFiles = worthALookFiles
        self.intentGroups = intentGroups
        self.isGroupedMode = isGroupedMode
            ?? (totalFiles > Self.defaultCompactThreshold || !worthALookFiles.isEmpty || !intentGroups.isEmpty)
    }

    /// Only allow one-tap `Accept all` on Watch when `totalFiles <= 5`, zero risk items exist,
    /// and all changed files have been explicitly triaged in compact mode.
    public var canAcceptAllOnWatch: Bool {
        !isGroupedMode
            && worthALookFiles.isEmpty
            && !compactFiles.isEmpty
            && totalFiles > 0
            && totalFiles <= Self.defaultCompactThreshold
    }

    public var groupedFileCount: Int {
        let sum = intentGroups.reduce(0) { $0 + $1.count }
        return sum > 0 ? sum : max(0, totalFiles - worthALookFiles.count)
    }
}

/// Deterministic command risk classifier powering Watch `W08` tiered approvals (`Allow once`, `Always allow`,
/// and guarded voice `Yes / No` confirmation).
public enum WatchApprovalRiskClassifier {
    private static let highRiskTokens: [String] = [
        "rm ", "rm\t", "rmdir", "sudo ", "git push", "--force", " -f ", "reset --hard",
        "clean -f", "chmod ", "chown ", "curl ", "wget ", "| sh", "| bash", "| zsh",
        "dd ", "mkfs", "kill ", "pkill ", "drop table", "truncate ", "migrate",
        "deploy", "publish", "brew install", "pip install", "npm install", "npm i ",
        "yarn add", "pnpm add", "docker rm", "docker rmi", "kubectl delete",
        "kubectl apply", "terraform apply", "terraform destroy", "eval ", "> /", ">> /"
    ]

    private static let shellMetaTokens: [String] = [
        ";", "&&", "||", "|", ">", "<", "`", "$("
    ]

    private static let safeReadOnlyOrTestPrefixes: [String] = [
        "pytest", "python -m pytest", "python3 -m pytest",
        "swift test", "go test", "cargo test", "npm test", "pnpm test", "yarn test",
        "gradle test", "./gradlew test", "jest", "vitest",
        "git status", "git diff", "git log", "git branch", "git show",
        "ls", "pwd", "rg ", "grep ", "cat ", "head ", "tail ", "wc ", "which ",
        "ruff check", "eslint", "swiftlint", "ktlint", "golangci-lint"
    ]

    public static func classify(commandLine: String) -> (level: WatchApprovalRiskLevel, reason: String) {
        let normalized = commandLine
            .replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()

        guard !normalized.isEmpty else {
            return (.standard, "Requires wrist confirmation")
        }

        if normalized == "rm" || highRiskTokens.contains(where: { normalized.contains($0) }) {
            return (.high, "Destructive, privileged, or external mutation")
        }

        let containsShellChaining = shellMetaTokens.contains(where: { normalized.contains($0) })
        if !containsShellChaining {
            for prefix in safeReadOnlyOrTestPrefixes {
                if normalized == prefix || normalized.hasPrefix(prefix + " ") || (prefix.hasSuffix(" ") && normalized.hasPrefix(prefix)) {
                    return (.low, "Read-only or local test command")
                }
            }
        }

        return (.standard, "Executes command in workspace")
    }
}

/// Pure-Swift bilingual parser for guarded Watch voice approval confirmation ("yes / 允许" vs "no / 拒绝").
public enum WatchVoiceApprovalParser {
    private static let denyKeywords: [String] = [
        "don't", "do not", "never", "nope", "deny", "decline", "cancel", "reject", "abort", "stop",
        "不要", "不能", "拒绝", "取消", "停止", "算了", "别执行", "不批准", "不允许", "不同意"
    ]

    private static let approveKeywords: [String] = [
        "yes", "yeah", "yep", "allow", "approve", "confirm", "proceed", "go ahead", "run it", "okay", "ok",
        "是的", "好的", "允许", "同意", "批准", "确认", "可以", "执行"
    ]

    public static func parseIntent(from rawTranscript: String) -> WatchVoiceApprovalIntent {
        let trimmed = rawTranscript
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
        guard !trimmed.isEmpty else { return .none }

        let cleaned = trimmed
            .replacingOccurrences(of: #"[^\p{L}\p{N}\s']"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return .none }

        let tokens = cleaned.split(separator: " ").map(String.init)
        let hasStandaloneNo = tokens.contains("no") || cleaned == "不" || tokens.contains("不")
        let hasDeny = hasStandaloneNo
            || denyKeywords.contains(where: { kw in
                if kw.contains(" ") || kw.rangeOfCharacter(from: .asciiLetters) == nil {
                    return cleaned.contains(kw)
                }
                return tokens.contains(kw)
            })

        let hasNegation = tokens.contains("not") || cleaned.contains("don't") || cleaned.contains("do not") || cleaned.contains("不要") || cleaned.contains("别")
        let hasApprove = approveKeywords.contains(where: { kw in
            if kw.contains(" ") || kw.rangeOfCharacter(from: .asciiLetters) == nil {
                return cleaned.contains(kw)
            }
            return tokens.contains(kw)
        })

        // Fail-closed: any denial or negation always overrides approval signals.
        if hasDeny {
            return .deny
        }
        if hasNegation {
            return .none
        }
        if hasApprove {
            return .approve
        }
        return .none
    }
}

private extension CharacterSet {
    static let asciiLetters = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ")
}

/// Concise one-sentence spoken feedback formatter for Apple Watch native `AVSpeechSynthesizer` playback.
public enum WatchSpokenSummaryFormatter {
    public static func taskDispatchedSummary(
        targetTitle: String,
        isNewTask: Bool,
        deviceName: String
    ) -> String {
        if isNewTask {
            let cleanDevice = deviceName.trimmingCharacters(in: .whitespacesAndNewlines)
            return cleanDevice.isEmpty ? "New task started." : "New task started on \(cleanDevice)."
        }
        let cleanTarget = targetTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        return cleanTarget.isEmpty ? "Reply sent." : "Sent to \(cleanTarget)."
    }

    public static func approvalPromptSummary(for approval: WatchPendingApproval) -> String {
        let base = "\(approval.cascadeTitle) wants to run a command."
        if approval.allowsVoiceConfirmation {
            return "\(base) Say yes to allow, or no to deny."
        }
        return "\(base) Tap or double tap to approve."
    }

    public static func approvalResolvedSummary(approved: Bool, scope: WatchApprovalGrantScope) -> String {
        guard approved else { return "Command denied." }
        switch scope {
        case .always:
            return "Always allowed."
        case .session:
            return "Allowed for this session."
        case .once:
            return "Command allowed."
        }
    }

    public static func sessionUpdateSummary(for session: WatchSessionSnapshot) -> String? {
        switch session.status {
        case .waitingApproval:
            return "\(session.title) needs approval."
        case .done:
            if let changes = session.changes, changes.totalFiles > 0 {
                let unit = changes.totalFiles == 1 ? "file" : "files"
                return "\(session.title) finished. \(changes.totalFiles) \(unit) changed."
            }
            return "\(session.title) finished."
        case .error:
            return "\(session.title) needs attention."
        case .running, .idle:
            return nil
        }
    }
}

/// Pending command approval payload driving both `W08` Watch notification & in-app approval gate.
public struct WatchPendingApproval: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var cascadeId: String
    public var cascadeTitle: String
    public var stepIndex: Int
    public var totalSteps: Int
    public var promptTitle: String
    public var commandLine: String
    public var relativeTimeLabel: String
    public var workingDirectory: String?
    public var detailSummary: String?
    public var riskLevel: WatchApprovalRiskLevel
    public var riskReason: String

    private enum CodingKeys: String, CodingKey {
        case id, cascadeId, cascadeTitle, stepIndex, totalSteps, promptTitle, commandLine, relativeTimeLabel
        case workingDirectory, detailSummary, riskLevel, riskReason
    }

    public init(
        id: String? = nil,
        cascadeId: String,
        cascadeTitle: String,
        stepIndex: Int,
        totalSteps: Int,
        promptTitle: String = "Run this command?",
        commandLine: String,
        relativeTimeLabel: String = "now",
        workingDirectory: String? = nil,
        detailSummary: String? = nil,
        riskLevel: WatchApprovalRiskLevel? = nil,
        riskReason: String? = nil
    ) {
        let classified = WatchApprovalRiskClassifier.classify(commandLine: commandLine)
        self.id = id ?? "\(cascadeId)-step-\(stepIndex)"
        self.cascadeId = cascadeId
        self.cascadeTitle = cascadeTitle
        self.stepIndex = stepIndex
        self.totalSteps = totalSteps
        self.promptTitle = promptTitle
        self.commandLine = commandLine
        self.relativeTimeLabel = relativeTimeLabel
        self.workingDirectory = workingDirectory
        self.detailSummary = detailSummary
        self.riskLevel = riskLevel ?? classified.level
        self.riskReason = (riskReason?.isEmpty == false ? riskReason! : classified.reason)
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decode(String.self, forKey: .id)
        self.cascadeId = try container.decode(String.self, forKey: .cascadeId)
        self.cascadeTitle = try container.decode(String.self, forKey: .cascadeTitle)
        self.stepIndex = try container.decode(Int.self, forKey: .stepIndex)
        self.totalSteps = try container.decode(Int.self, forKey: .totalSteps)
        self.promptTitle = try container.decode(String.self, forKey: .promptTitle)
        self.commandLine = try container.decode(String.self, forKey: .commandLine)
        self.relativeTimeLabel = try container.decode(String.self, forKey: .relativeTimeLabel)
        self.workingDirectory = try container.decodeIfPresent(String.self, forKey: .workingDirectory)
        self.detailSummary = try container.decodeIfPresent(String.self, forKey: .detailSummary)
        let classified = WatchApprovalRiskClassifier.classify(commandLine: self.commandLine)
        self.riskLevel = try container.decodeIfPresent(WatchApprovalRiskLevel.self, forKey: .riskLevel) ?? classified.level
        let decodedReason = try container.decodeIfPresent(String.self, forKey: .riskReason)
        self.riskReason = (decodedReason?.isEmpty == false ? decodedReason! : classified.reason)
    }

    public var contextSubtitle: String {
        "\(cascadeTitle) · step \(max(1, stepIndex)) of \(max(stepIndex, totalSteps))"
    }

    public var allowsAlwaysAllow: Bool {
        riskLevel.allowsAlwaysAllow
    }

    public var allowsVoiceConfirmation: Bool {
        riskLevel.allowsVoiceConfirmation
    }
}

/// Compact session projection for Apple Watch (`W01` row + `W03` chat + `W04` artifact + `W05`/`W06` changes).
public struct WatchSessionSnapshot: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String { cascadeId }
    public var cascadeId: String
    public var title: String
    public var status: WatchSessionStatus
    public var isCloud: Bool
    public var currentStepIndex: Int
    public var totalSteps: Int
    public var statusSubtitle: String
    public var additions: Int
    public var deletions: Int
    public var hasUnread: Bool
    public var hostName: String
    public var recentMessages: [WatchChatBubbleItem]
    public var artifactSummary: WatchArtifactSummarySnapshot?
    public var changes: WatchChangesSnapshot?
    public var pendingApproval: WatchPendingApproval?

    public init(
        cascadeId: String,
        title: String,
        status: WatchSessionStatus,
        isCloud: Bool = false,
        currentStepIndex: Int = 1,
        totalSteps: Int = 7,
        statusSubtitle: String = "",
        additions: Int = 0,
        deletions: Int = 0,
        hasUnread: Bool = false,
        hostName: String = "Desktop",
        recentMessages: [WatchChatBubbleItem] = [],
        artifactSummary: WatchArtifactSummarySnapshot? = nil,
        changes: WatchChangesSnapshot? = nil,
        pendingApproval: WatchPendingApproval? = nil
    ) {
        self.cascadeId = cascadeId
        self.title = title
        self.status = status
        self.isCloud = isCloud
        self.currentStepIndex = currentStepIndex
        self.totalSteps = totalSteps
        self.statusSubtitle = statusSubtitle
        self.additions = additions
        self.deletions = deletions
        self.hasUnread = hasUnread
        self.hostName = hostName
        self.recentMessages = recentMessages
        self.artifactSummary = artifactSummary
        self.changes = changes
        self.pendingApproval = pendingApproval
    }

    public var chatHeaderStatusText: String {
        switch status {
        case .running:
            return "Step \(max(1, currentStepIndex)) of \(max(currentStepIndex, totalSteps)) · Running"
        case .waitingApproval:
            return "Step \(max(1, currentStepIndex)) of \(max(currentStepIndex, totalSteps)) · Approve"
        case .done:
            return "Done · \(max(1, totalSteps)) steps"
        case .error:
            return "Needs attention"
        case .idle:
            return "Ready"
        }
    }
}

/// Top-level payload synced from iPhone `PocketIon` → Apple Watch `PocketIonWatch`.
public struct WatchCompanionSnapshot: Codable, Sendable, Equatable {
    public static let schemaVersion = 1

    public var version: Int
    public var generatedAt: Date
    public var activeDeviceId: String
    public var activeDeviceName: String
    public var activeDeviceKind: WatchDeviceKind
    public var activeDeviceOnline: Bool
    public var devices: [WatchDeviceSnapshot]
    public var sessions: [WatchSessionSnapshot]
    public var activeApproval: WatchPendingApproval?
    public var preferredLanguageCode: String?

    public init(
        version: Int = WatchCompanionSnapshot.schemaVersion,
        generatedAt: Date = Date(),
        activeDeviceId: String,
        activeDeviceName: String,
        activeDeviceKind: WatchDeviceKind = .laptop,
        activeDeviceOnline: Bool = true,
        devices: [WatchDeviceSnapshot],
        sessions: [WatchSessionSnapshot],
        activeApproval: WatchPendingApproval? = nil,
        preferredLanguageCode: String? = nil
    ) {
        self.version = version
        self.generatedAt = generatedAt
        self.activeDeviceId = activeDeviceId
        self.activeDeviceName = activeDeviceName
        self.activeDeviceKind = activeDeviceKind
        self.activeDeviceOnline = activeDeviceOnline
        self.devices = devices
        self.sessions = sessions
        self.activeApproval = activeApproval
        self.preferredLanguageCode = preferredLanguageCode
    }

    /// Clean initial snapshot used on a real Apple Watch before the first `WatchConnectivity` sync arrives from iPhone.
    public static var emptyAwaitingSync: WatchCompanionSnapshot {
        WatchCompanionSnapshot(
            activeDeviceId: "",
            activeDeviceName: "iPhone",
            activeDeviceKind: .laptop,
            activeDeviceOnline: false,
            devices: [],
            sessions: [],
            activeApproval: nil
        )
    }

    /// Snapshot projected when iPhone is reachable and synced, but has not signed in to Cloud Relay or paired any desktop host yet.
    public static var unpairedOnPhone: WatchCompanionSnapshot {
        WatchCompanionSnapshot(
            activeDeviceId: "unpaired",
            activeDeviceName: "Not paired",
            activeDeviceKind: .laptop,
            activeDeviceOnline: false,
            devices: [],
            sessions: [],
            activeApproval: nil
        )
    }

    /// Compares semantic snapshot content while ignoring `generatedAt`, so `WatchConnectivityBridge`
    /// deduplicates identical bursts without suppressing real device online/offline or session updates.
    public func contentEquals(_ other: WatchCompanionSnapshot) -> Bool {
        version == other.version
            && activeDeviceId == other.activeDeviceId
            && activeDeviceName == other.activeDeviceName
            && activeDeviceKind == other.activeDeviceKind
            && activeDeviceOnline == other.activeDeviceOnline
            && devices == other.devices
            && sessions == other.sessions
            && activeApproval == other.activeApproval
            && preferredLanguageCode == other.preferredLanguageCode
    }
}

/// Command sent from Apple Watch `PocketIonWatch` → iPhone `PocketIon`.
public struct WatchRemoteCommand: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var kind: WatchRemoteCommandKind
    public var deviceId: String?
    public var cascadeId: String?
    public var stepIndex: Int?
    public var artifactPath: String?
    public var text: String?
    public var handoffTarget: WatchPhoneHandoffTarget?
    /// Optional approval scope (`once` / `session` / `always`) for `.approveCommand`.
    public var approvalScope: WatchApprovalGrantScope?
    /// Indicates the approval was triggered via guarded spoken `Yes` confirmation (low-risk only).
    public var confirmedByVoice: Bool
    /// Indicates watchOS verified the watch was unlocked and worn on wrist via
    /// `LAPolicy.deviceOwnerAuthenticationWithWristDetection` before dispatching an approval command.
    public var wristVerified: Bool
    public var createdAt: Date

    private enum CodingKeys: String, CodingKey {
        case id, kind, deviceId, cascadeId, stepIndex, artifactPath, text, handoffTarget
        case approvalScope, confirmedByVoice, wristVerified, createdAt
    }

    public init(
        id: String = UUID().uuidString,
        kind: WatchRemoteCommandKind,
        deviceId: String? = nil,
        cascadeId: String? = nil,
        stepIndex: Int? = nil,
        artifactPath: String? = nil,
        text: String? = nil,
        handoffTarget: WatchPhoneHandoffTarget? = nil,
        approvalScope: WatchApprovalGrantScope? = nil,
        confirmedByVoice: Bool = false,
        wristVerified: Bool = false,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.kind = kind
        self.deviceId = deviceId
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.artifactPath = artifactPath
        self.text = text
        self.handoffTarget = handoffTarget
        self.approvalScope = approvalScope
        self.confirmedByVoice = confirmedByVoice
        self.wristVerified = wristVerified
        self.createdAt = createdAt
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decode(String.self, forKey: .id)
        self.kind = try container.decode(WatchRemoteCommandKind.self, forKey: .kind)
        self.deviceId = try container.decodeIfPresent(String.self, forKey: .deviceId)
        self.cascadeId = try container.decodeIfPresent(String.self, forKey: .cascadeId)
        self.stepIndex = try container.decodeIfPresent(Int.self, forKey: .stepIndex)
        self.artifactPath = try container.decodeIfPresent(String.self, forKey: .artifactPath)
        self.text = try container.decodeIfPresent(String.self, forKey: .text)
        self.handoffTarget = try container.decodeIfPresent(WatchPhoneHandoffTarget.self, forKey: .handoffTarget)
        self.approvalScope = try container.decodeIfPresent(WatchApprovalGrantScope.self, forKey: .approvalScope)
        self.confirmedByVoice = try container.decodeIfPresent(Bool.self, forKey: .confirmedByVoice) ?? false
        self.wristVerified = try container.decodeIfPresent(Bool.self, forKey: .wristVerified) ?? false
        self.createdAt = try container.decode(Date.self, forKey: .createdAt)
    }

    /// Derives a concise task title from a spoken voice prompt when creating a new task from Apple Watch.
    public static func derivedTaskTitle(from prompt: String) -> String {
        let cleaned = prompt
            .replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return "New voice task" }
        let words = cleaned.split(whereSeparator: \.isWhitespace)
        let candidate = words.prefix(4).joined(separator: " ")
        if candidate.count <= 28 {
            return candidate
        }
        return String(candidate.prefix(27)) + "…"
    }
}

/// Path A Watch -> iPhone native `SFSpeechRecognizer` audio transcription request over `WatchConnectivity`.
public struct WatchVoiceAudioRequest: Codable, Sendable, Equatable {
    public var sessionId: String
    public var sampleRate: Int
    public var pcm16MonoData: Data
    public var localeHint: String?
    public var purpose: WatchVoiceCapturePurpose
    public var isFinal: Bool

    public init(
        sessionId: String = UUID().uuidString,
        sampleRate: Int = 16_000,
        pcm16MonoData: Data,
        localeHint: String? = nil,
        purpose: WatchVoiceCapturePurpose = .dictatePrompt,
        isFinal: Bool = true
    ) {
        self.sessionId = sessionId
        self.sampleRate = sampleRate
        self.pcm16MonoData = pcm16MonoData
        self.localeHint = localeHint
        self.purpose = purpose
        self.isFinal = isFinal
    }
}

/// Path A iPhone -> Watch native `SFSpeechRecognizer` transcription result.
public struct WatchVoiceTranscriptResponse: Codable, Sendable, Equatable {
    public var sessionId: String
    public var committedText: String
    public var partialText: String
    public var isFinal: Bool
    public var detectedApprovalIntent: WatchVoiceApprovalIntent
    public var errorMessage: String?

    public init(
        sessionId: String,
        committedText: String,
        partialText: String = "",
        isFinal: Bool = true,
        detectedApprovalIntent: WatchVoiceApprovalIntent = .none,
        errorMessage: String? = nil
    ) {
        self.sessionId = sessionId
        self.committedText = committedText
        self.partialText = partialText
        self.isFinal = isFinal
        self.detectedApprovalIntent = detectedApprovalIntent
        self.errorMessage = errorMessage
    }
}

// MARK: - WatchConnectivity Wire Codec & Notification Constants

public enum WatchConnectivityCodec {
    public static let snapshotKey = "pocketion_watch_snapshot_v1"
    public static let commandKey = "pocketion_watch_command_v1"
    public static let voiceAudioRequestKey = "pocketion_watch_voice_audio_req_v1"
    public static let voiceTranscriptResponseKey = "pocketion_watch_voice_transcript_res_v1"
    public static let voiceAudioFileKindKey = "pocketion_watch_voice_audio_file_v1"
    public static let complicationDeepLinkScheme = "pocketion-watch"
    public static let handoffActivityType = "com.thousandtimes.pocketion.handoff"
    public static let approvalNotificationCategory = "POCKETION_APPROVAL_REQUEST"
    public static let allowActionIdentifier = "POCKETION_APPROVAL_ALLOW"
    public static let denyActionIdentifier = "POCKETION_APPROVAL_DENY"
    public static let replyVoiceActionIdentifier = "POCKETION_APPROVAL_REPLY_VOICE"

    private static var encoder: JSONEncoder {
        let enc = JSONEncoder()
        enc.dateEncodingStrategy = .iso8601
        return enc
    }

    private static var decoder: JSONDecoder {
        let dec = JSONDecoder()
        dec.dateDecodingStrategy = .iso8601
        return dec
    }

    public static func encodeSnapshot(_ snapshot: WatchCompanionSnapshot) -> Data? {
        try? encoder.encode(snapshot)
    }

    public static func decodeSnapshot(from data: Data) -> WatchCompanionSnapshot? {
        try? decoder.decode(WatchCompanionSnapshot.self, from: data)
    }

    public static func encodeSnapshotPayload(_ snapshot: WatchCompanionSnapshot) -> [String: Any]? {
        guard let data = encodeSnapshot(snapshot) else { return nil }
        return [snapshotKey: data]
    }

    public static func decodeSnapshotPayload(_ payload: [String: Any]) -> WatchCompanionSnapshot? {
        if let data = payload[snapshotKey] as? Data {
            return decodeSnapshot(from: data)
        }
        if let b64 = payload[snapshotKey] as? String, let data = Data(base64Encoded: b64) {
            return decodeSnapshot(from: data)
        }
        return nil
    }

    public static func encodeCommand(_ command: WatchRemoteCommand) -> Data? {
        try? encoder.encode(command)
    }

    public static func decodeCommand(from data: Data) -> WatchRemoteCommand? {
        try? decoder.decode(WatchRemoteCommand.self, from: data)
    }

    public static func encodeCommandPayload(_ command: WatchRemoteCommand) -> [String: Any]? {
        guard let data = encodeCommand(command) else { return nil }
        return [commandKey: data]
    }

    public static func decodeCommandPayload(_ payload: [String: Any]) -> WatchRemoteCommand? {
        if let data = payload[commandKey] as? Data {
            return decodeCommand(from: data)
        }
        if let b64 = payload[commandKey] as? String, let data = Data(base64Encoded: b64) {
            return decodeCommand(from: data)
        }
        return nil
    }

    public static func encodeVoiceAudioRequest(_ request: WatchVoiceAudioRequest) -> Data? {
        try? encoder.encode(request)
    }

    public static func decodeVoiceAudioRequest(from data: Data) -> WatchVoiceAudioRequest? {
        try? decoder.decode(WatchVoiceAudioRequest.self, from: data)
    }

    public static func encodeVoiceAudioRequestPayload(_ request: WatchVoiceAudioRequest) -> [String: Any]? {
        guard let data = encodeVoiceAudioRequest(request) else { return nil }
        return [voiceAudioRequestKey: data]
    }

    public static func decodeVoiceAudioRequestPayload(_ payload: [String: Any]) -> WatchVoiceAudioRequest? {
        if let data = payload[voiceAudioRequestKey] as? Data {
            return decodeVoiceAudioRequest(from: data)
        }
        if let b64 = payload[voiceAudioRequestKey] as? String, let data = Data(base64Encoded: b64) {
            return decodeVoiceAudioRequest(from: data)
        }
        return nil
    }

    public static func encodeVoiceTranscriptResponse(_ response: WatchVoiceTranscriptResponse) -> Data? {
        try? encoder.encode(response)
    }

    public static func decodeVoiceTranscriptResponse(from data: Data) -> WatchVoiceTranscriptResponse? {
        try? decoder.decode(WatchVoiceTranscriptResponse.self, from: data)
    }

    public static func encodeVoiceTranscriptResponsePayload(_ response: WatchVoiceTranscriptResponse) -> [String: Any]? {
        guard let data = encodeVoiceTranscriptResponse(response) else { return nil }
        return [voiceTranscriptResponseKey: data]
    }

    public static func decodeVoiceTranscriptResponsePayload(_ payload: [String: Any]) -> WatchVoiceTranscriptResponse? {
        if let data = payload[voiceTranscriptResponseKey] as? Data {
            return decodeVoiceTranscriptResponse(from: data)
        }
        if let b64 = payload[voiceTranscriptResponseKey] as? String, let data = Data(base64Encoded: b64) {
            return decodeVoiceTranscriptResponse(from: data)
        }
        return nil
    }

    public static func pendingApproval(fromNotificationUserInfo userInfo: [AnyHashable: Any]) -> WatchPendingApproval? {
        guard let cascadeId = userInfo["cascadeId"] as? String, !cascadeId.isEmpty else {
            return nil
        }
        let cascadeTitle = (userInfo["cascadeTitle"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let commandLine = (userInfo["commandLine"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let promptTitle = (userInfo["promptTitle"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cwd = (userInfo["workingDirectory"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let detail = (userInfo["detailSummary"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let stepIndex = (userInfo["stepIndex"] as? Int) ?? 1
        let totalSteps = (userInfo["totalSteps"] as? Int) ?? max(stepIndex, 1)
        return WatchPendingApproval(
            cascadeId: cascadeId,
            cascadeTitle: (cascadeTitle?.isEmpty == false ? cascadeTitle! : "Agent task"),
            stepIndex: stepIndex,
            totalSteps: totalSteps,
            promptTitle: (promptTitle?.isEmpty == false ? promptTitle! : "Run this command?"),
            commandLine: (commandLine?.isEmpty == false ? commandLine! : "Approve pending action"),
            relativeTimeLabel: "now",
            workingDirectory: (cwd?.isEmpty == false ? cwd : nil),
            detailSummary: (detail?.isEmpty == false ? detail : nil)
        )
    }
}

// MARK: - Watch Diff Intent-Grouping Triage Engine (`W05` / `W06`)

/// Automatically chooses compact per-file listing (`<= 5` files AND zero risk items, `W05`, allowing Watch `Accept all`)
/// or high-signal intent-grouped triage (`> 5` files OR any risk item, `W06`: `WORTH A LOOK` + `GROUPED` clusters + iPhone CTA).
/// Never exposes source code lines on Apple Watch—strictly file path, `A`/`M`/`D` badge, and one-line summary.
public enum WatchDiffTriageEngine {
    private static let highSignalBasenames: Set<String> = [
        "go.mod", "go.sum", "package.json", "package-lock.json", "pnpm-lock.yaml",
        "package.swift", "cargo.toml", "pyproject.toml", "build.gradle.kts",
        "project.yml", "info.plist", "dockerfile"
    ]

    private static let highSignalPathTokens: [String] = [
        "audit", "auth", "security", "crypto", "secret", "keychain", "permission",
        "migration", "schema", "billing", "payment", "policy", "entitlement"
    ]

    public static func buildChangesSnapshot(
        from diffs: [FilePatchDiff],
        compactThreshold: Int = WatchChangesSnapshot.defaultCompactThreshold
    ) -> WatchChangesSnapshot {
        let totalFiles = diffs.count
        let totalAdditions = diffs.reduce(0) { $0 + max(0, $1.additions) }
        let totalDeletions = diffs.reduce(0) { $0 + max(0, $1.deletions) }

        guard !diffs.isEmpty else {
            return WatchChangesSnapshot(
                totalFiles: 0,
                totalAdditions: 0,
                totalDeletions: 0,
                compactFiles: [],
                worthALookFiles: [],
                intentGroups: [],
                isGroupedMode: false
            )
        }

        // Always inspect risk / high-signal items first, even when `totalFiles <= 5`.
        var worthALook: [WatchChangedFileItem] = []
        var remainder: [FilePatchDiff] = []

        for diff in diffs {
            if let riskReason = classifyHighSignalReason(for: diff), worthALook.count < 4 {
                worthALook.append(
                    WatchChangedFileItem(
                        filePath: diff.filePath,
                        statusLetter: mapStatusLetter(diff.statusLetter),
                        summary: riskReason,
                        additions: diff.additions,
                        deletions: diff.deletions,
                        isWorthALook: true
                    )
                )
            } else {
                remainder.append(diff)
            }
        }

        // Only allow compact `Accept all` mode when `<= 5` files AND zero risk items were flagged.
        if totalFiles <= compactThreshold && worthALook.isEmpty {
            let items = diffs.map { diff in
                WatchChangedFileItem(
                    filePath: diff.filePath,
                    statusLetter: mapStatusLetter(diff.statusLetter),
                    summary: inferSummary(for: diff),
                    additions: diff.additions,
                    deletions: diff.deletions,
                    isWorthALook: false
                )
            }
            return WatchChangesSnapshot(
                totalFiles: totalFiles,
                totalAdditions: totalAdditions,
                totalDeletions: totalDeletions,
                compactFiles: items,
                worthALookFiles: [],
                intentGroups: [],
                isGroupedMode: false
            )
        }

        // For large change sets (> 5 files) without explicit risk hits, surface the largest change under WORTH A LOOK.
        if worthALook.isEmpty, let largest = remainder.max(by: { ($0.additions + $0.deletions) < ($1.additions + $1.deletions) }) {
            worthALook.append(
                WatchChangedFileItem(
                    filePath: largest.filePath,
                    statusLetter: mapStatusLetter(largest.statusLetter),
                    summary: inferSummary(for: largest),
                    additions: largest.additions,
                    deletions: largest.deletions,
                    isWorthALook: true
                )
            )
            remainder.removeAll { $0.filePath == largest.filePath }
        }

        let groups = clusterMechanicalDiffs(remainder)
        return WatchChangesSnapshot(
            totalFiles: totalFiles,
            totalAdditions: totalAdditions,
            totalDeletions: totalDeletions,
            compactFiles: [],
            worthALookFiles: worthALook,
            intentGroups: groups,
            isGroupedMode: true
        )
    }

    private static func mapStatusLetter(_ letter: GitFileStatusLetter) -> WatchFileStatusLetter {
        switch letter {
        case .added, .untracked: return .added
        case .modified: return .modified
        case .deleted: return .deleted
        case .renamed: return .renamed
        }
    }

    private static func classifyHighSignalReason(for diff: FilePatchDiff) -> String? {
        let lowerPath = diff.filePath.lowercased()
        let baseName = (lowerPath as NSString).lastPathComponent

        if highSignalBasenames.contains(baseName) {
            if diff.deletions > diff.additions {
                return "Removes a dependency"
            }
            return "Dependency or build config"
        }

        if highSignalPathTokens.contains(where: { lowerPath.contains($0) }) {
            if lowerPath.contains("audit") || lowerPath.contains("log") {
                return "Log field names change"
            }
            if lowerPath.contains("auth") || lowerPath.contains("security") || lowerPath.contains("permission") {
                return "Auth or permission change"
            }
            if lowerPath.contains("migration") || lowerPath.contains("schema") {
                return "Schema or migration edit"
            }
            return "High-impact module change"
        }

        if diff.statusLetter == .deleted && diff.deletions >= 25 {
            return "Deletes \(diff.deletions) lines"
        }

        return nil
    }

    private static func inferSummary(for diff: FilePatchDiff) -> String {
        let cleanedHunk = diff.hunkHeader
            .replacingOccurrences(of: #"@@[^@]+@@"#, with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanedHunk.isEmpty && cleanedHunk.count >= 4 {
            return String(cleanedHunk.prefix(34))
        }
        switch diff.statusLetter {
        case .added, .untracked:
            return "New file (+\(diff.additions) lines)"
        case .deleted:
            return "Removed (-\(diff.deletions) lines)"
        case .renamed:
            return "Renamed & updated"
        case .modified:
            return "+\(diff.additions) -\(diff.deletions) lines updated"
        }
    }

    private static func clusterMechanicalDiffs(_ diffs: [FilePatchDiff]) -> [WatchFileIntentGroup] {
        var tests: [FilePatchDiff] = []
        var docs: [FilePatchDiff] = []
        var callSites: [FilePatchDiff] = []

        for diff in diffs {
            let lower = diff.filePath.lowercased()
            if lower.contains("test") || lower.contains("spec") {
                tests.append(diff)
            } else if lower.hasSuffix(".md") || lower.hasSuffix(".txt") || lower.contains("docs/") {
                docs.append(diff)
            } else {
                callSites.append(diff)
            }
        }

        var groups: [WatchFileIntentGroup] = []
        if !callSites.isEmpty {
            let dirs = distinctDirectoryCount(callSites)
            let dirText = dirs <= 1 ? "1 dir" : "\(dirs) dirs"
            groups.append(
                WatchFileIntentGroup(
                    id: "grp-callsites",
                    count: callSites.count,
                    title: "Call sites → updated",
                    subtitle: "Mechanical · \(dirText)",
                    filePaths: callSites.map(\.filePath)
                )
            )
        }
        if !tests.isEmpty {
            let dirs = distinctDirectoryCount(tests)
            let dirText = dirs <= 1 ? "1 dir" : "\(dirs) dirs"
            groups.append(
                WatchFileIntentGroup(
                    id: "grp-tests",
                    count: tests.count,
                    title: "Test suites",
                    subtitle: "Assertions · \(dirText)",
                    filePaths: tests.map(\.filePath)
                )
            )
        }
        if !docs.isEmpty {
            groups.append(
                WatchFileIntentGroup(
                    id: "grp-docs",
                    count: docs.count,
                    title: "Docs & specs",
                    subtitle: "Documentation",
                    filePaths: docs.map(\.filePath)
                )
            )
        }
        return groups
    }

    private static func distinctDirectoryCount(_ diffs: [FilePatchDiff]) -> Int {
        let dirs = Set(diffs.map { ($0.filePath as NSString).deletingLastPathComponent })
        return max(1, dirs.count)
    }
}

// MARK: - Watch Artifact Markdown Summarizer (`W04`)

/// Distills rich Markdown artifacts (`Walkthrough`, `Implementation Plan`) into title + `<= 3` concise numbered points
/// with inline monospace code and emerald performance metric spans plus a single primary action (`See changes` or `Proceed`).
public enum WatchArtifactSummarizer {
    public static func buildSummary(
        from artifact: ArtifactSnapshot,
        maxPoints: Int = WatchArtifactSummarySnapshot.maxKeyPoints
    ) -> WatchArtifactSummarySnapshot {
        let clampedMax = max(1, min(WatchArtifactSummarySnapshot.maxKeyPoints, maxPoints))
        let rawLines = artifact.content.components(separatedBy: .newlines)
        var headline = artifact.summary.trimmingCharacters(in: .whitespacesAndNewlines)
        var candidateBullets: [String] = []

        for raw in rawLines {
            let line = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !line.isEmpty else { continue }
            if line.hasPrefix("#") {
                let heading = line.drop(while: { $0 == "#" || $0 == " " })
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                if headline.isEmpty && !heading.isEmpty {
                    headline = heading
                }
                continue
            }
            if line.hasPrefix("- ") || line.hasPrefix("* ") {
                let item = String(line.dropFirst(2)).trimmingCharacters(in: .whitespacesAndNewlines)
                if !item.isEmpty {
                    candidateBullets.append(item)
                }
                continue
            }
            if let range = line.range(of: #"^\d+[\.\)]\s+"#, options: .regularExpression) {
                let item = String(line[range.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
                if !item.isEmpty {
                    candidateBullets.append(item)
                }
            }
        }

        if headline.isEmpty {
            headline = artifact.title.isEmpty ? "Summary" : artifact.title
        }

        if candidateBullets.isEmpty {
            let sentences = artifact.content
                .replacingOccurrences(of: "\n", with: " ")
                .split(separator: ".")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { $0.count >= 6 }
            candidateBullets = Array(sentences.prefix(clampedMax))
        }

        if candidateBullets.isEmpty && !artifact.summary.isEmpty {
            candidateBullets = [artifact.summary]
        }

        let points = candidateBullets.prefix(clampedMax).enumerated().map { idx, text in
            WatchArtifactPoint(
                index: idx + 1,
                spans: parseInlineSpans(from: text)
            )
        }

        let shortTitle: String = {
            switch artifact.kind {
            case .walkthrough: return "Walkthrough"
            case .implementationPlan: return "Plan"
            case .taskList: return "Tasks"
            default:
                return artifact.title.isEmpty ? "Artifact" : artifact.title
            }
        }()

        let primaryAction: WatchArtifactPrimaryAction = (artifact.kind == .implementationPlan || artifact.requestFeedback)
            ? .proceed
            : .seeChanges

        return WatchArtifactSummarySnapshot(
            id: artifact.id,
            title: shortTitle,
            headline: headline,
            artifactPath: artifact.artifactPath,
            points: points,
            primaryAction: primaryAction
        )
    }

    public static func parseInlineSpans(from rawText: String) -> [WatchStyledTextSpan] {
        let cleaned = rawText
            .replacingOccurrences(of: "**", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return [] }

        // First split by inline backticks (`code`).
        let parts = cleaned.components(separatedBy: "`")
        var spans: [WatchStyledTextSpan] = []

        for (idx, part) in parts.enumerated() {
            guard !part.isEmpty else { continue }
            if idx % 2 == 1 {
                spans.append(WatchStyledTextSpan(text: part, kind: .code))
            } else {
                spans.append(contentsOf: highlightMetrics(in: part))
            }
        }
        return spans.isEmpty ? [WatchStyledTextSpan(text: cleaned, kind: .plain)] : spans
    }

    private static func highlightMetrics(in segment: String) -> [WatchStyledTextSpan] {
        // Highlight compact numeric metrics like `3.8 ms`, `99.9%`, `12ms`, `0.4s`
        let pattern = #"\b\d+(?:\.\d+)?\s?(?:ms|s|%)\b"#
        guard let regex = try? NSRegularExpression(pattern: pattern, options: []) else {
            return [WatchStyledTextSpan(text: segment, kind: .plain)]
        }
        let ns = segment as NSString
        let matches = regex.matches(in: segment, range: NSRange(location: 0, length: ns.length))
        guard !matches.isEmpty else {
            return [WatchStyledTextSpan(text: segment, kind: .plain)]
        }

        var result: [WatchStyledTextSpan] = []
        var cursor = 0
        for match in matches {
            if match.range.location > cursor {
                let prefix = ns.substring(with: NSRange(location: cursor, length: match.range.location - cursor))
                result.append(WatchStyledTextSpan(text: prefix, kind: .plain))
            }
            let metric = ns.substring(with: match.range)
            result.append(WatchStyledTextSpan(text: metric, kind: .metricHighlight))
            cursor = match.range.location + match.range.length
        }
        if cursor < ns.length {
            result.append(WatchStyledTextSpan(text: ns.substring(from: cursor), kind: .plain))
        }
        return result
    }
}

// MARK: - Live Session Store -> Watch Snapshot Projector

/// Projects live `AntigravitySessionStore` state into a compact, Wire-ready `WatchCompanionSnapshot`.
@MainActor
public enum WatchCompanionProjector {
    public static func project(from store: AntigravitySessionStore, maxSessions: Int = 12) -> WatchCompanionSnapshot {
        // 1. Project Devices (`W02`)
        var devices: [WatchDeviceSnapshot] = []
        let localHosts = store.pairedLocalHosts
        let selectedScope = store.selectedHostScope

        for host in localHosts {
            let scope = AgentsHostFilterScope.localHost(id: host.instanceId, name: host.hostname)
            let online = store.isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname)
            let isSelected: Bool = {
                switch selectedScope {
                case .localHost(let id, let name):
                    return id == host.instanceId || name == host.hostname
                case .allHosts:
                    return host.instanceId == store.activeHost.instanceId
                case .antigravityCloud:
                    return false
                }
            }()
            let kind: WatchDeviceKind = host.hostname.lowercased().contains("imac")
                || host.hostname.lowercased().contains("studio")
                || host.hostname.lowercased().contains("mini")
                || host.hostname.lowercased().contains("desktop")
                ? .desktop
                : .laptop
            devices.append(
                WatchDeviceSnapshot(
                    id: host.instanceId,
                    name: host.hostname,
                    kind: kind,
                    isOnline: online,
                    runningCount: online ? store.runningCount(for: scope) : 0,
                    lastSeenLabel: online ? nil : "seen recently",
                    isSelected: isSelected
                )
            )
        }

        // Include Cloud runtime entry only when Cloud projects/sessions exist or a real/verified Cloud Relay backend is configured
        let hasActiveRelayOrVerification = store.hasPairedBackend
            || store.isLiveBackendConnected
            || store.isCloudOnline
            || store.isVerificationMode
        let cloudRunning = store.runningCount(for: .antigravityCloud)
        let hasCloudContext = cloudRunning > 0
            || store.summaries.contains(where: \.isCloud)
            || store.projects.contains(where: { $0.runtime == .cloud })
            || (store.activeHost.channel == .cloudRelay && hasActiveRelayOrVerification)
        if hasCloudContext {
            let cloudOnline = store.isDeviceNetworkReachable && (
                store.isVerificationMode
                    || (store.activeHost.channel == .cloudRelay
                        ? (store.isCloudOnline && !store.isCloudReauthRequired)
                        : store.isLiveBackendConnected)
            )
            let cloudSelected: Bool = {
                if case .antigravityCloud = selectedScope { return true }
                return false
            }()
            devices.append(
                WatchDeviceSnapshot(
                    id: "cloud",
                    name: "Cloud",
                    kind: .cloud,
                    isOnline: cloudOnline,
                    runningCount: cloudOnline ? cloudRunning : 0,
                    lastSeenLabel: cloudOnline ? nil : "offline",
                    isSelected: cloudSelected
                )
            )
        }

        if devices.isEmpty {
            if store.activeHost.instanceId != "unpaired" && hasActiveRelayOrVerification {
                devices.append(
                    WatchDeviceSnapshot(
                        id: store.activeHost.instanceId,
                        name: store.activeHost.hostname,
                        kind: .laptop,
                        isOnline: store.activeHost.isOnline,
                        runningCount: store.runningCount,
                        isSelected: true
                    )
                )
            } else {
                return .unpairedOnPhone
            }
        }

        let activeDevice = devices.first(where: \.isSelected) ?? devices[0]

        // 2. Project Sessions (`W01`, `W03`, `W04`, `W05`/`W06`, `W08`)
        let visibleSummaries = store.summaries
            .filter { !$0.isArchived && !store.isUnsentLocalNewConversation($0.cascadeId) }
            .sorted { lhs, rhs in
                let lp = statusPriority(lhs.status)
                let rp = statusPriority(rhs.status)
                if lp != rp { return lp < rp }
                return lhs.updatedAt > rhs.updatedAt
            }
            .prefix(maxSessions)

        var firstPendingApproval: WatchPendingApproval?
        var projectedSessions: [WatchSessionSnapshot] = []

        for summary in visibleSummaries {
            let steps = store.stepsByCascadeId[summary.cascadeId] ?? []
            let status = mapStatus(summary.status)
            let approval = extractPendingApproval(summary: summary, steps: steps)
            if firstPendingApproval == nil, let approval {
                firstPendingApproval = approval
            }

            let recentMessages = extractRecentMessages(from: steps, fallbackPreview: summary.lastMessagePreview)
            let artifactSummary: WatchArtifactSummarySnapshot? = {
                if summary.cascadeId == store.activeCascadeId,
                   let artifact = store.activeArtifacts.first(where: { $0.kind == .implementationPlan && $0.requestFeedback })
                    ?? store.activeArtifacts.first(where: { $0.kind == .walkthrough })
                    ?? store.activeArtifacts.first {
                    return WatchArtifactSummarizer.buildSummary(from: artifact)
                }
                return nil
            }()

            let changes: WatchChangesSnapshot? = {
                if summary.cascadeId == store.activeCascadeId, !store.activeTurnDiffs.isEmpty {
                    return WatchDiffTriageEngine.buildChangesSnapshot(from: store.activeTurnDiffs)
                }
                if summary.totalAdditions > 0 || summary.totalDeletions > 0 {
                    // Without full per-file risk triage, route to grouped/iPhone review rather than blind Accept all.
                    return WatchChangesSnapshot(
                        totalFiles: max(1, steps.filter { $0.type == .codeAction }.count),
                        totalAdditions: summary.totalAdditions,
                        totalDeletions: summary.totalDeletions,
                        compactFiles: [],
                        worthALookFiles: [],
                        intentGroups: [],
                        isGroupedMode: true
                    )
                }
                return nil
            }()

            let subtitle: String = {
                switch status {
                case .waitingApproval:
                    return summary.pendingInteractionTitle ?? "Approve command"
                case .running:
                    let prefix = summary.isCloud ? "Cloud · " : ""
                    return "\(prefix)\(max(1, summary.currentStepIndex)) of \(max(summary.currentStepIndex, summary.totalSteps))"
                case .done:
                    return "Done"
                case .error:
                    return "Needs attention"
                case .idle:
                    return summary.statusSubtitle.isEmpty ? "Ready" : summary.statusSubtitle
                }
            }()

            projectedSessions.append(
                WatchSessionSnapshot(
                    cascadeId: summary.cascadeId,
                    title: summary.title,
                    status: status,
                    isCloud: summary.isCloud,
                    currentStepIndex: summary.currentStepIndex,
                    totalSteps: summary.totalSteps,
                    statusSubtitle: subtitle,
                    additions: summary.totalAdditions,
                    deletions: summary.totalDeletions,
                    hasUnread: summary.isUnread,
                    hostName: summary.isCloud ? "Cloud" : (summary.originHostName ?? activeDevice.name),
                    recentMessages: recentMessages,
                    artifactSummary: artifactSummary,
                    changes: changes,
                    pendingApproval: approval
                )
            )
        }

        return WatchCompanionSnapshot(
            generatedAt: Date(),
            activeDeviceId: activeDevice.id,
            activeDeviceName: activeDevice.name,
            activeDeviceKind: activeDevice.kind,
            activeDeviceOnline: activeDevice.isOnline,
            devices: devices,
            sessions: projectedSessions,
            activeApproval: firstPendingApproval,
            preferredLanguageCode: store.appearancePreferences.language.rawValue
        )
    }

    private static func statusPriority(_ status: CortexStepStatus) -> Int {
        switch status {
        case .waiting, .blocked: return 0
        case .inProgress, .pending: return 1
        case .done: return 2
        case .error: return 3
        case .cancelled, .unspecified: return 4
        }
    }

    private static func mapStatus(_ status: CortexStepStatus) -> WatchSessionStatus {
        switch status {
        case .waiting, .blocked: return .waitingApproval
        case .inProgress, .pending: return .running
        case .done: return .done
        case .error: return .error
        case .cancelled, .unspecified: return .idle
        }
    }

    private static func extractPendingApproval(
        summary: CascadeSummary,
        steps: [CascadeStep]
    ) -> WatchPendingApproval? {
        guard summary.status == .waiting || summary.status == .blocked else { return nil }
        let waitingStep = steps.last(where: { $0.status == .waiting || $0.status == .blocked })
        let req = waitingStep?.effectiveRequestedInteraction
        let cmdCandidates: [String?] = [
            waitingStep?.runCommand?.proposedCommandLine,
            waitingStep?.runCommand?.commandLine,
            req?.permission.map { "\($0.action)(\($0.target))" },
            req?.filePermission?.absolutePathUri,
            req?.mcpToolName,
            req?.askQuestion?.question,
            req?.rawSummary,
            summary.pendingInteractionTitle
        ]
        let command = cmdCandidates.compactMap { $0 }.first(where: { !$0.isEmpty }) ?? "Approve pending action"
        let cwd = waitingStep?.runCommand?.cwd.trimmingCharacters(in: .whitespacesAndNewlines)
        let detail = req?.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines)
            ?? summary.pendingInteractionTitle?.trimmingCharacters(in: .whitespacesAndNewlines)
        return WatchPendingApproval(
            cascadeId: summary.cascadeId,
            cascadeTitle: summary.title,
            stepIndex: waitingStep?.stepIndex ?? max(1, summary.currentStepIndex),
            totalSteps: max(summary.totalSteps, waitingStep?.stepIndex ?? 1),
            promptTitle: "Run this command?",
            commandLine: command,
            relativeTimeLabel: summary.relativeTimeLabel.isEmpty ? "now" : summary.relativeTimeLabel,
            workingDirectory: (cwd?.isEmpty == false ? cwd : nil),
            detailSummary: (detail?.isEmpty == false ? detail : nil)
        )
    }

    private static func extractRecentMessages(
        from steps: [CascadeStep],
        fallbackPreview: String?
    ) -> [WatchChatBubbleItem] {
        let canonical = CascadeStep.canonicalizeSteps(steps)
        var bubbles: [WatchChatBubbleItem] = []
        for step in canonical {
            if step.type == .userInput,
               let text = step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines),
               !text.isEmpty {
                bubbles.append(
                    WatchChatBubbleItem(
                        id: "u-\(step.stepIndex)",
                        isUser: true,
                        isVoiceInput: false,
                        text: String(text.prefix(140))
                    )
                )
            } else if (step.type == .plannerResponse || step.type == .notifyUser),
                      let response = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines),
                      !response.isEmpty {
                let compact = response
                    .replacingOccurrences(of: "\n", with: " ")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                bubbles.append(
                    WatchChatBubbleItem(
                        id: "a-\(step.stepIndex)",
                        isUser: false,
                        isVoiceInput: false,
                        text: String(compact.prefix(180))
                    )
                )
            }
        }
        if bubbles.count > 8 {
            return Array(bubbles.suffix(8))
        }
        if bubbles.isEmpty, let preview = fallbackPreview?.trimmingCharacters(in: .whitespacesAndNewlines), !preview.isEmpty {
            bubbles.append(WatchChatBubbleItem(id: "preview", isUser: false, text: String(preview.prefix(160))))
        }
        return Array(bubbles.suffix(4))
    }
}
