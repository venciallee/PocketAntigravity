import SwiftUI
import AntigravityData
#if canImport(LocalAuthentication)
import LocalAuthentication
#endif
#if canImport(UIKit)
import UIKit
#endif

// MARK: - UE07 Native Chat Stream Cards (`StepCellViews.swift`)

/// Concise relative-timestamp formatter matching Antigravity Remote Control (`just now`, `2m ago`, `1h ago`).
public enum ChatRelativeTimeFormatter: Sendable {
    public static func format(date: Date?, now: Date = Date(), language: AppLanguage) -> String? {
        guard let date, date.timeIntervalSince1970 > 1_000_000_000 else { return nil }
        let elapsedSeconds = max(0, Int(now.timeIntervalSince(date)))
        if elapsedSeconds < 60 {
            return language.t("just now", "刚刚")
        }
        let minutes = elapsedSeconds / 60
        if minutes < 60 {
            return language.t("\(minutes)m ago", "\(minutes)分钟前")
        }
        let hours = minutes / 60
        if hours < 24 {
            return language.t("\(hours)h ago", "\(hours)小时前")
        }
        let days = hours / 24
        if days < 30 {
            return language.t("\(days)d ago", "\(days)天前")
        }
        return date.formatted(.dateTime.month(.abbreviated).day())
    }
}

/// Renders relative timestamps without creating a per-row `TimelineView` timer for historical
/// messages (>= 1 hour old) so scrolling long conversations never mounts dozens of live timers.
private struct RelativeTimeLabelView: View {
    let date: Date
    let isAnimated: Bool
    let fontSize: CGFloat
    let lang: AppLanguage

