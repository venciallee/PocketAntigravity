import Foundation
import SwiftUI
import AntigravityData

/// Extends `AntigravityData.ESDDVerifySceneCase` with ESDD state & claim metadata.
public extension ESDDVerifySceneCase {
    var stateId: String {
        rawValue
    }

    var claimId: String {
        switch self {
        case .agentsHome:         return "CLAIM-01"
        case .sidebarDrawer:      return "CLAIM-14"
        case .displayOptions:     return "CLAIM-02"
        case .contextMenuPin:     return "CLAIM-03"
        case .createProject:      return "CLAIM-05"
        case .automations:        return "CLAIM-06"
        case .automationDetail:   return "CLAIM-15"
        case .automationEdit:     return "CLAIM-15"
        case .chatAndComposer:    return "CLAIM-07"
        case .permissionsPreset:  return "CLAIM-16"
        case .addContext:         return "CLAIM-08"
        case .slashMenu:          return "CLAIM-17"
        case .modelAndMode:       return "CLAIM-09"
        case .structuredQuestion: return "CLAIM-10"
        case .planReview:         return "CLAIM-11"
        case .turnDiffReview:     return "CLAIM-12"
        case .liveActivitySpec:   return "CLAIM-13"
        case .rulesAndSkills:     return "CLAIM-18"
        case .settings:           return "CLAIM-19"
        }
    }
}

/// Resolves `pocketion://verify/<case>` (and legacy `pocketagy://` / `antigravity://` verify) deep links
/// and `--ui-verify` CLI arguments into deterministic offline scenes without requiring external network credentials.
public enum DebugSceneFactory {
    public static func resolveDeepLink(_ url: URL) -> ESDDVerifySceneCase? {
        guard let scheme = url.scheme?.lowercased(),
              (scheme == "pocketion" || scheme == "pocketagy" || scheme == "antigravity"),
              url.host?.lowercased() == "verify" else {
            return nil
        }
        let slug = url.lastPathComponent
        return resolveIdentifier(slug)
    }

