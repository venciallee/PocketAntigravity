import SwiftUI
import AntigravityData

/// State `UE11_PLAN_REVIEW`: Implementation Plan Review & Inline Selection Commenting (`iOS · Implementation Plan 审阅`).
/// Features:
/// - Header `Implementation Plan` (`Fix flaky TestSettlementBatch · v2`) + `[💬 2]` badge (`plan-comments-badge`)
/// - Amber paused banner (`plan-paused-banner`: `Agent is paused until you review. Long-press any text to comment.`)
/// - H1 `Isolate the fake clock in settlement tests`
/// - `Proposed changes` with `MODIFY` (`settlement/batch.go` + amber highlight + `WL You Pending` comment card `plan-pending-comment-card`),
///   floating white `[💬 Comment | Copy]` callout (`selection-callout-comment`),
///   `MODIFY` (`settlement/settlement_test.go` + blue selection highlight),
///   `NEW` (`testutil/clock.go`), and `Verification`
/// - Sticky bottom `Proceed` (`btn-plan-proceed`) + Periwinkle `Send 2 comments` (`btn-plan-send-comments`) buttons.
public struct ImplementationPlanReviewViewController: View {
    @Bindable public var store: AntigravitySessionStore

    @State private var commentCount: Int = 2
    @State private var isAddingSelectionComment: Bool = false
    @State private var newSelectionCommentDraft: String = ""
    @State private var resolvedLiveContent: String? = nil
    @State private var isLoadingLiveContent: Bool = false

