import SwiftUI
import AntigravityData

/// State `UE12_TURN_DIFF_REVIEW`: Turn Diff Line-Level Review & Comment Composer (`iOS · Turn Diff 行级审查`).
/// Verification mode (`store.isVerificationMode`) preserves the canonical UE12 fixture contract 1:1.
/// Live mode renders real conversation diffs (from `GetTurnDiff` or trajectory `codeAction` fallback),
/// folds compare-mode controls behind the top-right filter button, hides redundant turn chips when <= 1 turn,
/// keeps inline line comments collapsed until a line is tapped, and never falls back to demo mock data.
public struct TurnDiffReviewViewController: View {
    private enum DiffRowKind {
        case context
        case addition
        case deletion
        case selectedAddition
    }

    private struct DiffCodeRowSpec: Identifiable {
        let id: String
        let lineNumLabel: String
        let prefixSymbol: String
        let codePrefix: String
        let emphasizedSpan: String?
        let codeSuffix: String
        let kind: DiffRowKind
    }

    private struct DiffFilePageSpec {
        let filePath: String
        let additions: Int
        let deletions: Int
    }

    @Bindable public var store: AntigravitySessionStore

    @State private var showCompareModeBar: Bool = false
    @State private var selectedTurnPill: String = "Turn 3 · latest"
    @State private var selectedLiveTurn: Int = 0
    @State private var currentFileIndex: Int = 0
    @State private var isLine29CommentOpen: Bool = true
    @State private var line29CommentText: String = "Use l.clock.Now() — the plan says to inject the clock so tests can control time."
    @State private var selectedLiveCommentLineNumber: Int? = nil
    @State private var liveCommentDraft: String = ""
    @State private var isFileViewed: Bool = false

    private let verificationFiles: [DiffFilePageSpec] = [
        DiffFilePageSpec(filePath: "middleware/ratelimit.go", additions: 96, deletions: 4),
        DiffFilePageSpec(filePath: "internal/router/transfers.go", additions: 18, deletions: 6),
        DiffFilePageSpec(filePath: "middleware/ratelimit_test.go", additions: 10, deletions: 2),
        DiffFilePageSpec(filePath: "load/transfers.txt", additions: 4, deletions: 2)
    ]

    private let upperRows: [DiffCodeRowSpec] = [
        DiffCodeRowSpec(id: "18", lineNumLabel: "18", prefixSymbol: " ", codePrefix: "type bucket struct {", emphasizedSpan: nil, codeSuffix: "", kind: .context),
        DiffCodeRowSpec(id: "19", lineNumLabel: "19", prefixSymbol: " ", codePrefix: "    tokens float64", emphasizedSpan: nil, codeSuffix: "", kind: .context),
        DiffCodeRowSpec(id: "20", lineNumLabel: "20", prefixSymbol: " ", codePrefix: "    last   time.Time", emphasizedSpan: nil, codeSuffix: "", kind: .context),
        DiffCodeRowSpec(id: "21", lineNumLabel: "21", prefixSymbol: "+", codePrefix: "    mu     sync.Mutex", emphasizedSpan: nil, codeSuffix: "", kind: .addition),
        DiffCodeRowSpec(id: "22", lineNumLabel: "22", prefixSymbol: " ", codePrefix: "}", emphasizedSpan: nil, codeSuffix: "", kind: .context),
        DiffCodeRowSpec(id: "23", lineNumLabel: "23", prefixSymbol: " ", codePrefix: "", emphasizedSpan: nil, codeSuffix: "", kind: .context),
        DiffCodeRowSpec(id: "24-del", lineNumLabel: "24", prefixSymbol: "-", codePrefix: "const ttl = ", emphasizedSpan: "5 * time.Minute", codeSuffix: "", kind: .deletion),
        DiffCodeRowSpec(id: "24-add", lineNumLabel: "24", prefixSymbol: "+", codePrefix: "const ttl = ", emphasizedSpan: "cfg.BucketTTL", codeSuffix: "", kind: .addition),
        DiffCodeRowSpec(id: "25", lineNumLabel: "25", prefixSymbol: " ", codePrefix: "", emphasizedSpan: nil, codeSuffix: "", kind: .context),
        DiffCodeRowSpec(id: "26", lineNumLabel: "26", prefixSymbol: " ", codePrefix: "func (l *Limiter) Allow(tenant string) bool {", emphasizedSpan: nil, codeSuffix: "", kind: .context),
        DiffCodeRowSpec(id: "27", lineNumLabel: "27", prefixSymbol: "+", codePrefix: "    b := l.bucketFor(tenant)", emphasizedSpan: nil, codeSuffix: "", kind: .addition),
        DiffCodeRowSpec(id: "28", lineNumLabel: "28", prefixSymbol: "+", codePrefix: "    b.mu.Lock(); defer b.mu.Unlock()", emphasizedSpan: nil, codeSuffix: "", kind: .addition)
    ]