    public static func launchVerifyCase(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> ESDDVerifySceneCase? {
        for (index, arg) in arguments.enumerated() {
            if arg == "--ui-verify", index + 1 < arguments.count {
                if let resolved = resolveIdentifier(arguments[index + 1]) {
                    return resolved
                }
            } else if arg.hasPrefix("--ui-verify=") {
                let value = String(arg.dropFirst("--ui-verify=".count))
                if let resolved = resolveIdentifier(value) {
                    return resolved
                }
            }
        }
        return nil
    }

    public static func resolveIdentifier(_ rawSlug: String) -> ESDDVerifySceneCase? {
        let trimmed = rawSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        if let exact = ESDDVerifySceneCase(rawValue: trimmed) {
            return exact
        }
        if let upper = ESDDVerifySceneCase(rawValue: trimmed.uppercased()) {
            return upper
        }

        switch trimmed.lowercased() {
        case "ue01", "agents-home", "workspace-home", "new-conversation":
            return .agentsHome
        case "ue01b", "sidebar-drawer", "drawer":
            return .sidebarDrawer
        case "ue02", "display-options":
            return .displayOptions
        case "ue03", "context-menu-pin", "context-menu":
            return .contextMenuPin
        case "ue05", "create-project", "new-project":
            return .createProject
        case "ue06", "automations":
            return .automations
        case "ue06b", "automation-detail":
            return .automationDetail
        case "ue06c", "automation-edit":
            return .automationEdit
        case "ue07", "chat-and-composer", "cascade-streaming":
            return .chatAndComposer
        case "ue07b", "permissions-preset", "preset":
            return .permissionsPreset
        case "ue08", "add-context":
            return .addContext
        case "ue08b", "slash-menu", "slash":
            return .slashMenu
        case "ue09", "model-and-mode", "model":
            return .modelAndMode
        case "ue10", "structured-question", "ask-question":
            return .structuredQuestion
        case "ue11", "plan-review", "artifact-plan":
            return .planReview
        case "ue12", "turn-diff-review", "turn-diff":
            return .turnDiffReview
        case "ue13", "live-activity-spec", "live-activity":
            return .liveActivitySpec
        case "ue14", "rules-and-skills", "customizations":
            return .rulesAndSkills
        case "ue15", "settings", "pairing-settings":
            return .settings
        default:
            return nil
        }
    }

    /// Detects `--ui-verify settings` (offline Settings tab capture for Light/Dark visual verification).
    public static func isVerifySettingsLaunch(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> Bool {
        for (index, arg) in arguments.enumerated() {
            if arg == "--ui-verify", index + 1 < arguments.count {
                let val = arguments[index + 1].trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if val == "settings" || val == "pairing-settings" {
                    return true
                }
            } else if arg.hasPrefix("--ui-verify=") {
                let val = String(arg.dropFirst("--ui-verify=".count)).trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if val == "settings" || val == "pairing-settings" {
                    return true
                }
            }
        }
        return false
    }

    /// Resolves optional `--ui-appearance dark|light|system` CLI argument or `ANTIGRAVITY_UI_APPEARANCE` env var.
    public static func launchAppearanceOverride(
        arguments: [String] = ProcessInfo.processInfo.arguments,
        environment: [String: String] = ProcessInfo.processInfo.environment
    ) -> AppAppearanceMode? {
        for (index, arg) in arguments.enumerated() {
            if arg == "--ui-appearance", index + 1 < arguments.count {
                if let parsed = parseAppearanceMode(arguments[index + 1]) {
                    return parsed
                }
            } else if arg.hasPrefix("--ui-appearance=") {
                let value = String(arg.dropFirst("--ui-appearance=".count))
                if let parsed = parseAppearanceMode(value) {
                    return parsed
                }
            }
        }
        if let envVal = environment["ANTIGRAVITY_UI_APPEARANCE"],
           let parsed = parseAppearanceMode(envVal) {
            return parsed
        }
        return nil
    }

    /// Resolves optional `?appearance=light|dark|system` query item on `antigravity://verify/<case>` deep links.
    public static func resolveDeepLinkAppearance(_ url: URL) -> AppAppearanceMode? {
        guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let item = components.queryItems?.first(where: { $0.name.lowercased() == "appearance" }),
              let raw = item.value else {
            return nil
        }
        return parseAppearanceMode(raw)
    }

    public static func parseAppearanceMode(_ raw: String) -> AppAppearanceMode? {
        switch raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "system", "auto":
            return .system
        case "dark":
            return .dark
        case "light":
            return .light
        default:
            return nil
        }
    }

    /// Resolves optional `--ui-showcase <case>` CLI argument for extra non-ESDD feature captures
    /// (Welcome, Connect to Remote Host, Global Search, Conversation Overview, Model Usage, Real Dynamic Island).
    public static func launchShowcaseCase(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> ShowcaseSceneCase? {
        for (index, arg) in arguments.enumerated() {
            if arg == "--ui-showcase", index + 1 < arguments.count {
                if let resolved = ShowcaseSceneCase.resolve(arguments[index + 1]) {
                    return resolved
                }
            } else if arg.hasPrefix("--ui-showcase=") {
                let value = String(arg.dropFirst("--ui-showcase=".count))
                if let resolved = ShowcaseSceneCase.resolve(value) {
                    return resolved
                }
            }
        }
        return nil
    }
}

/// App-local showcase routes for capturing newer or system-integrated screens outside the 19 core ESDD boards.
public enum ShowcaseSceneCase: String, CaseIterable, Sendable {
    case welcome = "UE00_WELCOME"
    case connectHost = "UE00B_CONNECT_HOST"
    case globalSearch = "UE01C_GLOBAL_SEARCH"
    case conversationOverview = "UE07C_CONVERSATION_OVERVIEW"
    case modelUsage = "UE09B_MODEL_USAGE"
    case liveActivityLive = "UE13B_LIVE_ACTIVITY_LIVE"

    public static func resolve(_ raw: String) -> ShowcaseSceneCase? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if let exact = ShowcaseSceneCase(rawValue: trimmed) ?? ShowcaseSceneCase(rawValue: trimmed.uppercased()) {
            return exact
        }
        switch trimmed.lowercased() {
        case "ue00", "welcome":
            return .welcome
        case "ue00b", "connect-host", "connect":
            return .connectHost
        case "ue01c", "global-search", "search":
            return .globalSearch
        case "ue07c", "conversation-overview", "overview":
            return .conversationOverview
        case "ue09b", "model-usage", "usage":
            return .modelUsage
        case "ue13b", "live-activity-live", "dynamic-island":
            return .liveActivityLive
        default:
            return nil
        }
    }
}
