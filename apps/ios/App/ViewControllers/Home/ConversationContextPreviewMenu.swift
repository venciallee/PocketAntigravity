import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// State `UE03_CONTEXT_MENU_PIN`: Long-Press Rich Context Preview Menu & Swipe Pin/Archive Shortcut.
/// Aligned with Antigravity Browser's sidebar conversation context menu (`Rename`, `Pin This Conversation`,
/// `Pin Entire Project`, `Mark Unread`, `Copy >`, `Stop`, `Archive`, `Delete`).
public struct ConversationContextPreviewMenu: View {
    @Bindable public var store: AntigravitySessionStore
    public var targetCascadeId: String
    public var onDismiss: (() -> Void)?

    @State private var isRenameAlertPresented: Bool = false
    @State private var renameDraftTitle: String = ""
    @State private var isDeleteAlertPresented: Bool = false
    @State private var swipeTargetPinned: Bool = false
    @State private var swipeTargetArchived: Bool = false

    public init(
        store: AntigravitySessionStore,
        targetCascadeId: String = "cas-flaky-settlement",
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.targetCascadeId = targetCascadeId
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    private var targetSummary: CascadeSummary? {
        store.summaries.first(where: { $0.cascadeId == targetCascadeId })
    }

    private var targetTitle: String {
        if let summary = targetSummary {
            return store.displayTitle(for: summary)
        }
        return "Fix flaky TestSettlementBatch"
    }

    private var targetProject: ProjectWorkspace? {
        guard let summary = targetSummary else {
            return store.projects.first(where: { $0.id == "ledger-svc" })
        }
        let summaryIsCloud = store.isSummaryCloudRuntime(summary)
        return store.projects.first(where: { proj in
            !proj.isNoProject
                && (proj.runtime == .cloud) == summaryIsCloud
                && (proj.id == summary.projectSlug || proj.name == summary.projectSlug)
        })
    }

    private var isPinned: Bool {
        targetSummary?.isPinned ?? false
    }

    private var isProjectPinned: Bool {
        guard let proj = targetProject else { return false }
        return store.isProjectPinned(proj.id)
    }

    private var isUnread: Bool {
        targetSummary?.isUnread ?? false
    }

    private var isArchived: Bool {
        targetSummary?.isArchived ?? false
    }

    private var isActive: Bool {
        guard let status = targetSummary?.status else { return false }
        return status == .inProgress || status == .pending || status == .waiting
    }

    private func copyText(_ value: String) {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        #if canImport(UIKit)
        UIPasteboard.general.string = trimmed
        #endif
    }

    public var body: some View {
        ZStack(alignment: .topLeading) {
            // Soft ambient blurred glow matching UE03 backdrop
            AntigravityTheme.canvasObsidian
                .ignoresSafeArea()
                .overlay(alignment: .topLeading) {
                    Ellipse()
                        .fill(AntigravityTheme.glassHairline)
                        .frame(width: 140, height: 42)
                        .blur(radius: 20)
                        .offset(x: 20, y: 58)
                }

            VStack(alignment: .leading, spacing: 12) {
                Spacer()
                    .frame(height: 36)

                richPreviewCard

                contextActionMenuCard

                swipeShortcutPreviewSection

                Spacer(minLength: 8)
            }
            .padding(.horizontal, 16)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .alert(lang.t("Rename Conversation", "重命名会话"), isPresented: $isRenameAlertPresented) {
            TextField(lang.t("Conversation name", "会话名称"), text: $renameDraftTitle)
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
            Button(lang.t("Save", "保存")) {
                let trimmed = renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty {
                    store.renameCascade(targetCascadeId, newTitle: trimmed)
                }
                onDismiss?()
            }
            .disabled(renameDraftTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .alert(lang.t("Delete Conversation?", "删除此会话？"), isPresented: $isDeleteAlertPresented) {
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
            Button(lang.t("Delete", "删除"), role: .destructive) {
                store.deleteCascade(targetCascadeId)
                onDismiss?()
            }
        } message: {
            Text(
                lang.t(
                    "\"\(targetTitle)\" will be permanently deleted.",
                    "“\(targetTitle)”将被永久删除，无法恢复。"
                )
            )
        }
    }

    // MARK: - 1. Rich Long-Press Preview Card

    private var richPreviewCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .center, spacing: 10) {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.statusWaiting.opacity(0.22))
                        .frame(width: 20, height: 20)
                    Circle()
                        .fill(AntigravityTheme.statusWaiting)
                        .frame(width: 9.5, height: 9.5)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(targetTitle)
                        .font(.system(size: 16.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Text("ledger-svc · Gemini 4 Neon · 8m")
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                }

                Spacer()
            }

            Text("The flake comes from a shared fake clock across parallel subtests in settlement_test.go. I wrote a plan to isolate it per test — review it before I change anything?")
                .font(.system(size: 15, weight: .regular))
                .lineSpacing(3.5)
                .foregroundStyle(AntigravityTheme.textBody)
                .fixedSize(horizontal: false, vertical: true)

            HStack(spacing: 10) {
                Button {
                    onDismiss?()
                } label: {
                    HStack(spacing: 7) {
                        Image(systemName: "doc.text")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textBody)
                        Text(lang.t("Implementation Plan", "实施计划"))
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.textPrimary)
                    }
                    .padding(.horizontal, 12)
                    .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    .background(
                        RoundedRectangle(cornerRadius: 11, style: .continuous)
                            .fill(AntigravityTheme.surfaceBadge)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 11, style: .continuous)
                            .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("chip-implementation-plan")

                Button {
                    onDismiss?()
                } label: {
                    Text(lang.t("Awaiting review", "等待审查"))
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.statusWaiting)
                        .padding(.horizontal, 14)
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(
                            RoundedRectangle(cornerRadius: 11, style: .continuous)
                                .fill(AntigravityTheme.surfaceAmberTint)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 11, style: .continuous)
                                .strokeBorder(AntigravityTheme.statusWaiting.opacity(0.24), lineWidth: 1)
                        )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("chip-awaiting-review")
            }
        }
        .padding(18)
        .background(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .accessibilityIdentifier("context-preview-card")
    }

