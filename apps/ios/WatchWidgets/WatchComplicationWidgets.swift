import SwiftUI
import AntigravityData
#if canImport(WidgetKit)
import WidgetKit

// MARK: - Shared Timeline Entry

public struct WatchComplicationEntry: TimelineEntry {
    public let date: Date
    public let snapshot: WatchCompanionSnapshot?

    public init(date: Date, snapshot: WatchCompanionSnapshot?) {
        self.date = date
        self.snapshot = snapshot
    }

    public var pendingApproval: WatchPendingApproval? {
        snapshot?.activeApproval
            ?? snapshot?.sessions.first(where: { $0.status == .waitingApproval })?.pendingApproval
    }

    public var runningSessions: [WatchSessionSnapshot] {
        snapshot?.sessions.filter { $0.status == .running } ?? []
    }

    public var waitingCount: Int {
        snapshot?.sessions.filter { $0.status == .waitingApproval }.count
            ?? (pendingApproval != nil ? 1 : 0)
    }

    public var primaryDeepLink: URL {
        if let approval = pendingApproval {
            return WatchDeepLinkRoute.approval(cascadeId: approval.cascadeId).url
        }
        if let running = runningSessions.first {
            return WatchDeepLinkRoute.session(cascadeId: running.cascadeId).url
        }
        return WatchDeepLinkRoute.home.url
    }
}

public struct WatchComplicationProvider: TimelineProvider {
    public init() {}

    public func placeholder(in context: Context) -> WatchComplicationEntry {
        WatchComplicationEntry(
            date: Date(),
            snapshot: WatchVerificationFixtures.makeSnapshot(for: .sessions)
        )
    }

    public func getSnapshot(in context: Context, completion: @escaping (WatchComplicationEntry) -> Void) {
        let snap = context.isPreview
            ? WatchVerificationFixtures.makeSnapshot(for: .sessions)
            : (WatchComplicationSnapshotStore.load() ?? WatchVerificationFixtures.makeSnapshot(for: .sessions))
        completion(WatchComplicationEntry(date: Date(), snapshot: snap))
    }

    public func getTimeline(in context: Context, completion: @escaping (Timeline<WatchComplicationEntry>) -> Void) {
        let now = Date()
        let entry = WatchComplicationEntry(
            date: now,
            snapshot: WatchComplicationSnapshotStore.load()
        )
        let nextRefresh = Calendar.current.date(byAdding: .minute, value: 15, to: now) ?? now.addingTimeInterval(900)
        completion(Timeline(entries: [entry], policy: .after(nextRefresh)))
    }
}

// MARK: - 1. One-Tap Voice Task Complication (Watch Face -> Direct Launch-to-Listen W07)

public struct PocketAGYVoiceComplication: Widget {
    public static let kind = "dev.antigravity.watch.voice"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: WatchComplicationProvider()) { _ in
            VoiceComplicationView()
                .widgetURL(WatchDeepLinkRoute.newVoiceTask.url)
                .containerBackground(.clear, for: .widget)
        }
        .configurationDisplayName("Ask Pocket AGY")
        .description("Start a voice task on Apple Watch with a single tap.")
        .supportedFamilies([.accessoryCircular, .accessoryCorner, .accessoryInline])
    }
}

private struct VoiceComplicationView: View {
    @Environment(\.widgetFamily) private var family

    private static let periwinkle = Color(red: 0x8D / 255.0, green: 0xB8 / 255.0, blue: 0xFF / 255.0)
    private static let inkOnPeriwinkle = Color(red: 0x0A / 255.0, green: 0x1A / 255.0, blue: 0x33 / 255.0)

    var body: some View {
        switch family {
        case .accessoryCircular:
            ZStack {
                AccessoryWidgetBackground()
                Circle()
                    .fill(Self.periwinkle)
                    .padding(4)
                Image(systemName: "mic.fill")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(Self.inkOnPeriwinkle)
            }
            .widgetAccentable()
        case .accessoryCorner:
            Image(systemName: "mic.circle.fill")
                .font(.system(size: 24, weight: .semibold))
                .foregroundStyle(Self.periwinkle)
                .widgetAccentable()
                .widgetLabel {
                    Text("Ask AGY")
                }
        case .accessoryInline:
            Label("Ask Pocket AGY", systemImage: "mic.fill")
        default:
            Image(systemName: "mic.fill")
                .foregroundStyle(Self.periwinkle)
        }
    }
}

