import SwiftUI
import AntigravityData
#if canImport(WidgetKit)
import WidgetKit

// MARK: - Shared Timeline Entry

public struct WatchComplicationEntry: TimelineEntry {
    public static let staleThresholdSeconds: TimeInterval = 600

    public let date: Date
    public let snapshot: WatchCompanionSnapshot?
    public let isPreview: Bool

    public init(date: Date, snapshot: WatchCompanionSnapshot?, isPreview: Bool = false) {
        self.date = date
        self.snapshot = snapshot
        self.isPreview = isPreview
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

    public var staleTaskCount: Int {
        max(1, waitingCount + runningSessions.count)
    }

    /// True when cached active progress (`running` or `waitingApproval`) has not received a fresh
    /// phone sync within `staleThresholdSeconds`, preventing outdated complications from pretending
    /// an agent is still live hours later.
    public var isStale: Bool {
        guard !isPreview, let snapshot else { return false }
        guard waitingCount > 0 || !runningSessions.isEmpty else { return false }
        // Ignore the deterministic verification fixture epoch (1_760_000_000).
        if abs(snapshot.generatedAt.timeIntervalSince1970 - 1_760_000_000) < 1.0 {
            return false
        }
        return date.timeIntervalSince(snapshot.generatedAt) >= Self.staleThresholdSeconds
    }

    public var primaryDeepLink: URL {
        if isStale {
            return WatchDeepLinkRoute.home.url
        }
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
            snapshot: WatchVerificationFixtures.makeSnapshot(for: .sessions),
            isPreview: true
        )
    }

    public func getSnapshot(in context: Context, completion: @escaping (WatchComplicationEntry) -> Void) {
        let snap = context.isPreview
            ? WatchVerificationFixtures.makeSnapshot(for: .sessions)
            : (WatchComplicationSnapshotStore.load() ?? WatchVerificationFixtures.makeSnapshot(for: .sessions))
        completion(WatchComplicationEntry(date: Date(), snapshot: snap, isPreview: context.isPreview))
    }

    public func getTimeline(in context: Context, completion: @escaping (Timeline<WatchComplicationEntry>) -> Void) {
        let now = Date()
        let snapshot = WatchComplicationSnapshotStore.load()
        let entry = WatchComplicationEntry(
            date: now,
            snapshot: snapshot,
            isPreview: false
        )
        // Schedule a stale transition entry right when an active snapshot crosses staleThresholdSeconds.
        var entries = [entry]
        if let snapshot, !entry.isStale, (entry.waitingCount > 0 || !entry.runningSessions.isEmpty) {
            let staleAt = snapshot.generatedAt.addingTimeInterval(WatchComplicationEntry.staleThresholdSeconds)
            if staleAt > now {
                entries.append(WatchComplicationEntry(date: staleAt, snapshot: snapshot, isPreview: false))
            }
        }
        let nextRefresh = Calendar.current.date(byAdding: .minute, value: 15, to: now) ?? now.addingTimeInterval(900)
        completion(Timeline(entries: entries, policy: .after(nextRefresh)))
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
    private static let staleMuted = Color(red: 0x94 / 255.0, green: 0xA3 / 255.0, blue: 0xB8 / 255.0)

    private var isZh: Bool {
        SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: entry.snapshot?.preferredLanguageCode)
    }

    private func t(_ en: String, _ zh: String) -> String {
        isZh ? zh : en
    }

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
        if entry.isStale {
            let hostName = entry.snapshot?.activeDeviceName ?? "Pocket AGY"
            let staleCount = entry.staleTaskCount
            let staleHeader = staleCount == 1
                ? t("1 TASK", "1 任务")
                : t("\(staleCount) TASKS", "\(staleCount) 任务")
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    AntigravityBrandMonochromeMark(tint: Self.staleMuted, size: 11)
                    Text(staleHeader)
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(Self.staleMuted)
                    Spacer(minLength: 2)
                }
                Text(hostName)
                    .font(.system(size: 13.5, weight: .bold))
                    .lineLimit(1)
                Text(t("Not live · Tap to check", "未实时同步 · 点击查看"))
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else if let approval = entry.pendingApproval {
            let waitingHeader = entry.waitingCount > 1
                ? t("\(entry.waitingCount) APPROVE", "待确认 \(entry.waitingCount)")
                : t("APPROVE", "待确认")
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    Circle()
                        .fill(Self.amber)
                        .frame(width: 7, height: 7)
                    Text(waitingHeader)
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
                    AntigravityBrandMonochromeMark(tint: Self.periwinkle, size: 11)
                    Text(count == 1 ? t("1 RUNNING", "进行中 1") : t("\(count) RUNNING", "进行中 \(count)"))
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(Self.periwinkle)
                    Spacer(minLength: 2)
                }
                Text(running.title)
                    .font(.system(size: 13.5, weight: .bold))
                    .lineLimit(1)
                Text(running.statusSubtitle.isEmpty ? t("Running", "执行中") : running.statusSubtitle)
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            let hostName = entry.snapshot?.activeDeviceName ?? "Pocket AGY"
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    AntigravityBrandMonochromeMark(tint: Self.emerald, size: 11)
                    Text("AGENTS")
                        .font(.system(size: 10.5, weight: .bold))
                        .foregroundStyle(Self.emerald)
                    Spacer(minLength: 2)
                }
                Text(hostName)
                    .font(.system(size: 13.5, weight: .bold))
                    .lineLimit(1)
                Text(t("Ready · Tap to open", "就绪 · 点击打开"))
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
            if entry.isStale {
                AntigravityBrandMonochromeMark(tint: Self.staleMuted, size: 22)
            } else if entry.waitingCount > 0 {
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
                AntigravityBrandMonochromeMark(tint: Self.emerald, size: 22)
            }
        }
        .widgetAccentable()
    }

    @ViewBuilder
    private var inlineBody: some View {
        if entry.isStale {
            let staleCount = entry.staleTaskCount
            let label = staleCount == 1
                ? t("1 task · Tap to check", "1 任务 · 点击查看")
                : t("\(staleCount) tasks · Tap to check", "\(staleCount) 任务 · 点击查看")
            Label(label, systemImage: "terminal")
        } else if let approval = entry.pendingApproval {
            Label(t("Approve: \(approval.cascadeTitle)", "待确认: \(approval.cascadeTitle)"), systemImage: "hand.tap.fill")
        } else if !entry.runningSessions.isEmpty {
            let count = entry.runningSessions.count
            Label(
                count == 1 ? t("1 agent running", "1 项任务进行中") : t("\(count) agents running", "\(count) 项任务进行中"),
                systemImage: "sparkles"
            )
        } else {
            Label(t("Pocket AGY Ready", "Pocket AGY 就绪"), systemImage: "checkmark.circle")
        }
    }
}
#endif