    private let lowerRows: [DiffCodeRowSpec] = [
        DiffCodeRowSpec(id: "30", lineNumLabel: "30", prefixSymbol: "+", codePrefix: "    elapsed := now.Sub(b.last).Seconds()", emphasizedSpan: nil, codeSuffix: "", kind: .addition),
        DiffCodeRowSpec(id: "31", lineNumLabel: "31", prefixSymbol: "+", codePrefix: "    b.tokens = min(l.burst, b.tokens+elapsed*l.rate)", emphasizedSpan: nil, codeSuffix: "", kind: .addition)
    ]

    public init(store: AntigravitySessionStore) {
        self.store = store
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isVerify: Bool { store.isVerificationMode }

    private func localizedTurnPillLabel(_ canonical: String) -> String {
        switch canonical {
        case "Turn 1": return lang.t("Turn 1", "第 1 轮")
        case "Turn 2": return lang.t("Turn 2", "第 2 轮")
        case "Turn 3 · latest": return lang.t("Turn 3 · latest", "第 3 轮 · 最新")
        case "All": return lang.t("All", "全部")
        default: return canonical
        }
    }

    private var allLiveDiffs: [FilePatchDiff] {
        guard !isVerify else { return [] }
        return store.effectiveLiveTurnDiffs
    }

    private var availableLiveTurns: [Int] {
        Array(Set(allLiveDiffs.map(\.turnNumber))).sorted()
    }

    private var displayedLiveDiffs: [FilePatchDiff] {
        guard !isVerify else { return [] }
        if selectedLiveTurn > 0 && availableLiveTurns.count > 1 {
            let filtered = allLiveDiffs.filter { $0.turnNumber == selectedLiveTurn }
            if !filtered.isEmpty { return filtered }
        }
        return allLiveDiffs
    }

    private var activeLiveDiff: FilePatchDiff? {
        guard !isVerify, !displayedLiveDiffs.isEmpty else { return nil }
        let idx = min(max(0, currentFileIndex), displayedLiveDiffs.count - 1)
        return displayedLiveDiffs[idx]
    }

    private var activeFile: DiffFilePageSpec? {
        if let live = activeLiveDiff {
            return DiffFilePageSpec(filePath: live.filePath, additions: live.additions, deletions: live.deletions)
        }
        guard isVerify else { return nil }
        return verificationFiles[currentFileIndex % verificationFiles.count]
    }

    private var headerSubtitle: String {
        if isVerify {
            return "Add rate limiter to /transfers"
        }
        let title = store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return title.isEmpty ? lang.t("Changed files", "变更文件") : title
    }

    private var hasAnyDiffsToActOn: Bool {
        isVerify || !displayedLiveDiffs.isEmpty
    }

    private var shouldShowHunkHeaderBar: Bool {
        if isVerify { return true }
        guard let live = activeLiveDiff else { return false }
        return !live.hunkHeader.isEmpty || store.isCapabilitySupportedOnActiveHost(.turnDiff)
    }

    public var body: some View {
        VStack(spacing: 0) {
            topNavigationBar

            if showCompareModeBar {
                liveCompareModeAndGitBar
                    .padding(.horizontal, 14)
                    .padding(.top, 4)
            }

            if isVerify {
                turnSelectorStrip
                    .padding(.horizontal, 14)
                    .padding(.top, 4)
            } else if availableLiveTurns.count > 1 {
                liveTurnSelectorStrip
                    .padding(.horizontal, 14)
                    .padding(.top, 4)
            }

            if activeFile != nil {
                filePagerCard
                    .padding(.horizontal, 14)
                    .padding(.top, 8)
                    .padding(.bottom, 8)
            }

            if shouldShowHunkHeaderBar {
                hunkHeaderBar
            }

            if isVerify {
                verificationDiffBody
            } else if let liveDiff = activeLiveDiff {
                liveDiffBody(liveDiff)
            } else if store.isLoadingTurnDiffs {
                VStack(spacing: 12) {
                    ProgressView()
                        .tint(AntigravityTheme.accentPeriwinkle)
                    Text(lang.t("Loading file changes…", "正在加载文件变更…"))
                        .font(.system(size: 13.5))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                liveEmptyDiffState
            }

            if hasAnyDiffsToActOn {
                Divider()
                    .overlay(AntigravityTheme.subtleDivider)

                bottomReviewActionBar
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
            }
        }
        .background(AntigravityTheme.canvasObsidian)
        .onAppear {
            if !isVerify {
                store.hydrateLiveTurnDiffsFromStepsIfEmpty()
            }
            syncFileIndexFromStore()
        }
        .onChange(of: store.selectedDiffFileIndex) { _, _ in
            syncFileIndexFromStore()
        }
        .onChange(of: store.activeTurnDiffs.count) { _, _ in
            syncFileIndexFromStore()
        }
        .task {
            if !isVerify {
                store.hydrateLiveTurnDiffsFromStepsIfEmpty()
                syncFileIndexFromStore()
                await store.loadLiveArtifactsAndDiffs()
                syncFileIndexFromStore()
            }
        }
    }

    private func syncFileIndexFromStore() {
        guard !isVerify else { return }
        let list = displayedLiveDiffs
        guard !list.isEmpty else {
            currentFileIndex = 0
            return
        }
        if let pendingPath = store.pendingSelectedDiffFilePath,
           let matched = list.firstIndex(where: { FilePatchDiff.matchesFilePath($0.filePath, pendingPath) }) {
            currentFileIndex = matched
            store.selectedDiffFileIndex = matched
            store.pendingSelectedDiffFilePath = nil
            return
        }
        let clamped = min(max(0, store.selectedDiffFileIndex), list.count - 1)
        currentFileIndex = clamped
    }

    private func selectFileIndex(_ newIndex: Int) {
        currentFileIndex = newIndex
        selectedLiveCommentLineNumber = nil
        if !isVerify, let live = activeLiveDiff,
           let storeIdx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == live.filePath }) {
            store.selectedDiffFileIndex = storeIdx
        } else {
            store.selectedDiffFileIndex = newIndex
        }
    }