// MARK: - 2. Live Agent Status & Approval Complication / Smart Stack Card

public struct PocketAGYStatusComplication: Widget {
    public static let kind = "dev.antigravity.watch.status"

    public init() {}

    public var body: some WidgetConfiguration {
        StaticConfiguration(kind: Self.kind, provider: WatchComplicationProvider()) { entry in
            StatusComplicationView(entry: entry)
                .widgetURL(entry.primaryDeepLink)
                .containerBackground(.clear, for: .widget)
        }
        .configurationDisplayName("Agents Status")
        .description("Glance at running agents and jump straight to pending approvals.")
        .supportedFamilies([.accessoryRectangular, .accessoryCircular, .accessoryInline])
    }
}

private struct StatusComplicationView: View {
    @Environment(\.widgetFamily) private var family
    let entry: WatchComplicationEntry

    private static let periwinkle = Color(red: 0x8D / 255.0, green: 0xB8 / 255.0, blue: 0xFF / 255.0)
    private static let amber = Color(red: 0xF2 / 255.0, green: 0xB8 / 255.0, blue: 0x66 / 255.0)
    private static let emerald = Color(red: 0x6F / 255.0, green: 0xD8 / 255.0, blue: 0xA6 / 255.0)

    var body: some View {
        switch family {
        case .accessoryRectangular:
            rectangularBody
        case .accessoryCircular:
            circularBody
        case .accessoryInline:
            inlineBody
        default:
            rectangularBody
        }
    }

    @ViewBuilder
    private var rectangularBody: some View {
        if let approval = entry.pendingApproval {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    Circle()
                        .fill(Self.amber)
                        .frame(width: 7, height: 7)
                    Text("APPROVE")
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(Self.amber)
                    Spacer(minLength: 2)
                    Image(systemName: "hand.tap")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(Self.amber)
                }
                Text(approval.cascadeTitle)
                    .font(.system(size: 13.5, weight: .bold))
                    .lineLimit(1)
                Text(approval.commandLine)
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else if let running = entry.runningSessions.first {
            let count = entry.runningSessions.count
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    Circle()
                        .fill(Self.periwinkle)
                        .frame(width: 7, height: 7)
                    Text(count == 1 ? "1 RUNNING" : "\(count) RUNNING")
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(Self.periwinkle)
                    Spacer(minLength: 2)
                }
                Text(running.title)
                    .font(.system(size: 13.5, weight: .bold))
                    .lineLimit(1)
                Text(running.statusSubtitle.isEmpty ? "Running" : running.statusSubtitle)
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            let hostName = entry.snapshot?.activeDeviceName ?? "Pocket AGY"
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    Circle()
                        .fill(Self.emerald)
                        .frame(width: 7, height: 7)
                    Text("AGENTS")
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(Self.emerald)
                    Spacer(minLength: 2)
                }
                Text(hostName)
                    .font(.system(size: 13.5, weight: .bold))
                    .lineLimit(1)
                Text("Ready · Tap to open")
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    @ViewBuilder
    private var circularBody: some View {
        ZStack {
            AccessoryWidgetBackground()
            if entry.waitingCount > 0 {
                VStack(spacing: 1) {
                    Image(systemName: "hand.tap.fill")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(Self.amber)
                    Text("\(entry.waitingCount)")
                        .font(.system(size: 13, weight: .bold, design: .rounded))
                        .foregroundStyle(Self.amber)
                }
            } else if !entry.runningSessions.isEmpty {
                VStack(spacing: 1) {
                    Image(systemName: "sparkles")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundStyle(Self.periwinkle)
                    Text("\(entry.runningSessions.count)")
                        .font(.system(size: 13, weight: .bold, design: .rounded))
                        .foregroundStyle(Self.periwinkle)
                }
            } else {
                Image(systemName: "checkmark.circle.fill")
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(Self.emerald)
            }
        }
        .widgetAccentable()
    }

    @ViewBuilder
    private var inlineBody: some View {
        if let approval = entry.pendingApproval {
            Label("Approve: \(approval.cascadeTitle)", systemImage: "hand.tap.fill")
        } else if !entry.runningSessions.isEmpty {
            let count = entry.runningSessions.count
            Label(count == 1 ? "1 agent running" : "\(count) agents running", systemImage: "sparkles")
        } else {
            Label("Pocket AGY Ready", systemImage: "checkmark.circle")
        }
    }
}
#endif