    public init(store: AntigravitySessionStore) {
        self.store = store
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var livePlanArtifact: ArtifactSnapshot? {
        guard !store.isVerificationMode else { return nil }
        let visible = store.activeArtifacts.filter(\.isUserVisibleArtifact)
        return visible.first(where: { $0.artifactPath == store.selectedArtifactPath && $0.kind == .implementationPlan })
            ?? visible.first(where: { $0.kind == .implementationPlan })
            ?? visible.first(where: { $0.artifactPath == store.selectedArtifactPath })
    }

    private var isAwaitingLiveReview: Bool {
        if store.isVerificationMode { return true }
        guard let plan = livePlanArtifact else { return false }
        return plan.requestFeedback || store.pendingWaitingStep != nil
    }

    private var effectiveCommentCount: Int {
        store.isVerificationMode ? commentCount : store.planComments.count
    }

    public var body: some View {
        VStack(spacing: 0) {
            topHeaderBar

            if store.isVerificationMode {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        // 1. Amber Paused Banner
                        pausedReviewBanner

                        // 2. H1 Plan Title & Problem Statement (`UE11` Verification Showcase)
                        Text("Isolate the fake clock in settlement tests")
                            .font(.system(size: 22, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .fixedSize(horizontal: false, vertical: true)

                        problemSummaryParagraph

                        // 3. Proposed Changes Section
                        Text(lang.t("Proposed changes", "建议更改"))
                            .font(.system(size: 16.5, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .padding(.top, 2)

                        // Change 1: MODIFY settlement/batch.go + Amber Highlight + WL You Pending Card
                        batchChangeWithPendingComment

                        // Floating Inverted `[💬 Comment | Copy]` Selection Callout + Change 2
                        selectionCalloutAndSettlementTestChange

                        if isAddingSelectionComment {
                            inlineSelectionCommentEditor
                        }

                        // Change 3: NEW testutil/clock.go
                        newClockHelperChange

                        // 4. Verification Section
                        Text(lang.t("Verification", "验证方案"))
                            .font(.system(size: 16.5, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .padding(.top, 2)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                }

                Divider()
                    .overlay(AntigravityTheme.subtleDivider)

                // 5. Sticky Bottom Bar (`Proceed` + `Send comments`)
                bottomDecisionBar
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
            } else if let livePlan = livePlanArtifact {
                let effectiveMarkdown = livePlan.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    ? (resolvedLiveContent ?? "")
                    : livePlan.content

                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        if isAwaitingLiveReview {
                            pausedReviewBanner
                        }

                        Text(livePlan.title)
                            .font(.system(size: 22, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .fixedSize(horizontal: false, vertical: true)

                        if effectiveMarkdown.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && isLoadingLiveContent {
                            HStack(spacing: 10) {
                                ProgressView()
                                    .tint(AntigravityTheme.accentPeriwinkle)
                                Text(lang.t("Loading plan content…", "正在加载计划内容…"))
                                    .font(.system(size: 13.5))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                            .padding(.vertical, 12)
                        } else if effectiveMarkdown.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            Text(lang.t("Plan content is unavailable on this host.", "当前主机暂无法加载此计划内容。"))
                                .font(.system(size: 14))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .padding(.vertical, 8)
                        } else {
                            AntigravityMarkdownView(markdown: effectiveMarkdown, variant: .assistant)
                        }

                        if !store.planComments.isEmpty {
                            Text(lang.t("Review Comments (\(store.planComments.count))", "审阅评论（\(store.planComments.count)）"))
                                .font(.system(size: 15, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .padding(.top, 4)
                            ForEach(store.planComments) { comment in
                                VStack(alignment: .leading, spacing: 4) {
                                    HStack {
                                        Text("\(comment.authorName) · \(comment.statusLabel)")
                                            .font(.system(size: 12.5, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.statusWaiting)
                                        Spacer()
                                        Text(FilePatchDiff.cleanDisplayFilePath(comment.targetFilePath))
                                            .font(.system(size: 11, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                    }
                                    Text(comment.body)
                                        .font(.system(size: 14))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                }
                                .padding(12)
                                .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 12))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                                )
                            }
                        }

                        if isAddingSelectionComment {
                            inlineSelectionCommentEditor
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                }

                if isAwaitingLiveReview || !store.planComments.isEmpty {
                    Divider()
                        .overlay(AntigravityTheme.subtleDivider)

                    bottomDecisionBar
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                }
            } else if store.isLoadingTurnDiffs {
                VStack(spacing: 12) {
                    ProgressView()
                        .tint(AntigravityTheme.accentPeriwinkle)
                    Text(lang.t("Loading implementation plan…", "正在加载实施计划…"))
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                VStack(spacing: 10) {
                    Image(systemName: "doc.text")
                        .font(.system(size: 32, weight: .light))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                    Text(lang.t("No implementation plan yet", "当前对话暂无实施计划"))
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text(lang.t(
                        "When the agent writes an implementation plan for this conversation, it will appear here.",
                        "当代理为此对话生成实施计划时，将显示在这里。"
                    ))
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 28)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityIdentifier("plan-empty-state")
            }
        }
        .background(AntigravityTheme.canvasObsidian)
        .task(id: store.activeCascadeId) {
            guard !store.isVerificationMode else { return }
            resolvedLiveContent = nil
            await store.loadLiveArtifactsAndDiffs()
            if let plan = livePlanArtifact,
               plan.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                isLoadingLiveContent = true
                defer { isLoadingLiveContent = false }
                let resolved = await store.resolveEmbedResource(uri: plan.artifactPath)
                resolvedLiveContent = resolved?.textContent
            }
        }
    }

    // MARK: - 1. Top Header Bar

    private var topHeaderBar: some View {
        let subtitle: String = {
            if store.isVerificationMode {
                return "Fix flaky TestSettlementBatch · v2"
            }
            if let livePlan = livePlanArtifact {
                return "\(livePlan.title) · v\(livePlan.version)"
            }
            return store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        }()
        return HStack(spacing: 8) {
            AntigravityBackButton(
                diameter: 38,
                iconSize: 15.5,
                accessibilityLabel: lang.t("Back", "返回"),
                accessibilityIdentifier: "btn-back-from-plan"
            ) {
                store.currentRoute = .chatAndComposer
            }

            VStack(alignment: .leading, spacing: 2) {
                Text(lang.t("Implementation Plan", "实施计划"))
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                if !subtitle.isEmpty {
                    Text(subtitle)
                        .font(.system(size: 12))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
            }

            Spacer()

            if store.isVerificationMode || livePlanArtifact != nil {
                // `[💬 N]` Comments Badge
                Button {
                    isAddingSelectionComment.toggle()
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "bubble.left")
                            .font(.system(size: 12, weight: .semibold))
                        Text("\(effectiveCommentCount)")
                            .font(.system(size: 13, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, 12)
                    .frame(minWidth: 52, minHeight: AntigravityTheme.minTouchTargetPt)
                    .background(AntigravityTheme.surfacePill)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("plan-comments-badge")
            }
        }
        .padding(.leading, 12)
        .padding(.trailing, 12)
        .padding(.vertical, 4)
    }

    // MARK: - 2. Amber Paused Banner

    private var pausedReviewBanner: some View {
        HStack(spacing: 10) {
            Circle()
                .fill(AntigravityTheme.statusWaiting)
                .frame(width: 8, height: 8)

            Text(lang.t(
                "Agent is paused until you review. Long-press any text to comment.",
                "代理已暂停并等待你审阅。长按任意文本即可添加评论。"
            ))
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.statusWaiting)
                .fixedSize(horizontal: false, vertical: true)

            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .background(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .fill(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .fill(AntigravityTheme.surfaceAmberTint)
                )
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AntigravityTheme.statusWaiting.opacity(0.26), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .accessibilityIdentifier("plan-paused-banner")
    }

    // MARK: - 3. Plan Content Blocks

    private var problemSummaryParagraph: some View {
        Text("TestSettlementBatch fails in ~3% of CI runs. Parallel subtests share one fake clock, so `Advance()` in one subtest moves time for the others.")
            .font(.system(size: 14.5))
            .foregroundStyle(AntigravityTheme.inkLabel)
            .lineSpacing(3)
            .fixedSize(horizontal: false, vertical: true)
    }

    private var batchChangeWithPendingComment: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                changeKindBadge(label: "MODIFY", tint: AntigravityTheme.statusWaiting)
                Text("settlement/batch.go")
                    .font(.system(size: 13.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
            }

            VStack(alignment: .leading, spacing: 3) {
                Text("Accept a `clock.Clock` through BatchOptions")
                    .font(.system(size: 14.5))
                    .foregroundStyle(AntigravityTheme.inkLabel)

                HStack(spacing: 0) {
                    Text("instead of calling time.Now() directly")
                        .font(.system(size: 14.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 3)
                        .padding(.vertical, 1)
                        .background(AntigravityTheme.statusWaiting.opacity(0.22))
                        .overlay(alignment: .bottom) {
                            Rectangle()
                                .fill(AntigravityTheme.statusWaiting)
                                .frame(height: 1.5)
                        }
                    Text(".")
                        .font(.system(size: 14.5))
                        .foregroundStyle(AntigravityTheme.inkLabel)
                }
            }

            // `WL You Pending` Comment Card (`plan-pending-comment-card`)
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.surfaceElevated)
                            .frame(width: 24, height: 24)
                        Text("WL")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }

                    Text(lang.t("You", "你"))
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)

                    Text(lang.t("Pending", "待发送"))
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    Spacer()
                }

                Text("Default to the real clock when Clock is nil, so existing callers don't break.")
                    .font(.system(size: 14))
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(12)
            .background(AntigravityTheme.surfaceCard)
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .padding(.leading, 8)
            .accessibilityIdentifier("plan-pending-comment-card")
        }
    }

    private var selectionCalloutAndSettlementTestChange: some View {
        VStack(alignment: .leading, spacing: 8) {
            // Floating Inverted `[💬 Comment | Copy]` Callout Pill
            HStack {
                Spacer()
                HStack(spacing: 0) {
                    Button {
                        isAddingSelectionComment = true
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "bubble.left")
                                .font(.system(size: 13, weight: .semibold))
                            Text(lang.t("Comment", "评论"))
                                .font(.system(size: 14, weight: .semibold))
                        }
                        .foregroundStyle(AntigravityTheme.pillActiveForeground)
                        .padding(.horizontal, 14)
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("selection-callout-comment")

                    Rectangle()
                        .fill(AntigravityTheme.pillActiveForeground.opacity(0.20))
                        .frame(width: 1, height: 22)

                    Button {
                        isAddingSelectionComment = false
                    } label: {
                        Text(lang.t("Copy", "复制"))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.pillActiveForeground)
                            .padding(.horizontal, 14)
                            .frame(minWidth: 60, minHeight: AntigravityTheme.minTouchTargetPt)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("selection-callout-copy")
                }
                .background(AntigravityTheme.pillActiveBackground)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .shadow(color: AntigravityTheme.glassShadow, radius: 10, y: 4)
                Spacer()
            }

            HStack(spacing: 8) {
                changeKindBadge(label: "MODIFY", tint: AntigravityTheme.statusWaiting)
                Text("settlement/settlement_test.go")
                    .font(.system(size: 13.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
            }

            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    Text("Create one clock per subtest;")
                        .font(.system(size: 14.5))
                        .foregroundStyle(AntigravityTheme.inkLabel)

                    Text("remove the package-")
                        .font(.system(size: 14.5))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 3)
                        .background(AntigravityTheme.accentPeriwinkle.opacity(0.28))
                }

                HStack(spacing: 0) {
                    Text("level clk variable")
                        .font(.system(size: 14.5))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 3)
                        .background(AntigravityTheme.accentPeriwinkle.opacity(0.28))
                    Text(".")
                        .font(.system(size: 14.5))
                        .foregroundStyle(AntigravityTheme.inkLabel)
                }
            }
        }
    }

    private var inlineSelectionCommentEditor: some View {
        HStack(spacing: 8) {
            TextField(lang.t("Comment on selected span...", "评论所选片段…"), text: $newSelectionCommentDraft)
                .font(.system(size: 14))
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(.horizontal, 12)
                .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                .background(AntigravityTheme.surfaceInput)
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            Button {
                let trimmed = newSelectionCommentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty {
                    if store.isVerificationMode {
                        commentCount += 1
                    } else {
                        _ = store.addPlanComment(
                            targetFilePath: livePlanArtifact?.artifactPath ?? "implementation_plan.md",
                            quotedSpan: livePlanArtifact?.title ?? "Implementation Plan",
                            body: trimmed
                        )
                    }
                    newSelectionCommentDraft = ""
                }
                isAddingSelectionComment = false
            } label: {
                Text(lang.t("Save", "保存"))
                    .font(.system(size: 13.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .padding(.horizontal, 14)
                    .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    .background(AntigravityTheme.accentPeriwinkle)
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)
        }
    }

    private var newClockHelperChange: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                changeKindBadge(label: "NEW", tint: AntigravityTheme.statusDone)
                Text("testutil/clock.go")
                    .font(.system(size: 13.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
            }

            Text("NewTestClock(t) helper, released with t.Cleanup.")
                .font(.system(size: 14.5))
                .foregroundStyle(AntigravityTheme.inkLabel)
        }
    }

    private func changeKindBadge(label: String, tint: Color) -> some View {
        Text(label)
            .font(.system(size: 10.5, weight: .bold, design: .monospaced))
            .foregroundStyle(tint)
            .padding(.horizontal, 6)
            .padding(.vertical, 3)
            .background(tint.opacity(0.16))
            .clipShape(RoundedRectangle(cornerRadius: 5, style: .continuous))
    }

    // MARK: - 4. Sticky Bottom Bar

    private var bottomDecisionBar: some View {
        let count = effectiveCommentCount
        let canSendComments = count > 0
        return HStack(spacing: 12) {
            if isAwaitingLiveReview {
                Button {
                    if let targetPath = livePlanArtifact?.artifactPath ?? store.activeArtifacts.first?.artifactPath {
                        store.approveArtifactPlan(artifactPath: targetPath)
                    }
                    store.currentRoute = .chatAndComposer
                } label: {
                    Text(lang.t("Proceed", "继续执行"))
                        .font(.system(size: 15.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(AntigravityTheme.surfacePill)
                        .overlay(
                            Capsule()
                                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                        )
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-plan-proceed")
            }

            Button {
                guard canSendComments else { return }
                if store.isVerificationMode {
                    store.composerDraftText = "Plan review: submitted \(count) inline comments."
                    store.sendCurrentDraft()
                } else {
                    let formatted = store.planComments.map { "- \($0.body)" }.joined(separator: "\n")
                    store.composerDraftText = "Plan review feedback:\n\(formatted)"
                    store.sendCurrentDraft()
                    store.planComments = []
                }
                store.currentRoute = .chatAndComposer
            } label: {
                Text(lang.t("Send \(count) comments", "发送 \(count) 条评论"))
                    .font(.system(size: 15.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(canSendComments ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.accentPeriwinkle.opacity(0.4))
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)
            .disabled(!canSendComments)
            .accessibilityIdentifier("btn-plan-send-comments")
        }
    }
}