    // MARK: - 2. Antigravity Browser-Aligned Context Menu

    private var contextActionMenuCard: some View {
        let hasNamedProject = targetProject != nil
        return VStack(spacing: 0) {
            menuRowButton(
                title: lang.t("Rename", "重命名"),
                symbol: "pencil",
                isHighlighted: false,
                isDestructive: false,
                accessibilityId: "menu-action-rename"
            ) {
                renameDraftTitle = targetTitle
                isRenameAlertPresented = true
            }

            Divider().overlay(AntigravityTheme.subtleDivider)

            menuRowButton(
                title: hasNamedProject
                    ? (isPinned ? lang.t("Unpin This Conversation", "取消置顶此会话") : lang.t("Pin This Conversation", "置顶此会话"))
                    : (isPinned ? lang.t("Unpin", "取消置顶") : lang.t("Pin", "置顶")),
                symbol: isPinned ? "pin.slash" : "pin",
                isHighlighted: true,
                isDestructive: false,
                accessibilityId: "menu-action-pin"
            ) {
                store.togglePinCascade(targetCascadeId)
            }

            if let proj = targetProject {
                Divider().overlay(AntigravityTheme.subtleDivider)

                menuRowButton(
                    title: isProjectPinned ? lang.t("Unpin Project", "取消置顶项目") : lang.t("Pin Entire Project", "置顶整个项目"),
                    symbol: isProjectPinned ? "pin.slash" : "pin",
                    isHighlighted: false,
                    isDestructive: false,
                    accessibilityId: "menu-action-pin-project"
                ) {
                    store.toggleProjectPinnedPersisted(proj.id)
                }
            }

            Divider().overlay(AntigravityTheme.subtleDivider)

            menuRowButton(
                title: isUnread ? lang.t("Mark Read", "标为已读") : lang.t("Mark Unread", "标为未读"),
                symbol: "circle.inset.filled",
                isHighlighted: false,
                isDestructive: false,
                accessibilityId: "menu-action-unread"
            ) {
                store.toggleUnreadCascade(targetCascadeId)
            }

            Rectangle()
                .fill(AntigravityTheme.surfaceElevated)
                .frame(height: 6)

            Menu {
                Button {
                    copyText(targetTitle)
                    onDismiss?()
                } label: {
                    Label(lang.t("Conversation Name", "会话名称"), systemImage: "text.quote")
                }
                Button {
                    copyText(targetCascadeId)
                    onDismiss?()
                } label: {
                    Label(lang.t("Conversation ID", "会话 ID"), systemImage: "number")
                }
                if let proj = targetProject {
                    Button {
                        copyText(proj.name)
                        onDismiss?()
                    } label: {
                        Label(lang.t("Project Name", "项目名称"), systemImage: "folder")
                    }
                }
            } label: {
                HStack {
                    Text(lang.t("Copy", "复制"))
                        .font(.system(size: 15.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textSecondary)
                }
                .padding(.horizontal, 16)
                .frame(minHeight: 42)
                .contentShape(Rectangle())
            }
            .accessibilityIdentifier("menu-action-copy")

            Rectangle()
                .fill(AntigravityTheme.surfaceElevated)
                .frame(height: 6)

            if isActive {
                menuRowButton(
                    title: lang.t("Stop", "停止"),
                    symbol: "stop.circle",
                    isHighlighted: false,
                    isDestructive: false,
                    accessibilityId: "menu-action-stop"
                ) {
                    store.stopCascadeStreaming(targetCascadeId)
                    onDismiss?()
                }

                Divider().overlay(AntigravityTheme.subtleDivider)
            }

            menuRowButton(
                title: isArchived ? lang.t("Unarchive", "取消归档") : lang.t("Archive", "归档"),
                symbol: isArchived ? "tray.and.arrow.up" : "archivebox",
                isHighlighted: false,
                isDestructive: false,
                accessibilityId: "menu-action-archive"
            ) {
                store.setCascadeArchived(targetCascadeId, isArchived: !isArchived)
                onDismiss?()
            }

            Divider().overlay(AntigravityTheme.subtleDivider)

            menuRowButton(
                title: lang.t("Delete", "删除"),
                symbol: "trash",
                isHighlighted: false,
                isDestructive: true,
                accessibilityId: "menu-action-delete"
            ) {
                isDeleteAlertPresented = true
            }
        }
        .frame(width: 268)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(AntigravityTheme.surfacePopover)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .shadow(color: AntigravityTheme.glassShadow, radius: 22, x: 0, y: 10)
    }

    private func menuRowButton(
        title: String,
        symbol: String,
        isHighlighted: Bool,
        isDestructive: Bool,
        accessibilityId: String,
        action: @escaping () -> Void
    ) -> some View {
        let fg = isDestructive ? AntigravityTheme.statusError : AntigravityTheme.textPrimary
        return Button(action: action) {
            HStack {
                Text(title)
                    .font(.system(size: 15.5, weight: .regular))
                    .foregroundStyle(fg)
                    .lineLimit(1)
                Spacer()
                Image(systemName: symbol)
                    .font(.system(size: 14.5, weight: .medium))
                    .foregroundStyle(fg)
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 42)
            .background(isHighlighted ? AntigravityTheme.textPrimary.opacity(0.06) : Color.clear)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(accessibilityId)
    }

    // MARK: - 3. Swipe Shortcut Row Preview

    private var swipeShortcutPreviewSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(lang.t("SWIPE SHORTCUT", "滑动快捷操作"))
                .font(.system(size: 11.5, weight: .semibold))
                .tracking(0.8)
                .foregroundStyle(AntigravityTheme.textMuted)

            HStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("Upgrade to Go 1.25")
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.textPrimary)
                        .lineLimit(1)
                    Text(swipeTargetArchived ? lang.t("Archived · 4h", "已归档 · 4小时前") : AppLocalizationFormatter.localizeRelativeTime("4h", language: lang))
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.textMuted)
                }
                .padding(.horizontal, 14)
                .frame(maxWidth: .infinity, minHeight: 66, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)

                Button {
                    swipeTargetPinned.toggle()
                } label: {
                    VStack(spacing: 4) {
                        Image(systemName: "pin")
                            .font(.system(size: 14.5, weight: .semibold))
                        Text(swipeTargetPinned ? lang.t("Pinned", "已置顶") : lang.t("Pin", "置顶"))
                            .font(.system(size: 13, weight: .bold))
                    }
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .frame(width: 78, height: 66)
                    .background(AntigravityTheme.accentPeriwinkle)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("swipe-action-pin")

                Button {
                    swipeTargetArchived.toggle()
                } label: {
                    VStack(spacing: 4) {
                        Image(systemName: "archivebox")
                            .font(.system(size: 14.5, weight: .medium))
                        Text(lang.t("Archive", "归档"))
                            .font(.system(size: 13, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.textPrimary)
                    .frame(width: 78, height: 66)
                    .background(AntigravityTheme.surfaceActiveTabSlot)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("swipe-action-archive")
            }
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
        }
        .padding(.top, 2)
    }
}