    var body: some View {
        let shouldTick = isAnimated && Date().timeIntervalSince(date) < 3600
        if shouldTick {
            TimelineView(.periodic(from: .now, by: 60.0)) { context in
                if let label = ChatRelativeTimeFormatter.format(date: date, now: context.date, language: lang) {
                    Text(label)
                        .font(.system(size: fontSize, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
        } else if let label = ChatRelativeTimeFormatter.format(date: date, language: lang) {
            Text(label)
                .font(.system(size: fontSize, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
        }
    }
}

/// Previous user prompt bubble with context chips `[@transfers.go]` `[Skill · go-testing]`
/// and Antigravity Remote Control–aligned metadata/action footer (`just now  ⧉  ↩`).
public struct UserPromptContextBubbleView: View {
    public let promptText: String?
    public let contextChips: [String]
    public let attachedMedia: [StepMediaAttachment]
    public let store: AntigravitySessionStore?
    public let isQueuedInOutbox: Bool
    public let deliveryStrategy: MessageDeliveryStrategy
    public let isTargetHostOnline: Bool?
    public let createdAt: Date?
    public let stepIndex: Int?
    public let showFooterActions: Bool
    public let isAnimatedRelativeTime: Bool
    public let isRevertEligible: Bool
    public let onRequestRevert: (() -> Void)?
    public let failedSendError: String?
    public let failedSendAttemptCount: Int
    public let retryingStatus: KmpOutboxRetryInfo?
    public let onRetryFailedSend: (() -> Void)?
    public let onDismissFailedSend: (() -> Void)?
    @Environment(\.appLanguage) private var lang
    @Environment(\.antigravityInspectArtifact) private var parentInspectArtifact
    @Environment(\.antigravityOpenImagePreview) private var parentOpenImagePreview
    @State private var didCopyPrompt: Bool = false
    @State private var isConfirmingRevert: Bool = false
    @State private var imagePreviewPresentation: ImagePreviewPresentation? = nil
    @State private var attachedArtifactURI: String? = nil

    public init(
        promptText: String? = nil,
        contextChips: [String] = ["@transfers.go", "Skill · go-testing"],
        attachedMedia: [StepMediaAttachment] = [],
        store: AntigravitySessionStore? = nil,
        isQueuedInOutbox: Bool = false,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        isTargetHostOnline: Bool? = nil,
        createdAt: Date? = nil,
        stepIndex: Int? = nil,
        showFooterActions: Bool = false,
        isAnimatedRelativeTime: Bool = true,
        isRevertEligible: Bool = true,
        onRequestRevert: (() -> Void)? = nil,
        failedSendError: String? = nil,
        failedSendAttemptCount: Int = 0,
        retryingStatus: KmpOutboxRetryInfo? = nil,
        onRetryFailedSend: (() -> Void)? = nil,
        onDismissFailedSend: (() -> Void)? = nil
    ) {
        self.promptText = promptText
        self.contextChips = contextChips
        self.attachedMedia = attachedMedia
        self.store = store
        self.isQueuedInOutbox = isQueuedInOutbox
        self.deliveryStrategy = deliveryStrategy
        self.isTargetHostOnline = isTargetHostOnline
        self.createdAt = createdAt
        self.stepIndex = stepIndex
        self.showFooterActions = showFooterActions
        self.isAnimatedRelativeTime = isAnimatedRelativeTime
        self.isRevertEligible = isRevertEligible
        self.onRequestRevert = onRequestRevert
        self.failedSendError = failedSendError
        self.failedSendAttemptCount = failedSendAttemptCount
        self.retryingStatus = retryingStatus
        self.onRetryFailedSend = onRetryFailedSend
        self.onDismissFailedSend = onDismissFailedSend
    }

    private var isFailedSend: Bool {
        failedSendError != nil
    }

    private var copyablePromptText: String {
        promptText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    private func queuedRetryStatusLabel(canSendNow: Bool) -> String {
        if let retry = retryingStatus, retry.maxAttempts > 0 {
            if retry.isRetryingNow {
                let currentAttempt = min(retry.attemptCount + 1, retry.maxAttempts)
                return lang.t(
                    "Retrying (\(currentAttempt)/\(retry.maxAttempts))…",
                    "正在重试 (\(currentAttempt)/\(retry.maxAttempts))…"
                )
            }
            if retry.attemptCount > 0 {
                return lang.t(
                    "Retrying (\(retry.attemptCount)/\(retry.maxAttempts)) · Waiting…",
                    "已重试 \(retry.attemptCount)/\(retry.maxAttempts) · 等待重连…"
                )
            }
        }
        return canSendNow
            ? lang.t("Queued · Retrying…", "已排队 · 正在重发…")
            : lang.t("Queued · Waiting for connection", "已排队 · 等待重连")
    }

    private func openImagePreview(_ presentation: ImagePreviewPresentation) {
        if let parentOpenImagePreview {
            parentOpenImagePreview(presentation)
        } else {
            imagePreviewPresentation = presentation
        }
    }

    private func openArtifactURI(_ uri: String) {
        if let parentInspectArtifact {
            parentInspectArtifact(uri)
        } else {
            attachedArtifactURI = uri
        }
    }

    public var body: some View {
        let base = bubbleContent
        if onRequestRevert != nil && parentOpenImagePreview != nil && parentInspectArtifact != nil {
            // Fast path inside `CascadeChatViewController`: all modals are hoisted to one root host
            // so scrolling through dozens of user bubbles registers zero per-cell presentation anchors.
            base
        } else {
            base
                .alert(
                    lang.t("Revert conversation to this message?", "回退对话到此消息？"),
                    isPresented: $isConfirmingRevert
                ) {
                    Button(lang.t("Cancel", "取消"), role: .cancel) {}
                    Button(lang.t("Revert", "回退"), role: .destructive) {
                        if let stepIndex {
                            store?.revertConversationToStep(
                                stepIndex - 1,
                                conversationOnly: false,
                                restoredDraftText: promptText
                            )
                        }
                    }
                } message: {
                    Text(lang.t(
                        "This message and subsequent steps will be removed, and its text will return to the composer.",
                        "此消息及之后的步骤将被移除，原消息会回填到输入框以便重新编辑。"
                    ))
                }
                .background {
                    // Isolate fullScreenCover/image-preview modal host onto a dedicated sibling anchor
                    // so SwiftUI never stacks two presentation hosts on the same view (CLI-IOS-008).
                    #if os(iOS)
                    Color.clear
                        .frame(width: 0, height: 0)
                        .fullScreenCover(item: $imagePreviewPresentation) { presentation in
                            FullScreenImagePreviewSheet(
                                items: presentation.items,
                                initialIndex: presentation.initialIndex,
                                store: store
                            )
                        }
                    #else
                    Color.clear
                        .frame(width: 0, height: 0)
                        .sheet(item: $imagePreviewPresentation) { presentation in
                            FullScreenImagePreviewSheet(
                                items: presentation.items,
                                initialIndex: presentation.initialIndex,
                                store: store
                            )
                        }
                    #endif
                }
                .sheet(
                    isPresented: Binding(
                        get: { attachedArtifactURI != nil },
                        set: { if !$0 { attachedArtifactURI = nil } }
                    )
                ) {
                    if let uri = attachedArtifactURI {
                        RemoteArtifactPreviewSheet(uri: uri, store: store)
                    }
                }
        }
    }

    private var bubbleContent: some View {
        HStack {
            Spacer(minLength: isFailedSend ? 16 : 48)
            VStack(alignment: .trailing, spacing: 6) {
                HStack(alignment: .center, spacing: 6) {
                    if isFailedSend {
                        Button {
                            onRetryFailedSend?()
                        } label: {
                            ZStack {
                                Circle()
                                    .fill(AntigravityTheme.statusError)
                                    .frame(width: 24, height: 24)
                                Image(systemName: "exclamationmark")
                                    .font(.system(size: 12, weight: .bold))
                                    .foregroundStyle(.white)
                            }
                            .frame(width: 40, height: 40)
                            .contentShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Retry sending message", "重试发送消息"))
                        .accessibilityIdentifier("btn-user-failed-exclamation")
                    }

                    VStack(alignment: .leading, spacing: 7) {
                        let imageMedia = attachedMedia.filter(\.isImage)
                        let nonImageMedia = attachedMedia.filter { !$0.isImage && $0.uri?.isEmpty == false }
                        let handledMediaLabelsLower = Set((imageMedia + nonImageMedia).map { $0.label.lowercased() })
                        let remainingContextChips = contextChips.filter { !handledMediaLabelsLower.contains($0.lowercased()) }

                        if !imageMedia.isEmpty {
                            if imageMedia.count == 1, let only = imageMedia.first {
                                StepMediaThumbnailView(
                                    media: only,
                                    store: store,
                                    width: 210,
                                    height: 150,
                                    cornerRadius: 14
                                ) {
                                    openImagePreview(
                                        ImagePreviewPresentation(
                                            items: imageMedia.map(ImagePreviewItem.fromStepMedia),
                                            initialIndex: 0
                                        )
                                    )
                                }
                            } else {
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 8) {
                                        ForEach(Array(imageMedia.enumerated()), id: \.element.id) { idx, media in
                                            StepMediaThumbnailView(
                                                media: media,
                                                store: store,
                                                width: 88,
                                                height: 88,
                                                cornerRadius: 12
                                            ) {
                                                openImagePreview(
                                                    ImagePreviewPresentation(
                                                        items: imageMedia.map(ImagePreviewItem.fromStepMedia),
                                                        initialIndex: idx
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if !nonImageMedia.isEmpty {
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 6) {
                                    ForEach(nonImageMedia) { media in
                                        Button {
                                            if let uri = media.uri, !uri.isEmpty {
                                                AntigravityHaptics.selection()
                                                openArtifactURI(uri)
                                            }
                                        } label: {
                                            let kind = MarkdownEmbedKind.detect(from: media.uri ?? media.label)
                                            HStack(spacing: 5) {
                                                Image(systemName: kind.semanticIcon.sfSymbolName)
                                                    .font(.system(size: 11, weight: .semibold))
                                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                                Text(media.label)
                                                    .font(.system(size: 12, weight: .medium))
                                                    .foregroundStyle(AntigravityTheme.inkLabel)
                                                    .lineLimit(1)
                                            }
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 5)
                                            .background(AntigravityTheme.surfacePopover)
                                            .clipShape(Capsule())
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                            }
                        }

                        if let promptText, !promptText.isEmpty {
                            AntigravityMarkdownView(markdown: promptText, variant: .userBubble, store: store)
                        }

                        if !remainingContextChips.isEmpty {
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 6) {
                                    ForEach(remainingContextChips, id: \.self) { chip in
                                        Text(chip)
                                            .font(.system(size: 12, weight: .medium, design: chip.hasPrefix("@") ? .monospaced : .default))
                                            .foregroundStyle(AntigravityTheme.inkLabel)
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 4)
                                            .background(AntigravityTheme.surfacePopover)
                                            .clipShape(Capsule())
                                    }
                                }
                            }
                        }

                        if isQueuedInOutbox && !isFailedSend {
                            let canSendNow = isTargetHostOnline ?? (store?.canReplayQueuedMessageNow() ?? false)
                            HStack(spacing: 8) {
                                HStack(spacing: 5) {
                                    if retryingStatus?.isRetryingNow == true {
                                        AntigravityThinSpinnerView(
                                            isAnimated: true,
                                            size: 11,
                                            lineWidth: 1.6,
                                            tint: AntigravityTheme.statusWaiting
                                        )
                                    } else {
                                        Image(systemName: "clock")
                                            .font(.system(size: 11, weight: .semibold))
                                    }
                                    Text(queuedRetryStatusLabel(canSendNow: canSendNow))
                                        .font(.system(size: 11.5, weight: .medium))
                                }
                                .foregroundStyle(AntigravityTheme.statusWaiting)

                                if canSendNow, let store {
                                    Button {
                                        Task { await store.replayPendingOutboxNow() }
                                    } label: {
                                        Text(lang.t("Send now", "立即发送"))
                                            .font(.system(size: 11.5, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityIdentifier("btn-user-queued-send-now")
                                }
                            }
                            .accessibilityIdentifier("step-user-queued-badge")
                        }
                    }
                    .padding(.horizontal, 15)
                    .padding(.vertical, 10)
                    .background(
                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                            .fill(AntigravityTheme.composerUserBubble)
                            .overlay(
                                RoundedRectangle(cornerRadius: 20, style: .continuous)
                                    .fill(isFailedSend ? AntigravityTheme.surfaceErrorCardTint : Color.clear)
                            )
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                            .stroke(
                                isFailedSend ? AntigravityTheme.borderErrorCard : AntigravityTheme.glassHairline,
                                lineWidth: isFailedSend ? 1.0 : 0.75
                            )
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                }

                if let failedReason = failedSendError {
                    failedSendActionRow(reason: failedReason)
                } else if showFooterActions && !isQueuedInOutbox {
                    userBubbleFooterRow
                }

                if deliveryStrategy == .nextInvocation && !isQueuedInOutbox && !isFailedSend {
                    HStack(spacing: 4) {
                        Image(systemName: "bolt.fill")
                            .font(.system(size: 10, weight: .bold))
                        Text(lang.t("Steered · Next step", "已引导 · 下一步生效"))
                            .font(.system(size: 11, weight: .medium))
                    }
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .accessibilityIdentifier("step-user-steered-badge")
                }
            }
        }
    }

    @ViewBuilder
    private func failedSendActionRow(reason: String) -> some View {
        let trimmedReason = reason.trimmingCharacters(in: .whitespacesAndNewlines)
        let retrySuffix: String = failedSendAttemptCount > 0
            ? lang.t(" (retried \(failedSendAttemptCount)×)", "（已重试 \(failedSendAttemptCount) 次）")
            : ""
        let summaryLabel: String = trimmedReason.isEmpty
            ? lang.t("Send failed\(retrySuffix)", "发送失败\(retrySuffix)")
            : lang.t("Send failed · \(trimmedReason)\(retrySuffix)", "发送失败 · \(trimmedReason)\(retrySuffix)")

        VStack(alignment: .trailing, spacing: 6) {
            Text(summaryLabel)
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(AntigravityTheme.statusError)
                .multilineTextAlignment(.trailing)
                .lineLimit(3)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("step-user-failed-reason")

            HStack(spacing: 10) {
                if let onDismissFailedSend {
                    Button {
                        onDismissFailedSend()
                    } label: {
                        Text(lang.t("Delete", "删除"))
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 10)
                            .frame(minHeight: 30)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-user-failed-dismiss")
                }

                if let onRetryFailedSend {
                    Button {
                        onRetryFailedSend()
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 11, weight: .semibold))
                            Text(lang.t("Retry", "重试发送"))
                                .font(.system(size: 12.5, weight: .semibold))
                        }
                        .foregroundStyle(.white)
                        .padding(.horizontal, 12)
                        .frame(minHeight: 30)
                        .background(Capsule().fill(AntigravityTheme.statusError))
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-user-failed-retry")
                }
            }
        }
        .padding(.trailing, 4)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("step-user-failed-actions")
    }

    @ViewBuilder
    private var userBubbleFooterRow: some View {
        let canCopy = !copyablePromptText.isEmpty
        let canRevert = isRevertEligible && !isQueuedInOutbox && (stepIndex != nil && (onRequestRevert != nil || store != nil))
        let hasTimestamp = createdAt.map { $0.timeIntervalSince1970 > 1_000_000_000 } ?? false
        if hasTimestamp || canCopy || canRevert {
            HStack(spacing: 10) {
                if let createdAt, hasTimestamp {
                    RelativeTimeLabelView(
                        date: createdAt,
                        isAnimated: isAnimatedRelativeTime,
                        fontSize: 12,
                        lang: lang
                    )
                }

                if canCopy {
                    Button {
                        MarkdownClipboardHelper.copyText(copyablePromptText)
                        didCopyPrompt = true
                        Task { @MainActor in
                            try? await Task.sleep(nanoseconds: 1_500_000_000)
                            didCopyPrompt = false
                        }
                    } label: {
                        Image(systemName: didCopyPrompt ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(didCopyPrompt ? AntigravityTheme.statusDone : AntigravityTheme.inkSecondary)
                            .frame(minWidth: 26, minHeight: 26)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(didCopyPrompt ? lang.t("Copied", "已复制") : lang.t("Copy message", "复制消息"))
                    .accessibilityIdentifier("btn-user-copy-\(stepIndex ?? 0)")
                }

                if canRevert {
                    Button {
                        if let onRequestRevert {
                            onRequestRevert()
                        } else {
                            isConfirmingRevert = true
                        }
                    } label: {
                        Image(systemName: "arrow.uturn.backward")
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(minWidth: 26, minHeight: 26)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Revert to this message", "回退到此消息"))
                    .accessibilityIdentifier("btn-user-revert-\(stepIndex ?? 0)")
                }
            }
            .padding(.trailing, 4)
        }
    }
}

/// Subtle left-aligned footer row beneath completed assistant replies (`⧉  ⑂  👍  👎  35m ago`),
/// aligned 1:1 with Antigravity Browser's `CascadeSystemMessageToolbar`.
private struct AssistantMessageFooterRow: View {
    let proseText: String
    let createdAt: Date?
    let stepIndex: Int
    let isAnimatedRelativeTime: Bool
    let selectedFeedback: MessageFeedbackKind?
    let onSelectFeedback: (MessageFeedbackKind) -> Void
    var forkTargets: [ForkConversationTarget] = []
    var isHistoricalFork: Bool = false
    var isForking: Bool = false
    var onFork: (ForkConversationTarget) -> Void = { _ in }
    @Environment(\.appLanguage) private var lang
    @State private var didCopy: Bool = false
    @State private var showFeedbackToast: Bool = false
    @State private var feedbackToastTask: Task<Void, Never>? = nil

    private func triggerHaptic() {
        #if canImport(UIKit)
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        #endif
    }

    private func forkTargetTitle(_ target: ForkConversationTarget) -> String {
        switch target {
        case .newWorktree:
            return lang.t("Fork in New Git Worktree", "在新的 Git Worktree 中分叉")
        case .newWorkspace:
            return lang.t("Fork in New Workspace", "在新的工作区中分叉")
        case .currentWorkspace, .unspecified:
            return lang.t("Fork in Current Folder", "在当前文件夹中分叉")
        }
    }

    private func forkTargetSubtitle(_ target: ForkConversationTarget) -> String {
        switch target {
        case .newWorktree:
            return lang.t(
                "Creates a git worktree of this repository, with a working copy of its own.",
                "为当前仓库创建新的 Git Worktree，拥有独立工作副本。"
            )
        case .newWorkspace:
            return isHistoricalFork
                ? lang.t(
                    "A copy of the workspace snapshot recorded at this step.",
                    "复制此步骤记录的工作区快照。"
                )
                : lang.t(
                    "A full copy of this workspace, uncommitted changes included.",
                    "完整复制当前工作区，包括未提交的改动。"
                )
        case .currentWorkspace, .unspecified:
            return isHistoricalFork
                ? lang.t(
                    "Rewinds the conversation only. Files in this folder stay as they are now.",
                    "仅分叉对话上下文到此步骤，当前文件夹的文件保持不变。"
                )
                : lang.t(
                    "Keeps working in this folder. Nothing is copied.",
                    "继续在当前文件夹工作，不复制文件。"
                )
        }
    }

    private func thumbForeground(for kind: MessageFeedbackKind) -> Color {
        guard let selectedFeedback else {
            return AntigravityTheme.inkSecondary
        }
        return selectedFeedback == kind
            ? AntigravityTheme.inkReading
            : AntigravityTheme.inkMuted.opacity(0.45)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Button {
                    MarkdownClipboardHelper.copyText(proseText)
                    didCopy = true
                    Task { @MainActor in
                        try? await Task.sleep(nanoseconds: 1_500_000_000)
                        didCopy = false
                    }
                } label: {
                    Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(didCopy ? AntigravityTheme.statusDone : AntigravityTheme.inkSecondary)
                        .frame(minWidth: 28, minHeight: 28)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy response", "复制回复"))
                .accessibilityIdentifier("btn-assistant-copy-\(stepIndex)")

                if !forkTargets.isEmpty {
                    if isForking {
                        ProgressView()
                            .controlSize(.mini)
                            .tint(AntigravityTheme.inkSecondary)
                            .frame(minWidth: 28, minHeight: 28)
                            .accessibilityLabel(lang.t("Creating Fork...", "正在分叉对话…"))
                            .accessibilityIdentifier("btn-assistant-fork-\(stepIndex)")
                    } else {
                        Menu {
                            ForEach(forkTargets, id: \.self) { target in
                                Button {
                                    triggerHaptic()
                                    onFork(target)
                                } label: {
                                    Text(forkTargetTitle(target))
                                    Text(forkTargetSubtitle(target))
                                    Image(systemName: target == .newWorktree ? "arrow.triangle.branch" : "folder")
                                }
                            }
                        } label: {
                            Image(systemName: "arrow.triangle.branch")
                                .font(.system(size: 13.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(minWidth: 28, minHeight: 28)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Fork Conversation", "分叉对话"))
                        .accessibilityIdentifier("btn-assistant-fork-\(stepIndex)")
                    }
                }

                Button {
                    triggerHaptic()
                    onSelectFeedback(.positive)
                } label: {
                    let isSelected = selectedFeedback == .positive
                    Image(systemName: isSelected ? "hand.thumbsup.fill" : "hand.thumbsup")
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(thumbForeground(for: .positive))
                        .frame(minWidth: 28, minHeight: 28)
                        .background(
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .fill(isSelected ? AntigravityTheme.surfaceCard : Color.clear)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .stroke(isSelected ? AntigravityTheme.glassHairline : Color.clear, lineWidth: 0.75)
                        )
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Good response", "赞"))
                .accessibilityValue(selectedFeedback == .positive ? "selected" : "unselected")
                .accessibilityAddTraits(selectedFeedback == .positive ? .isSelected : [])
                .accessibilityIdentifier("btn-assistant-thumbs-up-\(stepIndex)")

                Button {
                    triggerHaptic()
                    onSelectFeedback(.negative)
                } label: {
                    let isSelected = selectedFeedback == .negative
                    Image(systemName: isSelected ? "hand.thumbsdown.fill" : "hand.thumbsdown")
                        .font(.system(size: 13.5, weight: .regular))
                        .foregroundStyle(thumbForeground(for: .negative))
                        .frame(minWidth: 28, minHeight: 28)
                        .background(
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .fill(isSelected ? AntigravityTheme.surfaceCard : Color.clear)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .stroke(isSelected ? AntigravityTheme.glassHairline : Color.clear, lineWidth: 0.75)
                        )
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Bad response", "踩"))
                .accessibilityValue(selectedFeedback == .negative ? "selected" : "unselected")
                .accessibilityAddTraits(selectedFeedback == .negative ? .isSelected : [])
                .accessibilityIdentifier("btn-assistant-thumbs-down-\(stepIndex)")

                if let createdAt, createdAt.timeIntervalSince1970 > 1_000_000_000 {
                    RelativeTimeLabelView(
                        date: createdAt,
                        isAnimated: isAnimatedRelativeTime,
                        fontSize: 12.5,
                        lang: lang
                    )
                    .padding(.leading, 2)
                }

                Spacer(minLength: 0)
            }

            if showFeedbackToast {
                Text(lang.t("Thanks for your feedback!", "感谢您的反馈！"))
                    .font(.system(size: 12.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .stroke(AntigravityTheme.glassHairline, lineWidth: 0.75)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .accessibilityIdentifier("toast-assistant-feedback-\(stepIndex)")
                    .transition(.opacity)
            }
        }
        .padding(.top, 2)
        .onChange(of: selectedFeedback) { _, newValue in
            feedbackToastTask?.cancel()
            feedbackToastTask = nil
            if newValue != nil {
                withAnimation(.easeOut(duration: 0.16)) {
                    showFeedbackToast = true
                }
                feedbackToastTask = Task { @MainActor in
                    try? await Task.sleep(nanoseconds: 2_000_000_000)
                    guard !Task.isCancelled else { return }
                    withAnimation(.easeIn(duration: 0.16)) {
                        showFeedbackToast = false
                    }
                }
            } else {
                withAnimation(.easeIn(duration: 0.12)) {
                    showFeedbackToast = false
                }
            }
        }
        .onDisappear {
            feedbackToastTask?.cancel()
            feedbackToastTask = nil
        }
    }
}

/// Collapsible `👁 Thought for 14s ›` reasoning row (`row-thought-14s`) with live streaming timer & reasoning preview.
/// Defaults to collapsed during both streaming and completed states; users tap to expand or collapse.
public struct CollapsibleThoughtRowView: View {
    public let durationSeconds: Int
    public let reasoningSummary: String
    public let isStreaming: Bool
    public let startedAt: Date?
    public let store: AntigravitySessionStore?
    @Environment(\.appLanguage) private var lang
    @State private var isExpanded: Bool = false

    public init(
        durationSeconds: Int = 14,
        reasoningSummary: String = "Inspected internal/middleware router chain, verified token-bucket concurrency lock contention, and prepared vegeta load profile.",
        isStreaming: Bool = false,
        startedAt: Date? = nil,
        store: AntigravitySessionStore? = nil
    ) {
        self.durationSeconds = durationSeconds
        self.reasoningSummary = reasoningSummary
        self.isStreaming = isStreaming
        self.startedAt = startedAt
        self.store = store
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Button {
                withAnimation(.easeInOut(duration: 0.18)) {
                    isExpanded.toggle()
                }
            } label: {
                HStack(spacing: 8) {
                    if isStreaming {
                        AntigravityRunningArcIndicatorView(isAnimated: true)
                        TimelineView(.periodic(from: .now, by: 1.0)) { context in
                            let rawElapsed: Int? = {
                                if let startedAt, startedAt.timeIntervalSince1970 > 1_000_000_000 {
                                    let delta = Int(context.date.timeIntervalSince(startedAt))
                                    // Guard against stale/historical timestamps producing absurd timers (e.g. 5653s).
                                    if delta >= 0 && delta <= 1800 {
                                        return max(durationSeconds, max(1, delta))
                                    }
                                    return durationSeconds > 1 ? durationSeconds : nil
                                }
                                return durationSeconds > 1 ? durationSeconds : nil
                            }()
                            let label = rawElapsed.map { sec in
                                lang.t("Thinking · \(sec)s…", "思考中 · \(sec)秒…")
                            } ?? lang.t("Thinking…", "思考中…")
                            Text(label)
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                    } else {
                        Image(systemName: "eye")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(lang.t("Thought for \(durationSeconds)s", "思考了 \(durationSeconds) 秒"))
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    Image(systemName: isExpanded ? "chevron.down" : "chevron.right")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(isStreaming ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary)
                    Spacer()
                }
                .frame(minHeight: AntigravityTheme.minTouchTargetPt)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-thought-14s")

            if isExpanded {
                let trimmed = reasoningSummary.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty {
                    AntigravityMarkdownView(markdown: reasoningSummary, variant: .thought, store: store)
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceCard)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                } else if isStreaming {
                    Text(lang.t("Analyzing workspace context and planning next steps…", "正在分析工作区上下文并规划下一步…"))
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceCard)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
            }
        }
    }
}

/// Embedded **Implementation Plan** artifact card (`card-artifact-plan`), navigating to `.planReview`.
public struct EmbeddedImplementationPlanCardView: View {
    public let title: String
    public let statusSubtitle: String
    public let onTap: () -> Void

    public init(
        title: String = "Implementation Plan",
        statusSubtitle: String = "Approved · 2 comments addressed",
        onTap: @escaping () -> Void
    ) {
        self.title = title
        self.statusSubtitle = statusSubtitle
        self.onTap = onTap
    }

    public var body: some View {
        Button(action: onTap) {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(AntigravityTheme.accentPeriwinkle.opacity(0.14))
                        .frame(width: 38, height: 38)
                    Image(systemName: "doc.text")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text(statusSubtitle)
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }

                Spacer()

                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .frame(minHeight: 58)
            .background(AntigravityTheme.surfaceCard)
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("card-artifact-plan")
    }
}

/// **7-Segment Task Progress Card** (`card-task-progress-7seg`):
/// Renders exact UE07 showcase fixture when initialized with defaults, and renders real live
/// `TaskBoundaryPayload` (`taskName`, `taskStatus`, `taskSummary`, `checklist`) on live sessions.
public struct SevenSegmentTaskProgressCardView: View {
    public let completedCount: Int
    public let totalCount: Int
    public let elapsedLabel: String
    public let taskName: String?
    public let taskStatus: String?
    public let taskSummary: String?
    public let checklist: [TaskChecklistItem]?
    @Environment(\.appLanguage) private var lang

    public init(
        completedCount: Int = 4,
        totalCount: Int = 7,
        elapsedLabel: String = "2m 41s",
        taskName: String? = nil,
        taskStatus: String? = nil,
        taskSummary: String? = nil,
        checklist: [TaskChecklistItem]? = nil
    ) {
        self.completedCount = completedCount
        self.totalCount = totalCount
        self.elapsedLabel = elapsedLabel
        self.taskName = taskName
        self.taskStatus = taskStatus
        self.taskSummary = taskSummary
        self.checklist = checklist
    }

    private var isStaticShowcaseMode: Bool {
        taskName == nil && taskStatus == nil && taskSummary == nil && checklist == nil
    }

    private var headerTitle: String {
        if let taskName, !taskName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if totalCount > 0 {
                return "\(taskName) · \(completedCount)/\(totalCount)"
            }
            return taskName
        }
        return lang.t(
            "Task · \(completedCount) of \(totalCount) done",
            "任务 · 已完成 \(completedCount)/\(totalCount)"
        )
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Text(headerTitle)
                    .font(.system(size: 14.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                Spacer(minLength: 6)
                if !elapsedLabel.isEmpty {
                    Text(elapsedLabel)
                        .font(.system(size: 13, weight: .regular, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }

            if totalCount > 0 {
                let cappedSegments = min(12, totalCount)
                HStack(spacing: 5) {
                    ForEach(0..<cappedSegments, id: \.self) { index in
                        Capsule()
                            .fill(segmentColor(at: index))
                            .frame(height: 4)
                    }
                }
            }

            if isStaticShowcaseMode {
                VStack(alignment: .leading, spacing: 7) {
                    HStack(spacing: 9) {
                        Image(systemName: "checkmark")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(AntigravityTheme.statusDone)
                            .frame(width: 12)
                        Text("Wire limiter into router")
                            .font(.system(size: 13.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Spacer()
                    }

                    HStack(spacing: 9) {
                        Image(systemName: "checkmark")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(AntigravityTheme.statusDone)
                            .frame(width: 12)
                        Text("go test ./internal/...")
                            .font(.system(size: 13, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Spacer()
                        Text("42 passed")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(AntigravityTheme.statusDone)
                    }

                    HStack(spacing: 9) {
                        Circle()
                            .fill(AntigravityTheme.statusWaiting)
                            .frame(width: 8, height: 8)
                            .frame(width: 12)
                        Text("Load test with vegeta")
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.statusWaiting)
                        Spacer()
                    }
                }
            } else if let checklist, !checklist.isEmpty {
                VStack(alignment: .leading, spacing: 7) {
                    ForEach(checklist) { item in
                        HStack(spacing: 9) {
                            checklistStatusIcon(for: item.status)
                            Text(item.title)
                                .font(.system(size: 13.5, weight: item.status == .waiting ? .medium : .regular))
                                .foregroundStyle(checklistTextColor(for: item.status))
                                .lineLimit(2)
                            Spacer()
                            if let badge = item.trailingBadge, !badge.isEmpty {
                                Text(badge)
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundStyle(AntigravityTheme.statusDone)
                            }
                        }
                    }
                }
            } else {
                VStack(alignment: .leading, spacing: 4) {
                    if let status = taskStatus?.trimmingCharacters(in: .whitespacesAndNewlines), !status.isEmpty {
                        HStack(spacing: 7) {
                            Circle()
                                .fill(AntigravityTheme.accentPeriwinkle)
                                .frame(width: 6, height: 6)
                            Text(status)
                                .font(.system(size: 13, weight: .medium))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    if let summary = taskSummary?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !summary.isEmpty,
                       summary != taskStatus?.trimmingCharacters(in: .whitespacesAndNewlines) {
                        Text(summary)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
        .padding(14)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-task-progress-7seg")
    }

    private func segmentColor(at index: Int) -> Color {
        if index < completedCount {
            return AntigravityTheme.accentPeriwinkle
        }
        if index == completedCount {
            return AntigravityTheme.statusWaiting
        }
        return AntigravityTheme.ringTrack
    }

    @ViewBuilder
    private func checklistStatusIcon(for status: TaskChecklistStatus) -> some View {
        switch status {
        case .done:
            Image(systemName: "checkmark")
                .font(.system(size: 11, weight: .bold))
                .foregroundStyle(AntigravityTheme.statusDone)
                .frame(width: 12)
        case .waiting:
            Circle()
                .fill(AntigravityTheme.statusWaiting)
                .frame(width: 8, height: 8)
                .frame(width: 12)
        case .inProgress:
            Circle()
                .fill(AntigravityTheme.accentPeriwinkle)
                .frame(width: 8, height: 8)
                .frame(width: 12)
        case .pending:
            Circle()
                .stroke(AntigravityTheme.inkSecondary.opacity(0.5), lineWidth: 1.2)
                .frame(width: 8, height: 8)
                .frame(width: 12)
        }
    }

    private func checklistTextColor(for status: TaskChecklistStatus) -> Color {
        switch status {
        case .waiting: return AntigravityTheme.statusWaiting
        case .inProgress: return AntigravityTheme.inkReading
        case .done, .pending: return AntigravityTheme.inkSecondary
        }
    }
}

/// **Inline `Run this command?` Neutral Approval Card** (`card-command-approval`):
/// Displays monospaced command with left `Deny` (`btn-command-deny`)
/// and right brand cobalt `Allow` (`btn-command-allow-faceid`).
public struct InlineCommandApprovalCardView: View {
    private enum ResolutionOutcome {
        case denied
        case approvedFaceID
    }

    @Bindable public var store: AntigravitySessionStore
    public let commandLine: String
    public let stepIndex: Int?
    public let hostName: String?
    @State private var resolutionState: ResolutionOutcome? = nil

    public init(
        store: AntigravitySessionStore,
        commandLine: String = "vegeta attack -rate=2000/s -duration=30s \\\n  -targets=load/transfers.txt | vegeta\nreport",
        stepIndex: Int? = nil,
        hostName: String? = nil
    ) {
        self.store = store
        self.commandLine = commandLine
        self.stepIndex = stepIndex
        self.hostName = hostName
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var headerTitle: String {
        switch resolutionState {
        case .denied:
            return lang.t("Command denied", "已拒绝执行")
        case .approvedFaceID:
            return store.isVerificationMode
                ? lang.t("Approved with Face ID", "已通过 Face ID 批准")
                : lang.t("Command approved", "已批准执行")
        case nil:
            return lang.t("Run this command?", "运行此命令？")
        }
    }

    private var displayCommandLine: String {
        let trimmed = commandLine.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? lang.t("Confirm pending terminal command", "确认待执行的终端命令") : commandLine
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "terminal")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text(headerTitle)
                    .font(.system(size: 14.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Spacer()
            }

            ScrollView {
                Text(displayCommandLine)
                    .font(.system(size: 12.5, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineSpacing(2)
                    .textSelection(.enabled)
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(maxHeight: 112)
            .background(AntigravityTheme.surfaceCodeBlock)
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            HStack(spacing: 10) {
                Button {
                    resolutionState = .denied
                    if let targetIdx = stepIndex ?? store.pendingWaitingStep?.stepIndex {
                        store.resolveWaitingStep(stepIndex: targetIdx, decision: .reject)
                    }
                } label: {
                    Text(lang.t("Deny", "拒绝"))
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                .accessibilityIdentifier("btn-command-deny")

                Button {
                    if store.isVerificationMode {
                        authenticateWithFaceIDAndApprove()
                    } else {
                        commitDirectApproval()
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: store.isVerificationMode ? "faceid" : "checkmark")
                            .font(.system(size: store.isVerificationMode ? 15 : 13.5, weight: .bold))
                        Text(lang.t("Allow", "允许"))
                            .font(.system(size: 14.5, weight: .semibold))
                    }
                    .foregroundStyle(Color.white)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .background(AntigravityTheme.accentCobaltCTA)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96))
                .accessibilityIdentifier("btn-command-allow-faceid")
            }
        }
        .padding(14)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-command-approval")
    }

    private func commitDirectApproval() {
        resolutionState = .approvedFaceID
        if let targetIdx = stepIndex ?? store.pendingWaitingStep?.stepIndex {
            store.resolveWaitingStep(stepIndex: targetIdx, decision: .allowOnce)
        }
    }

    private func authenticateWithFaceIDAndApprove() {
        let targetHost = hostName ?? store.activeHost.hostname
        let promptReason: String = store.isVerificationMode
            ? lang.t("Approve vegeta load-test command on MacBook Pro", "在 MacBook Pro 上批准 vegeta 压测命令")
            : lang.t("Approve command on \(targetHost)", "在 \(targetHost) 上批准执行命令")
        let cancelLabel = lang.t("Cancel", "取消")
        Task {
            let outcome = await StepBiometricGate.evaluate(
                reason: promptReason,
                cancelTitle: cancelLabel
            )
            if outcome == .verified || outcome == .unavailable {
                commitFaceIDApproval()
            }
        }
    }

    private func commitFaceIDApproval() {
        resolutionState = .approvedFaceID
        store.approveWaitingCommandWithFaceID(stepIndex: stepIndex)
    }
}

internal enum StepBiometricGate {
    enum Outcome: Sendable {
        case verified
        case unavailable
        case failedOrCancelled
    }

    static func evaluate(reason: String, cancelTitle: String? = nil) async -> Outcome {
        #if canImport(LocalAuthentication)
        return await withCheckedContinuation { (continuation: CheckedContinuation<Outcome, Never>) in
            let context = LAContext()
            if let cancelTitle {
                context.localizedCancelTitle = cancelTitle
            }
            var authError: NSError?
            guard context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &authError) else {
                continuation.resume(returning: .unavailable)
                return
            }
            context.evaluatePolicy(
                .deviceOwnerAuthenticationWithBiometrics,
                localizedReason: reason
            ) { success, _ in
                continuation.resume(returning: success ? .verified : .failedOrCancelled)
            }
        }
        #else
        return .unavailable
        #endif
    }
}

// MARK: - Live Trajectory Step Cell Views (Preserved & Expanded for Full Compatibility)

/// Animated 2x2 four-dot indicator matching Antigravity Web's active `in_progress` step plan icon.
private struct StepPlanActiveDotsView: View {
    let isAnimated: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let shouldAnimate = isAnimated && !reduceMotion
        if shouldAnimate {
            TimelineView(.periodic(from: .now, by: 0.16)) { context in
                let phase = Int(context.date.timeIntervalSinceReferenceDate / 0.16) % 4
                dotsGrid(activeIndex: phase)
            }
        } else {
            dotsGrid(activeIndex: nil)
        }
    }

    private func dotsGrid(activeIndex: Int?) -> some View {
        VStack(spacing: 2.5) {
            HStack(spacing: 2.5) {
                dot(opacity: activeIndex == nil ? 0.85 : (activeIndex == 0 ? 1.0 : 0.30))
                dot(opacity: activeIndex == nil ? 0.55 : (activeIndex == 1 ? 1.0 : 0.30))
            }
            HStack(spacing: 2.5) {
                dot(opacity: activeIndex == nil ? 0.55 : (activeIndex == 3 ? 1.0 : 0.30))
                dot(opacity: activeIndex == nil ? 0.85 : (activeIndex == 2 ? 1.0 : 0.30))
            }
        }
        .frame(width: 15, height: 15)
    }

    private func dot(opacity: Double) -> some View {
        Circle()
            .fill(AntigravityTheme.inkReading.opacity(opacity))
            .frame(width: 4, height: 4)
    }
}

/// Read-only live TODO checklist card rendered from Antigravity `update_steps` payloads.
public struct StepPlanCardView: View {
    public let plan: StepPlanPayload
    public let isLive: Bool
    public let groupId: String

    public init(plan: StepPlanPayload, isLive: Bool, groupId: String) {
        self.plan = plan
        self.isLive = isLive
        self.groupId = groupId
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(plan.steps.enumerated()), id: \.offset) { _, item in
                HStack(alignment: .center, spacing: 10) {
                    statusIcon(for: item.status)
                    Text(item.title)
                        .font(.system(size: 13.5, weight: item.status == .inProgress ? .medium : .regular))
                        .foregroundStyle(textColor(for: item.status))
                        .strikethrough(item.status == .skipped, color: AntigravityTheme.inkSecondary)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 0)
                }
            }
        }
        .padding(.horizontal, 13)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-step-plan-\(groupId)")
    }

    @ViewBuilder
    private func statusIcon(for status: StepPlanStatus) -> some View {
        switch status {
        case .done:
            Image(systemName: "checkmark.circle")
                .font(.system(size: 14, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .frame(width: 16, height: 16)
        case .inProgress:
            if isLive {
                StepPlanActiveDotsView(isAnimated: true)
                    .frame(width: 16, height: 16)
            } else {
                Image(systemName: "pause.circle")
                    .font(.system(size: 14, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: 16, height: 16)
            }
        case .pending:
            Image(systemName: "circle")
                .font(.system(size: 14, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .frame(width: 16, height: 16)
        case .skipped:
            Image(systemName: "minus.circle")
                .font(.system(size: 14, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .frame(width: 16, height: 16)
        case .failed:
            Image(systemName: "xmark.circle")
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(AntigravityTheme.statusError)
                .frame(width: 16, height: 16)
        }
    }

    private func textColor(for status: StepPlanStatus) -> Color {
        switch status {
        case .done, .skipped:
            return AntigravityTheme.inkSecondary
        case .inProgress, .pending:
            return AntigravityTheme.inkReading
        case .failed:
            return AntigravityTheme.statusError
        }
    }
}

/// Compact inline `◔ N/M steps` pill shown beside `Worked for X ›` on completed turns with a step plan.
private struct StepPlanChipButtonView: View {
    let plan: StepPlanPayload
    let isExpanded: Bool
    let groupId: String
    let lang: AppLanguage
    let onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 5) {
                ZStack {
                    Circle()
                        .stroke(AntigravityTheme.inkMuted.opacity(0.28), lineWidth: 1.5)
                    Circle()
                        .trim(from: 0, to: CGFloat(plan.progressFraction))
                        .stroke(
                            isExpanded ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary,
                            style: StrokeStyle(lineWidth: 1.5, lineCap: .round)
                        )
                        .rotationEffect(.degrees(-90))
                }
                .frame(width: 12, height: 12)

                Text(lang.t("\(plan.completedCount)/\(plan.totalCount) steps", "\(plan.completedCount)/\(plan.totalCount) 步"))
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundStyle(isExpanded ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 4)
            .background(
                Capsule()
                    .fill(isExpanded ? AntigravityTheme.surfacePopover : AntigravityTheme.surfaceCard)
            )
            .overlay(
                Capsule()
                    .stroke(
                        isExpanded ? AntigravityTheme.accentPeriwinkle.opacity(0.6) : AntigravityTheme.glassHairline,
                        lineWidth: 0.9
                    )
            )
        }
        .buttonStyle(.plain)
        .accessibilityLabel(lang.t(
            "\(plan.completedCount) of \(plan.totalCount) steps. \(isExpanded ? "Hide plan" : "Show plan")",
            "已完成 \(plan.completedCount)/\(plan.totalCount) 步。\(isExpanded ? "收起计划" : "查看计划")"
        ))
        .accessibilityIdentifier("chip-step-plan-\(groupId)")
    }
}

/// Isolated 1 Hz leaf text view for live active work-group elapsed duration so timer ticks
/// never invalidate parent timeline headers or sibling step rows, and run in O(1) time.
private struct LiveWorkedDurationText: View {
    let baseDurationSeconds: Int
    let startedAt: Date?
    let isAnimated: Bool

    var body: some View {
        if isAnimated, let startedAt, startedAt.timeIntervalSince1970 > 1_000_000_000 {
            TimelineView(.periodic(from: .now, by: 1.0)) { context in
                let delta = Int(context.date.timeIntervalSince(startedAt))
                let seconds = (delta >= 0 && delta <= 86_400)
                    ? max(baseDurationSeconds, delta)
                    : baseDurationSeconds
                Text(CascadeEvidenceGroupMetadata.formatWorkedDurationSeconds(seconds))
                    .font(.system(size: 13, weight: .regular).monospacedDigit())
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
        } else {
            Text(CascadeEvidenceGroupMetadata.formatWorkedDurationSeconds(baseDurationSeconds))
                .font(.system(size: 13, weight: .regular).monospacedDigit())
                .foregroundStyle(AntigravityTheme.inkMuted)
        }
    }
}

/// Pure value-type header for an evidence/work group rendered as its own top-level `LazyVStack` item.
/// Conforms to `Equatable` (excluding callbacks) and never captures `@Bindable store` or the full
/// `[CascadeStep]` array so scrolling and streaming never re-diff untouched group headers.
public struct CascadeEvidenceGroupHeaderView: View, Equatable {
    public let groupId: String
    public let stepCount: Int
    public let hasActiveStep: Bool
    public let metadata: CascadeEvidenceGroupMetadata
    public let isExpanded: Bool
    public let isPlanExpanded: Bool
    public let isTrailingItem: Bool
    public let isCascadeStreaming: Bool
    public let shouldAnimateLive: Bool
    public let lang: AppLanguage
    public let onToggleExpanded: () -> Void
    public let onTogglePlanExpanded: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    nonisolated public static func == (lhs: CascadeEvidenceGroupHeaderView, rhs: CascadeEvidenceGroupHeaderView) -> Bool {
        lhs.groupId == rhs.groupId
            && lhs.stepCount == rhs.stepCount
            && lhs.hasActiveStep == rhs.hasActiveStep
            && lhs.metadata == rhs.metadata
            && lhs.isExpanded == rhs.isExpanded
            && lhs.isPlanExpanded == rhs.isPlanExpanded
            && lhs.isTrailingItem == rhs.isTrailingItem
            && lhs.isCascadeStreaming == rhs.isCascadeStreaming
            && lhs.shouldAnimateLive == rhs.shouldAnimateLive
            && lhs.lang == rhs.lang
    }

    public init(
        groupId: String,
        stepCount: Int,
        hasActiveStep: Bool,
        metadata: CascadeEvidenceGroupMetadata,
        isExpanded: Bool,
        isPlanExpanded: Bool,
        isTrailingItem: Bool,
        isCascadeStreaming: Bool,
        shouldAnimateLive: Bool,
        lang: AppLanguage,
        onToggleExpanded: @escaping () -> Void,
        onTogglePlanExpanded: @escaping () -> Void
    ) {
        self.groupId = groupId
        self.stepCount = stepCount
        self.hasActiveStep = hasActiveStep
        self.metadata = metadata
        self.isExpanded = isExpanded
        self.isPlanExpanded = isPlanExpanded
        self.isTrailingItem = isTrailingItem
        self.isCascadeStreaming = isCascadeStreaming
        self.shouldAnimateLive = shouldAnimateLive
        self.lang = lang
        self.onToggleExpanded = onToggleExpanded
        self.onTogglePlanExpanded = onTogglePlanExpanded
    }

    private var isActivelyRunning: Bool {
        isTrailingItem && isCascadeStreaming && shouldAnimateLive && hasActiveStep
    }

    private var canExpandActions: Bool {
        stepCount > 0
    }

    private var baseDurationSeconds: Int {
        max(1, metadata.cachedWorkedDurationSeconds ?? 1)
    }

    private func triggerToggleExpanded() {
        // Skip spring layout interpolation when toggling large groups so inserting/removing
        // dozens or hundreds of virtualized rows is instantaneous without a main-thread hitch.
        if stepCount <= 24 && !reduceMotion {
            withAnimation(.spring(response: 0.26, dampingFraction: 0.86)) {
                onToggleExpanded()
            }
        } else {
            onToggleExpanded()
        }
    }

    public var body: some View {
        let plan = metadata.stepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
        VStack(alignment: .leading, spacing: 8) {
            if isActivelyRunning {
                // Active turn: TODO checklist card renders expanded inline above the single live focus row.
                if let plan {
                    StepPlanCardView(plan: plan, isLive: shouldAnimateLive, groupId: groupId)
                }
                liveFocusHeaderRow
            } else {
                // Completed turn: single compact row (`Worked for X ›` + optional inline `◔ N/M steps` chip).
                HStack(spacing: 10) {
                    if canExpandActions || plan == nil {
                        completedSummaryButton
                    }
                    if let plan {
                        StepPlanChipButtonView(
                            plan: plan,
                            isExpanded: isPlanExpanded,
                            groupId: groupId,
                            lang: lang
                        ) {
                            withAnimation(.spring(response: 0.28, dampingFraction: 0.86)) {
                                onTogglePlanExpanded()
                            }
                        }
                    }
                    Spacer(minLength: 0)
                }

                if let plan, isPlanExpanded {
                    StepPlanCardView(plan: plan, isLive: false, groupId: groupId)
                }
            }
        }
        .padding(.vertical, 2)
    }

    @ViewBuilder
    private var liveFocusHeaderRow: some View {
        let focusText = metadata.latestFocus?.trimmingCharacters(in: .whitespacesAndNewlines)
        let primaryLabel = (focusText?.isEmpty == false)
            ? focusText!
            : lang.t("Working…", "正在处理…")
        let rowContent = HStack(spacing: 6) {
            if focusText?.isEmpty != false {
                AntigravityRunningArcIndicatorView(isAnimated: !reduceMotion)
                    .scaleEffect(0.85)
            }
            Text(primaryLabel)
                .font(.system(size: 13.5, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.tail)
            LiveWorkedDurationText(
                baseDurationSeconds: baseDurationSeconds,
                startedAt: metadata.startedAt,
                isAnimated: shouldAnimateLive
            )
            if canExpandActions {
                Image(systemName: isExpanded ? "chevron.down" : "chevron.right")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            Spacer(minLength: 0)
        }
        .frame(minHeight: 28)
        .contentShape(Rectangle())

        if canExpandActions {
            Button(action: triggerToggleExpanded) {
                rowContent
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-worked-for-\(groupId)")
        } else {
            rowContent
                .accessibilityIdentifier("row-worked-for-\(groupId)")
        }
    }

    @ViewBuilder
    private var completedSummaryButton: some View {
        let duration = CascadeEvidenceGroupMetadata.formatWorkedDurationSeconds(baseDurationSeconds)
        let labelView = HStack(spacing: 5) {
            Text("Worked for \(duration)")
                .font(.system(size: 13.5, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            if canExpandActions {
                Image(systemName: isExpanded ? "chevron.down" : "chevron.right")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
        .frame(minHeight: 28)
        .contentShape(Rectangle())

        if canExpandActions {
            Button(action: triggerToggleExpanded) {
                labelView
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-worked-for-\(groupId)")
        } else {
            labelView
                .accessibilityIdentifier("row-worked-for-\(groupId)")
        }
    }
}

/// Individual virtualized row inside an expanded evidence group, rendered directly as a top-level
/// `LazyVStack` item so scrolling stays O(viewport) regardless of whether the group has 10 or 500 steps.
public struct CascadeEvidenceStepRowView: View, Equatable {
    private static let maxInlineTerminalOutputChars = 4_000
    private static let maxInlineTerminalOutputLines = 40

    public let step: CascadeStep
    public let position: EvidenceRowPosition
    public let isTerminalExpanded: Bool
    public let lang: AppLanguage
    public let onOpenCodeAction: (CodeActionPayload, Int) -> Void
    public let onOpenViewFile: (ViewFilePayload, Int) -> Void
    public let onToggleTerminalOutput: (String) -> Void

    nonisolated public static func == (lhs: CascadeEvidenceStepRowView, rhs: CascadeEvidenceStepRowView) -> Bool {
        lhs.step == rhs.step
            && lhs.position == rhs.position
            && lhs.isTerminalExpanded == rhs.isTerminalExpanded
            && lhs.lang == rhs.lang
    }

    public init(
        step: CascadeStep,
        position: EvidenceRowPosition,
        isTerminalExpanded: Bool,
        lang: AppLanguage,
        onOpenCodeAction: @escaping (CodeActionPayload, Int) -> Void,
        onOpenViewFile: @escaping (ViewFilePayload, Int) -> Void,
        onToggleTerminalOutput: @escaping (String) -> Void
    ) {
        self.step = step
        self.position = position
        self.isTerminalExpanded = isTerminalExpanded
        self.lang = lang
        self.onOpenCodeAction = onOpenCodeAction
        self.onOpenViewFile = onOpenViewFile
        self.onToggleTerminalOutput = onToggleTerminalOutput
    }

    private var topCornerRadius: CGFloat {
        (position == .first || position == .only) ? 12 : 0
    }

    private var bottomCornerRadius: CGFloat {
        (position == .last || position == .only) ? 12 : 0
    }

    private var topPadding: CGFloat {
        (position == .first || position == .only) ? 10 : 3
    }

    private var bottomPadding: CGFloat {
        (position == .last || position == .only) ? 10 : 3
    }

    private func boundedTerminalPreview(_ raw: String) -> String {
        let lines = raw.split(separator: "\n", omittingEmptySubsequences: false)
        var text = raw
        var truncated = false
        if lines.count > Self.maxInlineTerminalOutputLines {
            text = lines.prefix(Self.maxInlineTerminalOutputLines).joined(separator: "\n")
            truncated = true
        }
        if text.count > Self.maxInlineTerminalOutputChars {
            text = String(text.prefix(Self.maxInlineTerminalOutputChars))
            truncated = true
        }
        if truncated {
            return text + "\n" + lang.t("… output truncated", "… 输出已截断")
        }
        return text
    }

    public var body: some View {
        rowContent
            .padding(.horizontal, 10)
            .padding(.top, topPadding)
            .padding(.bottom, bottomPadding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                UnevenRoundedRectangle(
                    topLeadingRadius: topCornerRadius,
                    bottomLeadingRadius: bottomCornerRadius,
                    bottomTrailingRadius: bottomCornerRadius,
                    topTrailingRadius: topCornerRadius,
                    style: .continuous
                )
                .fill(AntigravityTheme.surfaceCard)
            )
    }

    @ViewBuilder
    private var rowContent: some View {
        if let ca = step.codeAction {
            Button {
                onOpenCodeAction(ca, step.stepIndex)
            } label: {
                HStack(spacing: 8) {
                    AntigravityFileIconView(
                        path: ca.targetFileUri.isEmpty ? ca.fileName : ca.targetFileUri,
                        size: 18
                    )
                    if ca.hasResolvedFilePath {
                        Text(ca.fileName)
                            .font(.system(size: 12.5, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                    } else {
                        Text(lang.t("Edited file", "已编辑文件"))
                            .font(.system(size: 12.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    if ca.additions > 0 || ca.deletions > 0 {
                        HStack(spacing: 3) {
                            if ca.additions > 0 {
                                Text("+\(ca.additions)")
                                    .foregroundStyle(AntigravityTheme.statusDone)
                            }
                            if ca.deletions > 0 {
                                Text("-\(ca.deletions)")
                                    .foregroundStyle(AntigravityTheme.statusError)
                            }
                        }
                        .font(.system(size: 11.5, design: .monospaced))
                    }
                    Image(systemName: "chevron.right")
                        .font(.system(size: 9.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .frame(minHeight: 26)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else if let vf = step.viewFile {
            Button {
                onOpenViewFile(vf, step.stepIndex)
            } label: {
                HStack(spacing: 8) {
                    AntigravityFileIconView(
                        path: vf.fileUri.isEmpty ? vf.fileName : vf.fileUri,
                        isDirectory: step.type == .listDirectory,
                        size: 18
                    )
                    Text(vf.fileName)
                        .font(.system(size: 12.5, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Spacer()
                    Text("L\(vf.startLine)–\(vf.endLine)")
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(minHeight: 24)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else if let sc = step.search {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 11.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text(sc.query)
                    .font(.system(size: 12.5, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                Spacer()
                if sc.matchCount > 0 {
                    Text(lang.t("\(sc.matchCount) matches", "\(sc.matchCount) 处匹配"))
                        .font(.system(size: 11))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                } else if step.status == .inProgress || step.status == .pending {
                    Text(step.status.localizedTitle(for: lang))
                        .font(.system(size: 10, weight: .semibold, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
            }
            .frame(minHeight: 24)
        } else if let cmd = step.runCommand {
            VStack(alignment: .leading, spacing: 4) {
                Button {
                    withAnimation(.easeInOut(duration: 0.16)) {
                        onToggleTerminalOutput(step.id)
                    }
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "terminal")
                            .font(.system(size: 11.5))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        Text(cmd.commandLine)
                            .font(.system(size: 12, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                        Spacer()
                        if let code = cmd.exitCode {
                            Text(code == 0 ? "exit 0" : "exit \(code)")
                                .font(.system(size: 10.5, weight: .medium, design: .monospaced))
                                .foregroundStyle(code == 0 ? AntigravityTheme.statusDone : AntigravityTheme.statusError)
                        }
                    }
                    .frame(minHeight: 24)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if isTerminalExpanded, let out = cmd.outputPreview, !out.isEmpty {
                    Text(boundedTerminalPreview(out))
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(8)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceCodeBlock)
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                }
            }
        } else if let summary = step.displayToolSummary, !summary.isEmpty {
            HStack(spacing: 8) {
                Image(systemName: "wrench.and.screwdriver")
                    .font(.system(size: 11.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text(summary)
                    .font(.system(size: 12.5))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                Spacer()
                if step.status == .inProgress || step.status == .pending {
                    Text(step.status.localizedTitle(for: lang))
                        .font(.system(size: 10, weight: .semibold, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
            }
            .frame(minHeight: 24)
        } else if (step.isGenericToolStep || step.isUnrecognizedForwardStep)
                    && (step.status == .inProgress || step.status == .pending) {
            HStack(spacing: 8) {
                Image(systemName: "wrench.and.screwdriver")
                    .font(.system(size: 11.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text(lang.t("Running tool…", "正在执行工具…"))
                    .font(.system(size: 12.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                Spacer()
            }
            .frame(minHeight: 24)
        }
    }
}

public struct CascadeEvidenceGroupCardView: View {
    @Bindable public var store: AntigravitySessionStore
    public let groupId: String
    public let steps: [CascadeStep]
    public let metadata: CascadeEvidenceGroupMetadata
    public let isTrailingItem: Bool

    public init(
        store: AntigravitySessionStore,
        groupId: String,
        steps: [CascadeStep],
        metadata: CascadeEvidenceGroupMetadata = .empty,
        isTrailingItem: Bool = true
    ) {
        self.store = store
        self.groupId = groupId
        self.steps = steps
        self.metadata = metadata
        self.isTrailingItem = isTrailingItem
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var shouldAnimateLive: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    public var body: some View {
        let visibleSteps = steps.filter(\.hasVisibleEvidenceRowContent)
        let isExpanded = store.expandedEvidenceGroupIds.contains(groupId) && !visibleSteps.isEmpty
        let resolvedMeta: CascadeEvidenceGroupMetadata = {
            var m = metadata
            if m.cachedWorkedDurationSeconds == nil {
                m.cachedWorkedDurationSeconds = steps.resolveWorkedDurationSeconds(metadata: metadata)
            }
            return m
        }()
        let hasActiveStep = metadata.hasActiveWork
            || steps.contains(where: { $0.status == .inProgress || $0.status == .pending })

        VStack(alignment: .leading, spacing: 0) {
            CascadeEvidenceGroupHeaderView(
                groupId: groupId,
                stepCount: visibleSteps.count,
                hasActiveStep: hasActiveStep,
                metadata: resolvedMeta,
                isExpanded: isExpanded,
                isPlanExpanded: store.expandedStepPlanGroupIds.contains(groupId),
                isTrailingItem: isTrailingItem,
                isCascadeStreaming: store.isCascadeStreaming,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang,
                onToggleExpanded: { store.toggleEvidenceGroupExpanded(groupId: groupId) },
                onTogglePlanExpanded: { store.toggleStepPlanExpanded(groupId: groupId) }
            )

            if isExpanded {
                ForEach(Array(visibleSteps.enumerated()), id: \.element.id) { idx, step in
                    let pos: EvidenceRowPosition = visibleSteps.count == 1
                        ? .only
                        : (idx == 0 ? .first : (idx == visibleSteps.count - 1 ? .last : .middle))
                    CascadeEvidenceStepRowView(
                        step: step,
                        position: pos,
                        isTerminalExpanded: store.expandedTerminalStepIds.contains(step.id),
                        lang: lang,
                        onOpenCodeAction: { ca, stepIdx in
                            if ca.isArtifactFile {
                                let lower = ca.targetFileUri.lowercased()
                                if lower.contains("plan") && lower.hasSuffix(".md") {
                                    store.currentRoute = .planReview
                                } else if store.activeArtifacts.contains(where: { $0.artifactPath == ca.targetFileUri }) {
                                    store.presentedSheet = .richArtifactViewer(artifactPath: ca.targetFileUri)
                                } else {
                                    store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: stepIdx)
                                }
                            } else {
                                store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: stepIdx)
                            }
                        },
                        onOpenViewFile: { vf, stepIdx in
                            store.presentedSheet = .fileDiffPreview(filePath: vf.fileUri, stepIndex: stepIdx)
                        },
                        onToggleTerminalOutput: { stepId in
                            store.toggleTerminalOutputExpanded(stepId: stepId)
                        }
                    )
                    .padding(.top, idx == 0 ? 8 : 0)
                }
            }
        }
    }
}

public struct CascadeStepCellView: View {
    @Bindable public var store: AntigravitySessionStore
    public let step: CascadeStep
    public let isTargetHostOnline: Bool?
    public let isCloudConversation: Bool
    public let isTrailingItem: Bool
    public let precomputedHasWorkspace: Bool?
    public let precomputedLatestConversationalStepIndex: Int?
    public let precomputedLastUserStepIndex: Int?
    public let onRequestRevert: (() -> Void)?
    @Environment(\.antigravityInspectArtifact) private var parentInspectArtifact
    @State private var previewArtifactURI: String? = nil

    public init(
        store: AntigravitySessionStore,
        step: CascadeStep,
        isTargetHostOnline: Bool? = nil,
        isCloudConversation: Bool = false,
        isTrailingItem: Bool = true,
        precomputedHasWorkspace: Bool? = nil,
        precomputedLatestConversationalStepIndex: Int? = nil,
        precomputedLastUserStepIndex: Int? = nil,
        onRequestRevert: (() -> Void)? = nil
    ) {
        self.store = store
        self.step = step
        self.isTargetHostOnline = isTargetHostOnline
        self.isCloudConversation = isCloudConversation
        self.isTrailingItem = isTrailingItem
        self.precomputedHasWorkspace = precomputedHasWorkspace
        self.precomputedLatestConversationalStepIndex = precomputedLatestConversationalStepIndex
        self.precomputedLastUserStepIndex = precomputedLastUserStepIndex
        self.onRequestRevert = onRequestRevert
    }

    private func openArtifactPreview(_ uri: String) {
        if let parentInspectArtifact {
            parentInspectArtifact(uri)
        } else {
            previewArtifactURI = uri
        }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var shouldAnimateLive: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    public var body: some View {
        let base = stepBodyContent
        if parentInspectArtifact != nil {
            base
        } else {
            base
                .sheet(
                    isPresented: Binding(
                        get: { previewArtifactURI != nil },
                        set: { if !$0 { previewArtifactURI = nil } }
                    )
                ) {
                    if let uri = previewArtifactURI {
                        RemoteArtifactPreviewSheet(uri: uri, store: store)
                    }
                }
        }
    }

    private var stepBodyContent: some View {
        let effectiveWaitingReq = step.isWaitingForUser ? step.effectiveRequestedInteraction : nil
        return VStack(alignment: .leading, spacing: 8) {
            switch step.type {
            case .userInput:
                let matchedFailedSend: PersistedFailedSendRecord? = {
                    guard let failed = store.lastFailedSendByCascadeId[step.cascadeId] else { return nil }
                    if step.stepIndex == failed.stepIndex { return failed }
                    let trimmedStep = step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let trimmedFailed = failed.message.trimmingCharacters(in: .whitespacesAndNewlines)
                    let lastUserIdx = precomputedLastUserStepIndex
                        ?? store.stepsByCascadeId[step.cascadeId]?.last(where: { $0.type == .userInput })?.stepIndex
                    if step.stepIndex == lastUserIdx && !trimmedFailed.isEmpty && trimmedStep == trimmedFailed {
                        return failed
                    }
                    return nil
                }()
                let eligibleForRevert = matchedFailedSend == nil && store.isStepRevertible(
                    step,
                    isCloudConversation: isCloudConversation
                )
                UserPromptContextBubbleView(
                    promptText: step.userInput,
                    contextChips: step.attachedMentions,
                    attachedMedia: step.attachedMedia,
                    store: store,
                    isQueuedInOutbox: step.isQueuedInOutbox,
                    deliveryStrategy: step.deliveryStrategy,
                    isTargetHostOnline: isTargetHostOnline,
                    createdAt: step.createdAt,
                    stepIndex: step.stepIndex,
                    showFooterActions: shouldAnimateLive,
                    isAnimatedRelativeTime: shouldAnimateLive,
                    isRevertEligible: eligibleForRevert,
                    onRequestRevert: eligibleForRevert ? onRequestRevert : nil,
                    failedSendError: matchedFailedSend?.errorMessage,
                    failedSendAttemptCount: matchedFailedSend?.attemptCount ?? 0,
                    retryingStatus: step.isQueuedInOutbox ? store.retryingOutboxByCascadeId[step.cascadeId] : nil,
                    onRetryFailedSend: matchedFailedSend != nil ? {
                        store.retryLastFailedSend(for: step.cascadeId)
                    } : nil,
                    onDismissFailedSend: matchedFailedSend != nil ? {
                        store.dismissFailedSend(for: step.cascadeId)
                    } : nil
                )
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("step-user-\(step.stepIndex)")

            case .plannerResponse, .notifyUser:
                let stepIsActive = (step.status == .inProgress || step.status == .pending)
                    && store.isCascadeStreaming
                    && isTrailingItem
                let prose = step.plannerResponse?.response ?? ""

                VStack(alignment: .leading, spacing: 8) {
                    if !prose.isEmpty {
                        if step.status == .error {
                            ErrorMessageStepCardView(step: step, store: store)
                        } else {
                            AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                                .accessibilityElement(children: .contain)
                                .accessibilityIdentifier("step-prose-\(step.stepIndex)")

                            if !stepIsActive && shouldAnimateLive {
                                let canFork = store.canForkStep(
                                    step,
                                    isCloudConversation: isCloudConversation,
                                    isStepActivelyStreaming: stepIsActive
                                )
                                let hasWorkspace: Bool = {
                                    if let precomputedHasWorkspace {
                                        return precomputedHasWorkspace
                                    }
                                    let activeSummary = store.summaries.first(where: {
                                        $0.cascadeId == store.activeCascadeId
                                            || AntigravityCloudDetector.matchesCascadeIdentifier($0.cascadeId, store.activeCascadeId)
                                    })
                                    return !(activeSummary?.workspaceUri
                                        .trimmingCharacters(in: .whitespacesAndNewlines)
                                        .isEmpty ?? true)
                                }()
                                let forkTargets = canFork
                                    ? ForkConversationResult.availableTargets(hasWorkspace: hasWorkspace)
                                    : []
                                let isHistoricalFork: Bool = {
                                    if let latestIdx = precomputedLatestConversationalStepIndex {
                                        return step.stepIndex < latestIdx
                                    }
                                    return store.activeSteps.contains { other in
                                        other.stepIndex > step.stepIndex
                                            && (other.type == .userInput || other.type == .plannerResponse || other.type == .notifyUser)
                                    }
                                }()
                                AssistantMessageFooterRow(
                                    proseText: prose,
                                    createdAt: step.createdAt,
                                    stepIndex: step.stepIndex,
                                    isAnimatedRelativeTime: shouldAnimateLive,
                                    selectedFeedback: store.feedbackKind(for: step),
                                    onSelectFeedback: { kind in
                                        store.toggleStepFeedback(for: step, kind: kind)
                                    },
                                    forkTargets: forkTargets,
                                    isHistoricalFork: isHistoricalFork,
                                    isForking: store.isForkingConversation,
                                    onFork: { target in
                                        store.forkConversation(fromStep: step, target: target)
                                    }
                                )
                            }
                        }
                    }
                    if !store.isVerificationMode,
                       let refs = step.plannerResponse?.referencedFiles,
                       !refs.isEmpty {
                        ReferencedFilePillsRow(paths: refs) { tappedPath in
                            let lower = tappedPath.lowercased()
                            if lower.contains("plan") && lower.hasSuffix(".md") {
                                store.currentRoute = .planReview
                            } else if store.activeArtifacts.contains(where: { $0.artifactPath == tappedPath }) {
                                store.presentedSheet = .richArtifactViewer(artifactPath: tappedPath)
                            } else if ResolvedEmbedResource.isPreviewableArtifactPath(tappedPath) {
                                openArtifactPreview(tappedPath)
                            } else {
                                MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(tappedPath))
                            }
                        }
                    }
                    if !store.isVerificationMode, let voice = step.voiceSummary {
                        VoiceCallSummaryCardView(summary: voice)
                    }
                    if !store.isVerificationMode {
                        let prs = AntigravityMarkdownParser.extractGitHubPRLinks(from: prose)
                        if !prs.isEmpty {
                            GitHubPRStatusPillsRow(
                                pullRequests: prs.map { store.resolvedPullRequest($0) },
                                onAppearPRs: { store.resolveGitHubPullRequests(prs) },
                                onOpenPR: { pr in store.markPullRequestOpenedExternally(pr) }
                            )
                        }
                    }
                }

            case .taskBoundary:
                if let tb = step.taskBoundary {
                    SevenSegmentTaskProgressCardView(
                        completedCount: tb.completedCount,
                        totalCount: tb.totalCount,
                        elapsedLabel: tb.elapsedLabel,
                        taskName: tb.taskName,
                        taskStatus: tb.taskStatus,
                        taskSummary: tb.taskSummary,
                        checklist: tb.checklist
                    )
                }

            case .runCommand:
                let suppressRunCommandForWaitingGate = step.isWaitingForUser && effectiveWaitingReq != nil
                if let cmd = step.runCommand, !suppressRunCommandForWaitingGate {
                    let isExpanded = store.expandedTerminalStepIds.contains(step.id)
                    VStack(alignment: .leading, spacing: 6) {
                        Button {
                            withAnimation(.easeInOut(duration: 0.16)) {
                                store.toggleTerminalOutputExpanded(stepId: step.id)
                            }
                        } label: {
                            HStack(spacing: 8) {
                                Image(systemName: "terminal")
                                    .font(.system(size: 12.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                Text(cmd.commandLine)
                                    .font(.system(size: 12.5, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(isExpanded ? nil : 1)
                                Spacer()
                                if let code = cmd.exitCode {
                                    Text(code == 0 ? "exit 0" : "exit \(code)")
                                        .font(.system(size: 11, weight: .medium, design: .monospaced))
                                        .foregroundStyle(code == 0 ? AntigravityTheme.statusDone : AntigravityTheme.statusError)
                                } else if (step.status == .inProgress || step.status == .pending) && shouldAnimateLive {
                                    HStack(spacing: 5) {
                                        AntigravityRunningArcIndicatorView(isAnimated: true)
                                            .scaleEffect(0.82)
                                        Text(lang.t("running", "运行中"))
                                            .font(.system(size: 11, weight: .medium, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                                    }
                                }
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        if isExpanded, let out = cmd.outputPreview, !out.isEmpty {
                            Text(out)
                                .font(.system(size: 11.5, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .multilineTextAlignment(.leading)
                                .padding(8)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(AntigravityTheme.surfaceCodeBlock)
                                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                    }
                    .padding(11)
                    .background(AntigravityTheme.surfaceCard)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                }

            case .codeAction:
                if let ca = step.codeAction {
                    Button {
                        let embedKind = MarkdownEmbedKind.detect(from: ca.targetFileUri)
                        if ca.isArtifactFile || [.image, .video, .audio, .pdf, .document].contains(embedKind) {
                            openArtifactPreview(ca.targetFileUri)
                        } else {
                            store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: step.stepIndex)
                        }
                    } label: {
                        HStack(spacing: 8) {
                            AntigravityFileIconView(
                                path: ca.targetFileUri.isEmpty ? ca.fileName : ca.targetFileUri,
                                size: 18
                            )
                            if ca.hasResolvedFilePath {
                                Text(lang.t("Edited", "已编辑"))
                                    .font(.system(size: 13))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Text(ca.fileName)
                                    .font(.system(size: 13, weight: .medium, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)
                            } else {
                                Text(lang.t("Edited file", "已编辑文件"))
                                    .font(.system(size: 13))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                            }
                            Spacer(minLength: 6)
                            if ca.additions > 0 || ca.deletions > 0 {
                                HStack(spacing: 4) {
                                    if ca.additions > 0 {
                                        Text("+\(ca.additions)")
                                            .foregroundStyle(AntigravityTheme.statusDone)
                                    }
                                    if ca.deletions > 0 {
                                        Text("-\(ca.deletions)")
                                            .foregroundStyle(AntigravityTheme.statusError)
                                    }
                                }
                                .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                            }
                            Image(systemName: "chevron.right")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                        .frame(minHeight: 28)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }

            case .viewFile, .listDirectory, .viewContentChunk:
                if let vf = step.viewFile, !step.isWaitingForUser {
                    Button {
                        if step.type != .listDirectory {
                            let embedKind = MarkdownEmbedKind.detect(from: vf.fileUri)
                            if [.htmlWidget, .svg, .image, .video, .audio, .pdf, .document].contains(embedKind) {
                                openArtifactPreview(vf.fileUri)
                            } else {
                                store.presentedSheet = .fileDiffPreview(filePath: vf.fileUri, stepIndex: step.stepIndex)
                            }
                        }
                    } label: {
                        HStack(spacing: 8) {
                            AntigravityFileIconView(
                                path: vf.fileUri.isEmpty ? vf.fileName : vf.fileUri,
                                isDirectory: step.type == .listDirectory,
                                size: 18
                            )
                            Text(vf.fileName)
                                .font(.system(size: 13, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)
                            Spacer()
                            if step.type != .listDirectory {
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 10, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                            }
                        }
                        .padding(10)
                        .background(AntigravityTheme.surfaceCard)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }

            case .search:
                if let sc = step.search, !step.isWaitingForUser {
                    HStack(spacing: 8) {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(sc.query)
                            .font(.system(size: 13, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                        Spacer()
                    }
                    .padding(10)
                    .background(AntigravityTheme.surfaceCard)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

            case .subagentInvocation:
                if let sub = step.subagent {
                    SubagentStepCardView(subagent: sub, onStop: {
                        store.stopSubagent(sub.subagentId)
                    })
                }

            case .dynamicWorkflow:
                if let wf = step.dynamicWorkflow {
                    DynamicWorkflowStepCardView(workflow: wf)
                }

            case .swarmBoard:
                if let board = step.swarmBoard {
                    SwarmStepCardView(board: board) {
                        store.presentedSheet = .swarmBoard(stepIndex: step.stepIndex)
                    }
                }

            case .mcpToolCall:
                if let mcp = step.mcpToolCall {
                    McpToolStepCardView(mcp: mcp)
                }

            case .generateImage:
                if let prose = step.plannerResponse?.response, !prose.isEmpty {
                    AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                }

            case .readUrlContent, .browserSubagent:
                HStack(spacing: 9) {
                    Image(systemName: step.type == .browserSubagent ? "safari" : "globe")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    Text(
                        step.plannerResponse?.response
                            ?? (step.type == .browserSubagent
                                ? lang.t("Browser subagent activity", "浏览器子代理活动")
                                : lang.t("Read web page", "读取网页"))
                    )
                        .font(.system(size: 13, design: step.type == .readUrlContent ? .monospaced : .default))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(2)
                    Spacer()
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(AntigravityTheme.surfaceCard)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            case .errorMessage:
                ErrorMessageStepCardView(step: step, store: store)

            case .generic:
                if !step.isWaitingForUser,
                   let summary = step.displayToolSummary,
                   !summary.isEmpty {
                    HStack(spacing: 8) {
                        Image(systemName: "wrench.and.screwdriver")
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(summary)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                        Spacer()
                    }
                    .padding(10)
                    .background(AntigravityTheme.surfaceCard)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

            default:
                if step.isErrorMessageStep {
                    ErrorMessageStepCardView(step: step, store: store)
                } else if step.isGenericToolStep || step.isUnrecognizedForwardStep {
                    if !step.isWaitingForUser,
                       let summary = step.displayToolSummary,
                       !summary.isEmpty {
                        HStack(spacing: 8) {
                            Image(systemName: "wrench.and.screwdriver")
                                .font(.system(size: 12))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                            Text(summary)
                                .font(.system(size: 13))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(2)
                            Spacer()
                        }
                        .padding(10)
                        .background(AntigravityTheme.surfaceCard)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                } else if let prose = step.plannerResponse?.response, !prose.isEmpty {
                    AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("step-prose-\(step.stepIndex)")
                }
            }

            // Render interactive approval inline in static ESDD verification mode or for question gates;
            // in live mode, the active approval prompt is docked cleanly above the composer (matching Antigravity Browser)
            // while the step inside the transcript displays a calm status line with zero duplicate buttons.
            if let waitingReq = effectiveWaitingReq {
                let isDockedLiveApproval = shouldAnimateLive
                    && store.pendingWaitingStep?.stepIndex == step.stepIndex
                    && waitingReq.kind != .askQuestion
                    && waitingReq.kind != .elicitation
                if isDockedLiveApproval {
                    let activityTitle: String = {
                        if let desc = waitingReq.permission?.actionDescription?.trimmingCharacters(in: .whitespacesAndNewlines),
                           !desc.isEmpty {
                            return desc
                        }
                        if let summary = step.displayToolSummary?.trimmingCharacters(in: .whitespacesAndNewlines),
                           !summary.isEmpty {
                            return summary
                        }
                        return lang.t("Action pending approval", "等待操作审批")
                    }()
                    VStack(alignment: .leading, spacing: 3) {
                        Text(activityTitle)
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(2)
                        Text(lang.t("Waiting for user input.", "等待你的确认。"))
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                    .padding(.vertical, 4)
                    .accessibilityIdentifier("row-step-waiting-status-\(step.stepIndex)")
                } else {
                    StepInlineApprovalCardView(store: store, step: step, requested: waitingReq)
                }
            }
        }
    }
}

/// First-class error renderer for upstream `CORTEX_STEP_TYPE_ERROR_MESSAGE` steps
/// (including legacy offline-cached steps decoded before explicit `errorMessage` support).
///
/// - Terminal errors (the latest renderable step in the active trajectory) render as a compact
///   coral-tinted collapsible disclosure card inspired by Antigravity Desktop: concise headline
///   + optional 1-line cause by default, expanding on tap to reveal `Error ID` and full technical
///   details (`Sherlog`, `TraceID`, HTTP headers), paired with `Copy debug info` and a rich cobalt `Retry` CTA.
/// - Non-terminal / recovered / auto-retried errors (e.g. `API error (attempt 1)` followed by a
///   subsequent retry step or newer turn) collapse into a subtle single-line gray disclosure row
///   so they don't clutter the transcript, while still expanding on tap to expose details & debug info.
private struct ErrorMessageStepCardView: View {
    let step: CascadeStep
    let store: AntigravitySessionStore
    @Environment(\.appLanguage) private var lang
    @State private var isCompactExpanded: Bool = false
    @State private var isDetailExpanded: Bool = false
    @State private var didCopyDebugInfo: Bool = false

    private var presentation: ErrorMessagePresentation {
        step.resolveErrorPresentation()
    }

    private var primaryMessage: String? {
        presentation.headline
    }

    private var fallbackErrorText: String {
        lang.t(
            "Antigravity Desktop encountered an error while processing this turn.",
            "Antigravity 桌面端在处理本轮请求时遇到错误。"
        )
    }

    private var displayHeadline: String {
        primaryMessage ?? fallbackErrorText
    }

    private var shortReason: String? {
        presentation.shortReason
    }

    private var detailText: String? {
        presentation.detail
    }

    private var rawErrorCode: String? {
        presentation.errorCode
    }

    private var errorIdLabel: String? {
        presentation.errorId
    }

    private var isTerminalError: Bool {
        CascadeStep.isTerminalErrorStep(in: store.activeSteps, errorStepIndex: step.stepIndex)
    }

    private var canRetryThisError: Bool {
        !store.isCascadeStreaming && isTerminalError
    }

    private var collapsedSummaryLine: String {
        let singleLineMsg = primaryMessage?
            .replacingOccurrences(of: "\r\n", with: " ")
            .replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if let code = rawErrorCode, let msg = singleLineMsg, !msg.isEmpty {
            return msg.localizedCaseInsensitiveContains(code) ? msg : "\(code) · \(msg)"
        }
        if let msg = singleLineMsg, !msg.isEmpty {
            return msg
        }
        if let code = rawErrorCode {
            return "\(code) · \(lang.t("Transient error (retried)", "已重试的瞬时错误"))"
        }
        return lang.t("Transient error (retried)", "已重试的瞬时错误")
    }

    private func copyDebugInfo() {
        let payload = step.formatErrorDebugInfo()
        guard !payload.isEmpty else { return }
        #if canImport(UIKit)
        UIPasteboard.general.string = payload
        #endif
        didCopyDebugInfo = true
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            didCopyDebugInfo = false
        }
    }

    var body: some View {
        if isTerminalError {
            terminalErrorCardBody
        } else {
            compactRecoveredErrorBody
        }
    }

    private var compactRecoveredErrorBody: some View {
        VStack(alignment: .leading, spacing: 6) {
            Button {
                withAnimation(.easeInOut(duration: 0.18)) {
                    isCompactExpanded.toggle()
                }
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "exclamationmark.circle")
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Text(collapsedSummaryLine)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    Image(systemName: isCompactExpanded ? "chevron.down" : "chevron.right")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer(minLength: 0)
                }
                .frame(minHeight: 26)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-step-error-collapsed-\(step.stepIndex)")

            if isCompactExpanded {
                VStack(alignment: .leading, spacing: 8) {
                    if let message = primaryMessage {
                        AntigravityMarkdownView(markdown: message, variant: .thought, store: store)
                    } else {
                        Text(fallbackErrorText)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    if let reason = shortReason {
                        Text(reason)
                            .font(.system(size: 12.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    detailDisclosureBlock

                    HStack(spacing: 8) {
                        copyDebugInfoButton
                        Spacer(minLength: 4)
                    }
                }
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("step-error-\(step.stepIndex)")
    }

    private var terminalErrorCardBody: some View {
        let canExpand = presentation.hasExpandableContent

        return VStack(alignment: .leading, spacing: 8) {
            Button {
                guard canExpand else { return }
                withAnimation(.easeInOut(duration: 0.18)) {
                    isDetailExpanded.toggle()
                }
            } label: {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(alignment: .top, spacing: 7) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusError)
                            .padding(.top, 2)

                        Text(displayHeadline)
                            .font(.system(size: 13.5, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(isDetailExpanded ? nil : 2)
                            .truncationMode(.tail)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)

                        Spacer(minLength: 4)

                        HStack(spacing: 5) {
                            if let code = rawErrorCode {
                                Text(code)
                                    .font(.system(size: 10, weight: .bold, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.statusError)
                                    .lineLimit(1)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(AntigravityTheme.statusError.opacity(0.14), in: Capsule())
                            }
                            if canExpand {
                                Image(systemName: isDetailExpanded ? "chevron.down" : "chevron.right")
                                    .font(.system(size: 10.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .padding(.top, 2)
                            }
                        }
                    }

                    if let reason = shortReason {
                        Text(reason)
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(isDetailExpanded ? nil : 1)
                            .truncationMode(.tail)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)
                            .padding(.leading, 20)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-step-error-toggle-\(step.stepIndex)")

            if isDetailExpanded {
                VStack(alignment: .leading, spacing: 6) {
                    Rectangle()
                        .fill(AntigravityTheme.subtleDivider)
                        .frame(height: 0.75)

                    if let errId = errorIdLabel {
                        Text("Error ID: \(errId)")
                            .font(.system(size: 11, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .textSelection(.enabled)
                    }

                    if let detail = detailText {
                        ScrollView(.vertical, showsIndicators: true) {
                            Text(detail)
                                .font(.system(size: 11.5, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .textSelection(.enabled)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(8)
                        }
                        .frame(maxHeight: 200)
                        .background(
                            AntigravityTheme.surfaceCodeBlock,
                            in: RoundedRectangle(cornerRadius: 8, style: .continuous)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 8, style: .continuous)
                                .stroke(AntigravityTheme.glassHairline, lineWidth: 0.75)
                        )
                    }
                }
                .accessibilityIdentifier("panel-step-error-details-\(step.stepIndex)")
            }

            HStack(spacing: 8) {
                copyDebugInfoButton

                Spacer(minLength: 4)

                if canRetryThisError {
                    Button {
                        store.retryErrorTurn(forErrorStepIndex: step.stepIndex)
                    } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "arrow.clockwise")
                                .font(.system(size: 11, weight: .semibold))
                            Text(lang.t("Retry", "重试"))
                                .font(.system(size: 12, weight: .semibold))
                        }
                        .foregroundStyle(Color.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 5.5)
                        .background(AntigravityTheme.accentCobaltCTA, in: Capsule())
                        .overlay(
                            Capsule()
                                .stroke(Color.white.opacity(0.14), lineWidth: 0.75)
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-step-error-retry-\(step.stepIndex)")
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(AntigravityTheme.surfaceErrorCardTint)
                )
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AntigravityTheme.borderErrorCard, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("step-error-\(step.stepIndex)")
    }

    @ViewBuilder
    private var detailDisclosureBlock: some View {
        if let detail = detailText {
            Button {
                withAnimation(.easeInOut(duration: 0.16)) {
                    isDetailExpanded.toggle()
                }
            } label: {
                HStack(spacing: 4) {
                    Text(isDetailExpanded
                         ? lang.t("Hide details", "收起详情")
                         : lang.t("Show details", "查看详情"))
                        .font(.system(size: 12, weight: .medium))
                    Image(systemName: isDetailExpanded ? "chevron.up" : "chevron.down")
                        .font(.system(size: 10, weight: .semibold))
                }
                .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .buttonStyle(.plain)

            if isDetailExpanded {
                ScrollView(.vertical, showsIndicators: true) {
                    Text(detail)
                        .font(.system(size: 11.5, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(8)
                }
                .frame(maxHeight: 200)
                .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
            }
        }
    }

    private var copyDebugInfoButton: some View {
        Button {
            copyDebugInfo()
        } label: {
            HStack(spacing: 4) {
                Image(systemName: didCopyDebugInfo ? "checkmark" : "doc.on.doc")
                    .font(.system(size: 10.5, weight: .semibold))
                Text(didCopyDebugInfo
                     ? lang.t("Copied", "已复制")
                     : lang.t("Copy debug info", "复制调试信息"))
                    .font(.system(size: 11.5, weight: .medium))
            }
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, 9)
            .padding(.vertical, 5)
            .background(AntigravityTheme.surfaceSubtleBox, in: Capsule())
            .overlay(
                Capsule()
                    .stroke(AntigravityTheme.glassHairline, lineWidth: 0.75)
            )
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("btn-step-error-copy-\(step.stepIndex)")
    }
}
