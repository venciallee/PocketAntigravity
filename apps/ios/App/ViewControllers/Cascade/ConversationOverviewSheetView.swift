import SwiftUI
import AntigravityData

/// Native iOS Conversation Overview drawer aligned with Antigravity Browser:
/// surfaces only real conversation data on demand — Changed Files, user-visible Artifacts,
/// and linked GitHub Pull Requests — with a clean empty state when none are present.
public struct ConversationOverviewSheetView: View {
    @Bindable private var store: AntigravitySessionStore
    @Environment(\.dismiss) private var dismiss
    @State private var isRefreshing: Bool = false

    public init(store: AntigravitySessionStore) {
        self.store = store
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private struct ChangedFileEntry: Identifiable {
        let id: String
        let filePath: String
        let displayPath: String
        let additions: Int
        let deletions: Int
    }

    private var changedFiles: [ChangedFileEntry] {
        let diffs = store.isVerificationMode ? store.activeTurnDiffs : store.effectiveLiveTurnDiffs
        if !diffs.isEmpty {
            return diffs.map { diff in
                let display = FilePatchDiff.cleanDisplayFilePath(diff.filePath)
                return ChangedFileEntry(
                    id: diff.filePath,
                    filePath: diff.filePath,
                    displayPath: display,
                    additions: max(0, diff.additions),
                    deletions: max(0, diff.deletions)
                )
            }
        }
        return store.conversationOverview.modifiedFiles.map { file in
            ChangedFileEntry(
                id: file,
                filePath: file,
                displayPath: FilePatchDiff.cleanDisplayFilePath(file),
                additions: 0,
                deletions: 0
            )
        }
    }

    private var totalAdditions: Int {
        let sum = changedFiles.reduce(0) { $0 + $1.additions }
        return sum > 0 ? sum : max(0, store.conversationOverview.reviewAdditions)
    }

    private var totalDeletions: Int {
        let sum = changedFiles.reduce(0) { $0 + $1.deletions }
        return sum > 0 ? sum : max(0, store.conversationOverview.reviewDeletions)
    }

    private var visibleArtifacts: [ArtifactSnapshot] {
        let primary = store.activeArtifacts.filter(\.isUserVisibleArtifact)
        if !primary.isEmpty { return primary }
        return store.conversationOverview.artifacts.filter(\.isUserVisibleArtifact)
    }

    private var linkedPullRequests: [GitHubPullRequestInfo] {
        store.conversationOverview.pullRequests.map { store.resolvedPullRequest($0) }
    }

    private var hasAnyOverviewContent: Bool {
        !changedFiles.isEmpty || !visibleArtifacts.isEmpty || !linkedPullRequests.isEmpty
    }

    public var body: some View {
        NavigationStack {
            Group {
                if !hasAnyOverviewContent && isRefreshing {
                    VStack(spacing: 12) {
                        ProgressView()
                            .tint(AntigravityTheme.accentPeriwinkle)
                        Text(lang.t("Loading overview…", "正在加载对话概览…"))
                            .font(.system(size: 13.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if !hasAnyOverviewContent {
                    emptyOverviewState
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 16) {
                            if !changedFiles.isEmpty {
                                changedFilesCard
                            }
                            if !visibleArtifacts.isEmpty {
                                artifactsCard
                            }
                            if !linkedPullRequests.isEmpty {
                                pullRequestsCard
                            }
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 12)
                    }
                }
            }
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            .navigationTitle(lang.t("Conversation Overview", "对话概览"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(lang.t("Done", "完成")) {
                        store.presentedSheet = nil
                        dismiss()
                    }
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                }
            }
            .task {
                guard !store.isVerificationMode else { return }
                isRefreshing = true
                defer { isRefreshing = false }
                await store.refreshConversationOverview()
            }
        }
        .accessibilityIdentifier("sheet_conversation_overview")
    }

    private var emptyOverviewState: some View {
        VStack(spacing: 10) {
            Image(systemName: "sidebar.right")
                .font(.system(size: 32, weight: .light))
                .foregroundStyle(AntigravityTheme.inkMuted)
            Text(lang.t("Nothing to review yet", "暂无可概览内容"))
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
            Text(lang.t(
                "Changed files, artifacts, and linked pull requests from this conversation will appear here.",
                "当前对话中修改的文件、生成的产物和关联的 Pull Request 会显示在这里。"
            ))
            .font(.system(size: 13.5))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 28)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityIdentifier("overview-empty-state")
    }

    private var changedFilesCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Label(
                    lang.t("Changed Files (\(changedFiles.count))", "变更文件 (\(changedFiles.count))"),
                    systemImage: "doc.text.magnifyingglass"
                )
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)

                Spacer(minLength: 4)

                if totalAdditions > 0 || totalDeletions > 0 {
                    HStack(spacing: 5) {
                        Text("+\(totalAdditions)")
                            .foregroundStyle(AntigravityTheme.statusDone)
                        Text("-\(totalDeletions)")
                            .foregroundStyle(AntigravityTheme.statusError)
                    }
                    .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                }
            }

            VStack(alignment: .leading, spacing: 6) {
                ForEach(changedFiles) { file in
                    Button {
                        store.presentedSheet = .fileDiffPreview(filePath: file.filePath, stepIndex: nil)
                    } label: {
                        HStack(spacing: 8) {
                            AntigravityFileIconView(path: file.filePath, size: 18)
                            Text(file.displayPath)
                                .font(.system(size: 12.5, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkLabel)
                                .lineLimit(1)
                                .truncationMode(.middle)
                            Spacer(minLength: 6)
                            if file.additions > 0 || file.deletions > 0 {
                                HStack(spacing: 4) {
                                    if file.additions > 0 {
                                        Text("+\(file.additions)")
                                            .foregroundStyle(AntigravityTheme.statusDone)
                                    }
                                    if file.deletions > 0 {
                                        Text("-\(file.deletions)")
                                            .foregroundStyle(AntigravityTheme.statusError)
                                    }
                                }
                                .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                            }
                            Image(systemName: "chevron.right")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .background(AntigravityTheme.surfaceElevated, in: RoundedRectangle(cornerRadius: 11))
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }

            Button {
                store.presentedSheet = nil
                store.activeRoute = .turnDiffReview
            } label: {
                Text(lang.t("View All Changed Files", "查看全部变更文件"))
                    .font(.system(size: 13.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .frame(maxWidth: .infinity)
                    .frame(minHeight: 40)
                    .background(AntigravityTheme.accentPeriwinkle, in: RoundedRectangle(cornerRadius: 12))
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-overview-open-diff-review")
        }
        .padding(14)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(AntigravityTheme.glassHairline, lineWidth: 1))
    }

    private var artifactsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label(
                lang.t("Artifacts (\(visibleArtifacts.count))", "产物 (\(visibleArtifacts.count))"),
                systemImage: "doc.richtext"
            )
            .font(.system(size: 14, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkReading)

            ForEach(visibleArtifacts) { artifact in
                Button {
                    store.selectedArtifactPath = artifact.artifactPath
                    store.presentedSheet = .richArtifactViewer(artifactPath: artifact.artifactPath)
                } label: {
                    HStack(spacing: 10) {
                        AntigravityFileIconView(path: artifact.artifactPath, size: 18)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(artifact.title)
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)
                            Text(FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath))
                                .font(.system(size: 11, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .truncationMode(.middle)
                        }
                        Spacer(minLength: 6)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                    .padding(10)
                    .background(AntigravityTheme.surfaceElevated, in: RoundedRectangle(cornerRadius: 12))
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(14)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(AntigravityTheme.glassHairline, lineWidth: 1))
    }

    private var pullRequestsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label(
                lang.t("Pull Requests (\(linkedPullRequests.count))", "拉取请求 (\(linkedPullRequests.count))"),
                systemImage: "arrow.triangle.pull"
            )
            .font(.system(size: 14, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkReading)

            ForEach(linkedPullRequests) { pr in
                let dotColor: Color = {
                    switch pr.state {
                    case .open: return AntigravityTheme.statusDone
                    case .merged: return AntigravityTheme.statusMerged
                    case .closed: return AntigravityTheme.statusError
                    case .draft, .unknown: return AntigravityTheme.inkSecondary
                    }
                }()
                let detailLine: String = {
                    if pr.checksSummary.isEmpty {
                        return pr.title
                    }
                    return "\(pr.title) · \(pr.checksSummary)"
                }()
                HStack(spacing: 10) {
                    Circle()
                        .fill(dotColor)
                        .frame(width: 8, height: 8)
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 6) {
                            Text("\(pr.ownerRepo) #\(pr.number)")
                                .font(.system(size: 13, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                            if pr.state != .unknown {
                                Text(pr.state.rawValue.uppercased())
                                    .font(.system(size: 9.5, weight: .bold))
                                    .padding(.horizontal, 5)
                                    .padding(.vertical, 1.5)
                                    .background(dotColor.opacity(0.18), in: Capsule())
                                    .foregroundStyle(dotColor)
                            }
                        }
                        Text(detailLine)
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    if let url = URL(string: pr.url) {
                        Link(destination: url) {
                            Image(systemName: "arrow.up.right.square")
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        }
                        .simultaneousGesture(TapGesture().onEnded {
                            store.markPullRequestOpenedExternally(pr)
                        })
                    }
                }
                .padding(10)
                .background(AntigravityTheme.surfaceElevated, in: RoundedRectangle(cornerRadius: 12))
            }
        }
        .padding(14)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(AntigravityTheme.glassHairline, lineWidth: 1))
    }
}