    private var verificationDiffBody: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(upperRows) { row in
                    diffStaticRowView(row)
                }

                // Interactive Selected Line 29 (`diff-line-29`)
                Button {
                    withAnimation(.easeInOut(duration: 0.16)) {
                        isLine29CommentOpen.toggle()
                    }
                } label: {
                    HStack(spacing: 8) {
                        Text("29")
                            .font(.system(size: 12, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                            .frame(width: 24, alignment: .trailing)

                        Text("+")
                            .font(.system(size: 12.5, weight: .bold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.statusDone)
                            .frame(width: 12)

                        Text("    now := time.Now()")
                            .font(.system(size: 12.5, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)

                        Spacer()
                    }
                    .padding(.horizontal, 12)
                    .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    .background(AntigravityTheme.surfaceSelectionTint)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("diff-line-29")

                // Inline `Comment on line 29` Composer Card (`line-comment-composer`)
                if isLine29CommentOpen {
                    inlineLine29ComposerCard
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                }

                ForEach(lowerRows) { row in
                    diffStaticRowView(row)
                }
            }
        }
    }

    private func liveDiffBody(_ liveDiff: FilePatchDiff) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if liveDiff.lines.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "doc.badge.gearshape")
                            .font(.system(size: 24))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                        Text(
                            lang.t(
                                "Patch lines were not returned by this host for \(liveDiff.filePath).",
                                "当前主机未返回 \(liveDiff.filePath) 的逐行变更内容。"
                            )
                        )
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 36)
                    .padding(.horizontal, 20)
                } else {
                    ForEach(liveDiff.lines) { line in
                        if line.kind == .hunkHeader {
                            HStack {
                                Text(line.text)
                                    .font(.system(size: 11.5, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                Spacer()
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 6)
                            .background(AntigravityTheme.surfaceCodeBlock)
                        } else {
                            let lineNum = line.displayLineNumber
                            let isSelected = lineNum != nil && lineNum == selectedLiveCommentLineNumber
                            liveDiffLineRow(line, filePath: liveDiff.filePath, isSelected: isSelected)

                            if isSelected, let targetLine = lineNum {
                                liveInlineCommentComposerCard(filePath: liveDiff.filePath, lineNumber: targetLine)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 8)
                            }
                        }
                    }
                }

                if store.isCapabilitySupportedOnActiveHost(.gitVcs) {
                    liveGitCommitCard
                        .padding(14)
                }
            }
        }
    }

    private var liveEmptyDiffState: some View {
        VStack(spacing: 12) {
            Image(systemName: "doc.text.magnifyingglass")
                .font(.system(size: 30))
                .foregroundStyle(AntigravityTheme.inkMuted)
            Text(lang.t("No file changes to review", "暂无可审查的文件变更"))
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
            Text(
                lang.t(
                    "Code edits made during this conversation will appear here.",
                    "当前对话中的代码更改会显示在这里。"
                )
            )
            .font(.system(size: 13))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 32)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityIdentifier("diff-empty-state")
    }

    private var liveCompareModeAndGitBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(DiffCompareMode.allCases) { mode in
                    let isSelected = store.diffCompareMode == mode
                    Button {
                        store.setDiffCompareMode(mode)
                    } label: {
                        Text(mode.localizedTitle(for: lang))
                            .font(.system(size: 11.5, weight: isSelected ? .bold : .medium))
                            .foregroundStyle(isSelected ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.inkSecondary)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(isSelected ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfacePill, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("diff-compare-\(mode.rawValue.lowercased().replacingOccurrences(of: " ", with: "-"))")
                }

                if let live = activeLiveDiff, store.isCapabilitySupportedOnActiveHost(.gitVcs) {
                    Button {
                        store.toggleStageDiffFile(at: currentFileIndex)
                    } label: {
                        Label(
                            live.isStaged ? lang.t("Unstage", "取消暂存") : lang.t("Stage", "暂存"),
                            systemImage: live.isStaged ? "minus.circle" : "plus.circle"
                        )
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(live.isStaged ? AntigravityTheme.statusDone : AntigravityTheme.inkReading)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(AntigravityTheme.surfacePill, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-git-stage-toggle")

                    Button {
                        store.discardDiffFile(at: currentFileIndex)
                    } label: {
                        Label(lang.t("Discard", "放弃更改"), systemImage: "arrow.uturn.backward")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.statusError)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(AntigravityTheme.statusError.opacity(0.14), in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-git-discard-file")
                }
            }
        }
    }

    private func liveDiffLineRow(_ line: DiffLine, filePath: String, isSelected: Bool) -> some View {
        let isAdd = line.kind == .addition
        let isDel = line.kind == .deletion
        let lineNum = line.displayLineNumber.map(String.init) ?? ""
        return Button {
            if let num = line.displayLineNumber {
                withAnimation(.easeInOut(duration: 0.16)) {
                    if selectedLiveCommentLineNumber == num {
                        selectedLiveCommentLineNumber = nil
                    } else {
                        selectedLiveCommentLineNumber = num
                        liveCommentDraft = ""
                    }
                }
            }
        } label: {
            HStack(spacing: 8) {
                Text(lineNum)
                    .font(.system(size: 11.5, design: .monospaced))
                    .foregroundStyle(
                        isSelected
                            ? AntigravityTheme.accentPeriwinkle
                            : (isDel ? AntigravityTheme.statusError : (isAdd ? AntigravityTheme.statusDone : AntigravityTheme.inkSecondary))
                    )
                    .frame(width: 28, alignment: .trailing)
                Text(isAdd ? "+" : (isDel ? "-" : " "))
                    .font(.system(size: 12, weight: .bold, design: .monospaced))
                    .foregroundStyle(isAdd ? AntigravityTheme.statusDone : (isDel ? AntigravityTheme.statusError : .clear))
                    .frame(width: 12)
                Text(line.text.isEmpty ? " " : line.text)
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.tail)
                Spacer(minLength: 4)
                if let num = line.displayLineNumber {
                    Button {
                        store.quoteDiffLinesToComposer(filePath: filePath, startLine: num, endLine: num, snippet: line.text)
                    } label: {
                        Image(systemName: "text.quote")
                            .font(.system(size: 11))
                            .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12)
            .frame(minHeight: isSelected ? 34 : 24)
            .background(
                isSelected
                    ? AntigravityTheme.surfaceSelectionTint
                    : (isAdd ? AntigravityTheme.surfaceDiffAdd : (isDel ? AntigravityTheme.surfaceDiffRemove : Color.clear))
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func liveInlineCommentComposerCard(filePath: String, lineNumber: Int) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(lang.t("Comment on line \(lineNumber)", "评论第 \(lineNumber) 行"))
                    .font(.system(size: 12.5, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Spacer()
                Button {
                    withAnimation(.easeInOut(duration: 0.16)) {
                        selectedLiveCommentLineNumber = nil
                    }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .buttonStyle(.plain)
            }

            TextField(
                lang.t("Write line review comment...", "输入行级审查评论…"),
                text: $liveCommentDraft,
                axis: .vertical
            )
            .lineLimit(1...4)
            .font(.system(size: 14.5))
            .foregroundStyle(AntigravityTheme.inkReading)

            HStack(spacing: 10) {
                Spacer()

                Button {
                    let text = liveCommentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !text.isEmpty else { return }
                    store.addDiffComment(filePath: filePath, lineNumber: lineNumber, text: text)
                    liveCommentDraft = ""
                    selectedLiveCommentLineNumber = nil
                } label: {
                    Text(lang.t("Add to review", "加入审查"))
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 16)
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .disabled(liveCommentDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                Button {
                    let text = liveCommentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !text.isEmpty else { return }
                    store.addDiffComment(filePath: filePath, lineNumber: lineNumber, text: text)
                    store.composerDraftText = "\(filePath):\(lineNumber) — \(text)"
                    store.sendCurrentDraft()
                    liveCommentDraft = ""
                    selectedLiveCommentLineNumber = nil
                    store.currentRoute = .chatAndComposer
                } label: {
                    Text(lang.t("Send to agent", "发送给代理"))
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .padding(.horizontal, 16)
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(AntigravityTheme.accentPeriwinkle)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .disabled(liveCommentDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
        .padding(12)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("line-comment-composer")
    }

    private var liveGitCommitCard: some View {
        let gitSupported = store.isCapabilitySupportedOnActiveHost(.gitVcs)
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label(lang.t("Git Commit & Push", "Git 提交与推送"), systemImage: "checkmark.seal")
                    .font(.system(size: 13.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Spacer()
                if let last = store.lastCommitResult {
                    Text("\(last.commitSha) · \(last.pushed ? lang.t("Pushed", "已推送") : lang.t("Local", "本地"))")
                        .font(.system(size: 11, weight: .semibold, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.statusDone)
                }
            }
            TextField(lang.t("Commit message...", "输入提交说明…"), text: $store.gitCommitDraft.message)
                .font(.system(size: 14))
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(10)
                .background(AntigravityTheme.surfaceSubtleBox, in: RoundedRectangle(cornerRadius: 10))
                .disabled(!gitSupported)
                .accessibilityIdentifier("input-git-commit-message")

            HStack(spacing: 12) {
                Toggle(lang.t("Include Unstaged", "包含未暂存"), isOn: $store.gitCommitDraft.includeUnstaged)
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .disabled(!gitSupported)
                Toggle(lang.t("Amend", "修订上次提交"), isOn: $store.gitCommitDraft.amend)
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .disabled(!gitSupported)
            }

            HStack(spacing: 10) {
                Button(lang.t("Commit", "提交")) {
                    Task { _ = await store.commitDiffChanges() }
                }
                .font(.system(size: 13.5, weight: .bold))
                .foregroundStyle(gitSupported ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.inkMuted)
                .frame(maxWidth: .infinity, minHeight: 40)
                .background(gitSupported ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfacePill, in: RoundedRectangle(cornerRadius: 12))
                .disabled(!gitSupported || store.gitCommitDraft.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                .accessibilityIdentifier("btn-git-commit")

                Button(lang.t("Push", "推送")) {
                    Task { _ = await store.pushCurrentDiffBranch() }
                }
                .font(.system(size: 13.5, weight: .semibold))
                .foregroundStyle(gitSupported ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted)
                .frame(maxWidth: .infinity, minHeight: 40)
                .background(AntigravityTheme.surfacePill, in: RoundedRectangle(cornerRadius: 12))
                .disabled(!gitSupported)
                .accessibilityIdentifier("btn-git-push")
            }
        }
        .padding(12)
        .background(AntigravityTheme.surfaceCard, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(AntigravityTheme.glassHairline, lineWidth: 1))
    }

    // MARK: - 1. Top Navigation Bar

    private var topNavigationBar: some View {
        HStack(spacing: 8) {
            Button {
                store.currentRoute = .chatAndComposer
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-back-from-diff")

            VStack(alignment: .leading, spacing: 2) {
                Text(lang.t("Review changes", "审查更改"))
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Text(headerSubtitle)
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }

            Spacer(minLength: 4)

            if hasAnyDiffsToActOn {
                Button {
                    if isVerify {
                        for f in verificationFiles {
                            store.acceptPatchFile(f.filePath)
                        }
                        store.currentRoute = .chatAndComposer
                    } else {
                        store.acceptAllTurnDiffs()
                    }
                } label: {
                    Text(lang.t("Accept all", "全部接受"))
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 14)
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(AntigravityTheme.surfacePill)
                        .overlay(
                            Capsule()
                                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                        )
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-accept-all-diffs")
            }

            Button {
                withAnimation(.easeInOut(duration: 0.16)) {
                    showCompareModeBar.toggle()
                }
            } label: {
                Image(systemName: "slider.horizontal.3")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(showCompareModeBar ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkLabel)
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-toggle-compare-mode")
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 2)
    }

    // MARK: - 2. Turn Selector Strip

    private var turnSelectorStrip: some View {
        let pills: [(label: String, testId: String)] = [
            ("Turn 1", "turn-pill-1"),
            ("Turn 2", "turn-pill-2"),
            ("Turn 3 · latest", "turn-pill-3-latest"),
            ("All", "turn-pill-all")
        ]

        return HStack(spacing: 8) {
            ForEach(pills, id: \.label) { item in
                let isSelected = selectedTurnPill == item.label
                Button {
                    selectedTurnPill = item.label
                } label: {
                    Text(localizedTurnPillLabel(item.label))
                        .font(.system(size: 13, weight: isSelected ? .bold : .medium))
                        .foregroundStyle(
                            isSelected
                                ? AntigravityTheme.pillActiveForeground
                                : AntigravityTheme.inkSecondary
                        )
                        .padding(.horizontal, 12)
                        .frame(minWidth: AntigravityTheme.minTouchTargetPt, minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(isSelected ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfacePill)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier(item.testId)
            }
            Spacer(minLength: 0)
        }
    }

    private var liveTurnSelectorStrip: some View {
        let latestTurn = availableLiveTurns.last ?? 1
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(availableLiveTurns, id: \.self) { turn in
                    let isSelected = selectedLiveTurn == turn
                    let label = turn == latestTurn
                        ? lang.t("Turn \(turn) · latest", "第 \(turn) 轮 · 最新")
                        : lang.t("Turn \(turn)", "第 \(turn) 轮")
                    Button {
                        selectedLiveTurn = turn
                        currentFileIndex = 0
                        selectedLiveCommentLineNumber = nil
                    } label: {
                        Text(label)
                            .font(.system(size: 12.5, weight: isSelected ? .bold : .medium))
                            .foregroundStyle(
                                isSelected
                                    ? AntigravityTheme.pillActiveForeground
                                    : AntigravityTheme.inkSecondary
                            )
                            .padding(.horizontal, 12)
                            .frame(minHeight: 36)
                            .background(isSelected ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfacePill)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }

                let isAllSelected = selectedLiveTurn == 0
                Button {
                    selectedLiveTurn = 0
                    currentFileIndex = 0
                    selectedLiveCommentLineNumber = nil
                } label: {
                    Text(lang.t("All", "全部"))
                        .font(.system(size: 12.5, weight: isAllSelected ? .bold : .medium))
                        .foregroundStyle(
                            isAllSelected
                                ? AntigravityTheme.pillActiveForeground
                                : AntigravityTheme.inkSecondary
                        )
                        .padding(.horizontal, 12)
                        .frame(minHeight: 36)
                        .background(isAllSelected ? AntigravityTheme.pillActiveBackground : AntigravityTheme.surfacePill)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
        }
    }

    // MARK: - 3. File Pager Card

    private var filePagerCard: some View {
        let totalCount = max(1, isVerify ? verificationFiles.count : displayedLiveDiffs.count)
        let displayIndex = min(currentFileIndex + 1, totalCount)
        let canPage = totalCount > 1
        let file = activeFile ?? DiffFilePageSpec(filePath: "", additions: 0, deletions: 0)
        return HStack {
            Button {
                selectFileIndex((currentFileIndex - 1 + totalCount) % totalCount)
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(canPage ? AntigravityTheme.inkSecondary : AntigravityTheme.inkMuted.opacity(0.35))
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
            }
            .buttonStyle(.plain)
            .disabled(!canPage)

            Spacer()

            VStack(spacing: 2) {
                HStack(spacing: 6) {
                    if let live = activeLiveDiff {
                        Text(live.statusLetter.rawValue)
                            .font(.system(size: 10.5, weight: .bold, design: .monospaced))
                            .foregroundStyle(live.statusLetter == .deleted ? AntigravityTheme.statusError : AntigravityTheme.accentPeriwinkle)
                            .padding(.horizontal, 5)
                            .padding(.vertical, 1)
                            .background(AntigravityTheme.surfacePill, in: RoundedRectangle(cornerRadius: 4))
                    }
                    Text(file.filePath)
                        .font(.system(size: 14, weight: .semibold, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .truncationMode(.middle)
                }

                HStack(spacing: 4) {
                    Text(lang.t("File \(displayIndex) of \(totalCount) ·", "第 \(displayIndex)/\(totalCount) 个文件 ·"))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Text("+\(file.additions)")
                        .foregroundStyle(AntigravityTheme.statusDone)
                    Text("-\(file.deletions)")
                        .foregroundStyle(AntigravityTheme.statusError)
                }
                .font(.system(size: 12))
            }

            Spacer()

            Button {
                selectFileIndex((currentFileIndex + 1) % totalCount)
            } label: {
                Image(systemName: "chevron.right")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(canPage ? AntigravityTheme.inkSecondary : AntigravityTheme.inkMuted.opacity(0.35))
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
            }
            .buttonStyle(.plain)
            .disabled(!canPage)
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 4)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("file-pager-card")
    }

    // MARK: - 4. Hunk Header Bar

    private var hunkHeaderBar: some View {
        let headerText = isVerify ? "@@ -18,9 +18,27 @@ Allow" : (activeLiveDiff?.hunkHeader ?? "")
        let canRevertHunk = isVerify || store.isCapabilitySupportedOnActiveHost(.turnDiff)
        return HStack {
            Text(headerText)
                .font(.system(size: 12, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.tail)

            Spacer()

            if canRevertHunk {
                Button {
                    if !isVerify, let live = activeLiveDiff {
                        if let idx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == live.filePath }) {
                            store.selectedDiffFileIndex = idx
                        }
                        store.revertCurrentDiffHunk()
                    } else if let file = activeFile {
                        store.composerDraftText = "Revert hunk \(headerText) in \(file.filePath)"
                    }
                } label: {
                    Text(lang.t("Revert hunk", "还原此块"))
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 10)
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-revert-hunk")
            }
        }
        .padding(.leading, 14)
        .padding(.trailing, 8)
        .frame(minHeight: 36)
        .background(AntigravityTheme.surfaceCodeBlock)
        .overlay(alignment: .top) {
            Divider().overlay(AntigravityTheme.subtleDivider)
        }
        .overlay(alignment: .bottom) {
            Divider().overlay(AntigravityTheme.subtleDivider)
        }
    }

    // MARK: - 5. Verification Static Diff Rows & Word-Level Emphasis

    private func diffStaticRowView(_ row: DiffCodeRowSpec) -> some View {
        HStack(spacing: 8) {
            Text(row.lineNumLabel)
                .font(.system(size: 11.5, design: .monospaced))
                .foregroundStyle(
                    row.kind == .deletion
                        ? AntigravityTheme.statusError.opacity(0.85)
                        : (row.kind == .addition ? AntigravityTheme.statusDone.opacity(0.85) : AntigravityTheme.inkSecondary)
                )
                .frame(width: 24, alignment: .trailing)

            Text(row.prefixSymbol)
                .font(.system(size: 12, weight: .semibold, design: .monospaced))
                .foregroundStyle(
                    row.kind == .deletion
                        ? AntigravityTheme.statusError
                        : (row.kind == .addition ? AntigravityTheme.statusDone : .clear)
                )
                .frame(width: 12)

            HStack(spacing: 0) {
                Text(row.codePrefix)
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)

                if let span = row.emphasizedSpan {
                    Text(span)
                        .font(.system(size: 12, weight: .medium, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 3)
                        .background(
                            row.kind == .deletion
                                ? AntigravityTheme.statusError.opacity(0.28)
                                : AntigravityTheme.statusDone.opacity(0.28)
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 3, style: .continuous))
                }

                if !row.codeSuffix.isEmpty {
                    Text(row.codeSuffix)
                        .font(.system(size: 12, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
            }

            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12)
        .frame(height: 19)
        .background(
            row.kind == .addition
                ? AntigravityTheme.surfaceDiffAdd
                : (row.kind == .deletion ? AntigravityTheme.surfaceDiffRemove : Color.clear)
        )
    }

    // MARK: - 6. Verification Inline `Comment on line 29` Composer Card

    private var inlineLine29ComposerCard: some View {
        let targetPath = activeFile?.filePath ?? "middleware/ratelimit.go"
        return VStack(alignment: .leading, spacing: 10) {
            Text(lang.t("Comment on line 29", "评论第 29 行"))
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)

            TextField(
                lang.t("Write line review comment...", "输入行级审查评论…"),
                text: $line29CommentText,
                axis: .vertical
            )
            .lineLimit(1...3)
            .font(.system(size: 14.5))
            .foregroundStyle(AntigravityTheme.inkReading)

            HStack(spacing: 10) {
                Spacer()

                Button {
                    store.addDiffComment(
                        filePath: targetPath,
                        lineNumber: 29,
                        text: line29CommentText
                    )
                    isLine29CommentOpen = false
                } label: {
                    Text(lang.t("Add to review", "加入审查"))
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 16)
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-add-to-review")

                Button {
                    store.addDiffComment(
                        filePath: targetPath,
                        lineNumber: 29,
                        text: line29CommentText
                    )
                    store.composerDraftText = "\(targetPath):29 — \(line29CommentText)"
                    store.sendCurrentDraft()
                    store.currentRoute = .chatAndComposer
                } label: {
                    Text(lang.t("Send to agent", "发送给代理"))
                        .font(.system(size: 13.5, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        .padding(.horizontal, 16)
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                        .background(AntigravityTheme.accentPeriwinkle)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-send-to-agent")
            }
        }
        .padding(12)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("line-comment-composer")
    }

    // MARK: - 7. Bottom Review Action Bar

    private var bottomReviewActionBar: some View {
        let viewed = isVerify ? isFileViewed : (activeLiveDiff?.isReviewed ?? false)
        return HStack(spacing: 10) {
            Button {
                if isVerify {
                    isFileViewed.toggle()
                } else if let live = activeLiveDiff,
                          let idx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == live.filePath }) {
                    store.selectedDiffFileIndex = idx
                    store.toggleDiffFileViewed()
                }
            } label: {
                HStack(spacing: 8) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 5, style: .continuous)
                            .fill(viewed ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfaceInput)
                            .overlay(
                                RoundedRectangle(cornerRadius: 5, style: .continuous)
                                    .stroke(
                                        viewed
                                            ? AntigravityTheme.accentPeriwinkle
                                            : AntigravityTheme.inkSecondary.opacity(0.55),
                                        lineWidth: 1.2
                                    )
                            )
                            .frame(width: 20, height: 20)
                        if viewed {
                            Image(systemName: "checkmark")
                                .font(.system(size: 11, weight: .bold))
                                .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                        }
                    }

                    Text(lang.t("Viewed", "已查看"))
                        .font(.system(size: 14.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkLabel)
                }
                .frame(minWidth: AntigravityTheme.minTouchTargetPt, minHeight: AntigravityTheme.minTouchTargetPt)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("checkbox-viewed")

            Spacer()

            Button {
                if isVerify, let file = activeFile {
                    store.composerDraftText = "Please revert \(file.filePath)."
                    store.sendCurrentDraft()
                    store.currentRoute = .chatAndComposer
                } else if let live = activeLiveDiff {
                    if let idx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == live.filePath }) {
                        store.selectedDiffFileIndex = idx
                        store.revertCurrentDiffFile()
                    }
                }
            } label: {
                Text(lang.t("Revert file", "还原文件"))
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, 18)
                    .frame(minHeight: 48)
                    .background(AntigravityTheme.surfacePill)
                    .overlay(
                        Capsule()
                            .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-revert-file")

            Button {
                if isVerify, let file = activeFile {
                    store.acceptPatchFile(file.filePath)
                    isFileViewed = true
                } else if let live = activeLiveDiff {
                    store.acceptPatchFile(live.filePath)
                    syncFileIndexFromStore()
                }
            } label: {
                Text(lang.t("Accept file", "接受文件"))
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkOnPrimaryCTA)
                    .padding(.horizontal, 20)
                    .frame(minHeight: 48)
                    .background(AntigravityTheme.accentPeriwinkle)
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-accept-file")
        }
    }
}
