import SwiftUI
import AntigravityData

/// Native bottom sheet for inspecting and managing multiple queued follow-up messages.
/// Supports full multi-line reading, 1-tap Steer / Send promotion, restore-to-composer editing,
/// individual removal, and Clear All without crowding the mobile chat viewport.
public struct QueuedMessagesSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var cascadeId: String
    public var onEditItem: ((String) -> Void)?
    public var onDismiss: (() -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        store: AntigravitySessionStore,
        cascadeId: String,
        onEditItem: ((String) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.cascadeId = cascadeId
        self.onEditItem = onEditItem
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var items: [QueuedMessageItem] {
        guard !cascadeId.isEmpty else { return [] }
        return store.queuedMessages.filter { $0.cascadeId == cascadeId }
    }

    private var isStreaming: Bool { store.isCascadeStreaming }

    public var body: some View {
        VStack(spacing: 0) {
            // Sheet Header
            ZStack {
                Text(
                    items.count == 1
                        ? lang.t("Queued Message", "排队消息")
                        : lang.t("Queued (\(items.count))", "排队消息 (\(items.count))")
                )
                    .font(.system(size: 17.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)

                HStack {
                    if items.count >= 2 {
                        Button {
                            AntigravityHaptics.lightImpact()
                            let ids = items.map(\.id)
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                for id in ids {
                                    store.removeQueuedMessage(id: id)
                                }
                            }
                            onDismiss?()
                        } label: {
                            Text(lang.t("Clear All", "清空"))
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(AntigravityTheme.statusError)
                                .padding(.horizontal, 10)
                                .frame(minHeight: 34)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle())
                        .accessibilityLabel(lang.t("Clear all queued messages", "清空全部排队消息"))
                        .accessibilityIdentifier("btn-queued-clear-all")
                    }

                    Spacer()

                    AntigravityGlassCapsuleButton(
                        title: lang.t("Done", "完成"),
                        foregroundColor: AntigravityTheme.accentPeriwinkle,
                        accessibilityIdentifier: "btn-queued-sheet-done"
                    ) {
                        onDismiss?()
                    }
                }
            }
            .frame(height: 44)
            .padding(.horizontal, 16)
            .padding(.top, 16)
            .padding(.bottom, 6)

            Text(
                isStreaming
                    ? lang.t(
                        "Sent in order after the current turn, or tap Steer to inject at the next step.",
                        "当前轮结束后按顺序发送，或点击引导在下一步立即插入。"
                    )
                    : lang.t(
                        "Waiting to send in order. Tap Send to dispatch immediately or edit in composer.",
                        "等待按顺序发送。可点击立即发送，或回填到输入框编辑。"
                    )
            )
            .font(.system(size: 12.5))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 20)
            .padding(.bottom, 12)

            if items.isEmpty {
                VStack(spacing: 8) {
                    Image(systemName: "checkmark.circle")
                        .font(.system(size: 28, weight: .light))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    Text(lang.t("No queued messages", "暂无排队消息"))
                        .font(.system(size: 14.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.bottom, 32)
            } else {
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(spacing: 10) {
                        ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                            queuedItemCard(item: item, index: index)
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 2)
                    .padding(.bottom, 24)
                }
                .scrollBounceBehavior(.basedOnSize)
                .antigravitySoftVerticalScrollEdges()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("queued-messages-sheet")
        .onChange(of: items.isEmpty) { _, isEmpty in
            if isEmpty {
                onDismiss?()
            }
        }
    }

    @ViewBuilder
    private func queuedItemCard(item: QueuedMessageItem, index: Int) -> some View {
        let previewBody: String = {
            let trimmed = item.text.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty { return trimmed }
            let count = item.attachments.count
            return count == 1
                ? lang.t("1 attachment", "1 个附件")
                : lang.t("\(count) attachments", "\(count) 个附件")
        }()

        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 6) {
                HStack(spacing: 4) {
                    Image(systemName: "clock.arrow.circlepath")
                        .font(.system(size: 11, weight: .semibold))
                    Text(
                        index == 0
                            ? lang.t("#1 · Next", "#1 · 下一条")
                            : "#\(index + 1)"
                    )
                    .font(.system(size: 11.5, weight: .semibold))
                    .monospacedDigit()
                }
                .foregroundStyle(index == 0 ? AntigravityTheme.statusWaiting : AntigravityTheme.inkSecondary)

                if !item.attachments.isEmpty {
                    HStack(spacing: 3) {
                        Image(systemName: "paperclip")
                            .font(.system(size: 10.5, weight: .medium))
                        Text("\(item.attachments.count)")
                            .font(.system(size: 11, weight: .medium))
                            .monospacedDigit()
                    }
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(AntigravityTheme.surfaceElevated, in: Capsule())
                }

                Spacer(minLength: 0)
            }

            Text(previewBody)
                .font(.system(size: 14.5))
                .foregroundStyle(AntigravityTheme.inkReading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
                .textSelection(.enabled)

            Divider()
                .overlay(AntigravityTheme.subtleDivider)

            HStack(spacing: 10) {
                Button {
                    AntigravityHaptics.selection()
                    onEditItem?(item.id)
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "pencil")
                            .font(.system(size: 11.5, weight: .semibold))
                        Text(lang.t("Edit", "编辑"))
                            .font(.system(size: 12.5, weight: .medium))
                    }
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(AntigravityTheme.surfaceElevated, in: Capsule())
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityLabel(lang.t("Edit queued message", "编辑排队消息"))
                .accessibilityIdentifier("btn-sheet-edit-queued-\(item.id)")

                Spacer(minLength: 4)

                Button {
                    AntigravityHaptics.lightImpact()
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        store.removeQueuedMessage(id: item.id)
                    }
                } label: {
                    Image(systemName: "trash")
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: 32, height: 32)
                        .background(AntigravityTheme.surfaceElevated, in: Circle())
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityLabel(lang.t("Remove queued message", "删除排队消息"))
                .accessibilityIdentifier("btn-sheet-remove-queued-\(item.id)")

                Button {
                    AntigravityHaptics.lightImpact()
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        store.steerOrSendQueuedMessage(id: item.id)
                    }
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: isStreaming ? "bolt.fill" : "arrow.up")
                            .font(.system(size: 11, weight: .bold))
                        Text(isStreaming ? lang.t("Steer", "引导") : lang.t("Send", "发送"))
                            .font(.system(size: 12.5, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(AntigravityTheme.accentPeriwinkle.opacity(0.16), in: Capsule())
                    .overlay(
                        Capsule()
                            .strokeBorder(AntigravityTheme.accentPeriwinkle.opacity(0.32), lineWidth: 0.75)
                    )
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityLabel(
                    isStreaming
                        ? lang.t("Steer agent with queued message", "用该消息立即引导代理")
                        : lang.t("Send queued message now", "立即发送该排队消息")
                )
                .accessibilityIdentifier("btn-sheet-steer-queued-\(item.id)")
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .antigravityGlassSheetCard(cornerRadius: 18)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet-queued-row-\(item.id)")
    }
}
