import SwiftUI
import AntigravityData

/// State `UE12_TURN_DIFF_REVIEW`: Minimalist Changed Files & Unified Diff view aligned with
/// Antigravity Web/Browser ("Make Things Simple and Safe").
///
/// Surfaces only real-protocol capabilities:
/// - Compact top bar (`Changed files` + conversation title + total `+N -M` pill, plus optional
///   live-only `⋯` -> `Revert file` with confirmation when the active host supports `.turnDiff`).
/// - Horizontal changed-file pill strip + slim full-path bar.
/// - Full-viewport unified syntax-highlighted code diff with word-level emphasis.
/// - On-demand inline line comment composer (collapsed by default; tap any line to ask the agent
///   directly via `SendUserCascadeMessage`).
public struct TurnDiffReviewViewController: View {
    private enum DiffRowKind {
        case context
        case addition
        case deletion
    }

    private struct DiffCodeRowSpec: Identifiable {
        let id: String
        let lineNumber: Int?
        let lineNumLabel: String
        let prefixSymbol: String
        let text: String
        let emphasizedSpan: String?
        let kind: DiffRowKind
    }

    private struct DiffFilePageSpec: Identifiable {
        let id: String
        let filePath: String
        let additions: Int
        let deletions: Int
        let hunkHeader: String
        let rows: [DiffCodeRowSpec]

        var shortName: String {
            let base = (filePath as NSString).lastPathComponent
            return base.isEmpty ? filePath : base
        }
    }

    @Bindable public var store: AntigravitySessionStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme

    @State private var currentFileIndex: Int = 0
    @State private var selectedCommentLineNumber: Int? = nil
    @State private var commentDraft: String = ""
    @State private var showRevertConfirmation: Bool = false
    /// `false` until the first load pass ends, so the first frame shows a skeleton, not "No changed files".
    @State private var hasFinishedInitialLoad: Bool = false

    private static let verificationLine29DefaultDraft =
        "Use l.clock.Now() — inject the clock so tests stay deterministic."

    private let verificationFiles: [DiffFilePageSpec] = [
        DiffFilePageSpec(
            id: "middleware/ratelimit.go",
            filePath: "middleware/ratelimit.go",
            additions: 96,
            deletions: 4,
            hunkHeader: "@@ -18,9 +18,27 @@ Allow",
            rows: [
                DiffCodeRowSpec(id: "18", lineNumber: 18, lineNumLabel: "18", prefixSymbol: " ", text: "type bucket struct {", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "19", lineNumber: 19, lineNumLabel: "19", prefixSymbol: " ", text: "    tokens float64", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "20", lineNumber: 20, lineNumLabel: "20", prefixSymbol: " ", text: "    last   time.Time", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "21", lineNumber: 21, lineNumLabel: "21", prefixSymbol: "+", text: "    mu     sync.Mutex", emphasizedSpan: "sync.Mutex", kind: .addition),
                DiffCodeRowSpec(id: "22", lineNumber: 22, lineNumLabel: "22", prefixSymbol: " ", text: "}", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "23", lineNumber: 23, lineNumLabel: "23", prefixSymbol: " ", text: "", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "24-del", lineNumber: 24, lineNumLabel: "24", prefixSymbol: "-", text: "const ttl = 5 * time.Minute", emphasizedSpan: "5 * time.Minute", kind: .deletion),
                DiffCodeRowSpec(id: "24-add", lineNumber: 24, lineNumLabel: "24", prefixSymbol: "+", text: "const ttl = cfg.BucketTTL", emphasizedSpan: "cfg.BucketTTL", kind: .addition),
                DiffCodeRowSpec(id: "25", lineNumber: 25, lineNumLabel: "25", prefixSymbol: " ", text: "", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "26", lineNumber: 26, lineNumLabel: "26", prefixSymbol: " ", text: "func (l *Limiter) Allow(tenant string) bool {", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "27", lineNumber: 27, lineNumLabel: "27", prefixSymbol: "+", text: "    b := l.bucketFor(tenant)", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "28", lineNumber: 28, lineNumLabel: "28", prefixSymbol: "+", text: "    b.mu.Lock(); defer b.mu.Unlock()", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "29", lineNumber: 29, lineNumLabel: "29", prefixSymbol: "+", text: "    now := time.Now()", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "30", lineNumber: 30, lineNumLabel: "30", prefixSymbol: "+", text: "    elapsed := now.Sub(b.last).Seconds()", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "31", lineNumber: 31, lineNumLabel: "31", prefixSymbol: "+", text: "    b.tokens = min(l.burst, b.tokens+elapsed*l.rate)", emphasizedSpan: nil, kind: .addition)
            ]
        ),
        DiffFilePageSpec(
            id: "router/transfers.go",
            filePath: "router/transfers.go",
            additions: 18,
            deletions: 6,
            hunkHeader: "@@ -42,8 +42,20 @@ RegisterTransferRoutes",
            rows: [
                DiffCodeRowSpec(id: "43", lineNumber: 43, lineNumLabel: "43", prefixSymbol: " ", text: "func RegisterTransferRoutes(r Router, lim *Limiter) {", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "44", lineNumber: 44, lineNumLabel: "44", prefixSymbol: "-", text: "    r.Post(\"/transfers\", handleTransfer)", emphasizedSpan: nil, kind: .deletion),
                DiffCodeRowSpec(id: "45", lineNumber: 45, lineNumLabel: "45", prefixSymbol: "+", text: "    r.Use(middleware.RateLimit(lim))", emphasizedSpan: "middleware.RateLimit(lim)", kind: .addition),
                DiffCodeRowSpec(id: "46", lineNumber: 46, lineNumLabel: "46", prefixSymbol: "+", text: "    r.Post(\"/transfers\", handleTransfer)", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "47", lineNumber: 47, lineNumLabel: "47", prefixSymbol: " ", text: "}", emphasizedSpan: nil, kind: .context)
            ]
        ),
        DiffFilePageSpec(
            id: "middleware/ratelimit_test.go",
            filePath: "middleware/ratelimit_test.go",
            additions: 10,
            deletions: 2,
            hunkHeader: "@@ -1,6 +1,14 @@ TestLimiterAllow",
            rows: [
                DiffCodeRowSpec(id: "10", lineNumber: 10, lineNumLabel: "10", prefixSymbol: " ", text: "func TestLimiterAllow(t *testing.T) {", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "11", lineNumber: 11, lineNumLabel: "11", prefixSymbol: "+", text: "    lim := NewLimiter(10, 2)", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "12", lineNumber: 12, lineNumLabel: "12", prefixSymbol: "+", text: "    require.True(t, lim.Allow(\"tenant-acme\"))", emphasizedSpan: nil, kind: .addition),
                DiffCodeRowSpec(id: "13", lineNumber: 13, lineNumLabel: "13", prefixSymbol: " ", text: "}", emphasizedSpan: nil, kind: .context)
            ]
        ),
        DiffFilePageSpec(
            id: "config/limits.yaml",
            filePath: "config/limits.yaml",
            additions: 4,
            deletions: 2,
            hunkHeader: "@@ -8,4 +8,6 @@ transfers:",
            rows: [
                DiffCodeRowSpec(id: "8", lineNumber: 8, lineNumLabel: "8", prefixSymbol: " ", text: "transfers:", emphasizedSpan: nil, kind: .context),
                DiffCodeRowSpec(id: "9", lineNumber: 9, lineNumLabel: "9", prefixSymbol: "-", text: "  bucket_ttl: 5m", emphasizedSpan: "5m", kind: .deletion),
                DiffCodeRowSpec(id: "10", lineNumber: 10, lineNumLabel: "10", prefixSymbol: "+", text: "  bucket_ttl: 10m", emphasizedSpan: "10m", kind: .addition)
            ]
        )
    ]

    public init(store: AntigravitySessionStore) {
        self.store = store
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isVerify: Bool { store.isVerificationMode }

    private var liveDiffs: [FilePatchDiff] {
        guard !isVerify else { return [] }
        return store.effectiveLiveTurnDiffs
    }

    private var activeLiveDiff: FilePatchDiff? {
        guard !isVerify, !liveDiffs.isEmpty else { return nil }
        let idx = min(max(0, currentFileIndex), liveDiffs.count - 1)
        return liveDiffs[idx]
    }

    private var fileItems: [(id: String, filePath: String, shortName: String, additions: Int, deletions: Int)] {
        if isVerify {
            return verificationFiles.map { ($0.id, $0.filePath, $0.shortName, $0.additions, $0.deletions) }
        }
        return liveDiffs.map { diff in
            let cleaned = FilePatchDiff.cleanDisplayFilePath(diff.filePath)
            let base = (cleaned as NSString).lastPathComponent
            return (
                id: diff.id,
                filePath: cleaned,
                shortName: base.isEmpty ? cleaned : base,
                additions: diff.additions,
                deletions: diff.deletions
            )
        }
    }

    private var activeVerificationFile: DiffFilePageSpec? {
        guard isVerify, !verificationFiles.isEmpty else { return nil }
        let idx = min(max(0, currentFileIndex), verificationFiles.count - 1)
        return verificationFiles[idx]
    }

    private var activeDisplayPath: String? {
        if let v = activeVerificationFile { return v.filePath }
        if let live = activeLiveDiff { return FilePatchDiff.cleanDisplayFilePath(live.filePath) }
        return nil
    }

    private var totalAdditions: Int {
        fileItems.reduce(0) { $0 + max(0, $1.additions) }
    }

    private var totalDeletions: Int {
        fileItems.reduce(0) { $0 + max(0, $1.deletions) }
    }

    private var headerSubtitle: String {
        if isVerify {
            return "Add rate limiter to /transfers"
        }
        let title = store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return title.isEmpty ? lang.t("Conversation changes", "当前对话变更") : title
    }

    private var canRevertActiveLiveFile: Bool {
        !isVerify && activeLiveDiff != nil && store.isCapabilitySupportedOnActiveHost(.turnDiff)
    }

    /// A live load is pending or in flight (shown as a skeleton, or as a sync strip over visible content).
    private var isLoadingLiveDiffs: Bool {
        !isVerify && (store.isLoadingTurnDiffs || !hasFinishedInitialLoad)
    }

    private var liveLoadFailure: DiffLoadFailure? {
        guard !isVerify, !store.isLoadingTurnDiffs else { return nil }
        return store.turnDiffLoadFailure
    }

    private func retryLiveLoad() {
        Task { await store.loadLiveArtifactsAndDiffs() }
    }

    private var interactionAnimation: Animation {
        AntigravityMotion.disclosure(reduceMotion: reduceMotion)
    }

    public var body: some View {
        VStack(spacing: 0) {
            topNavigationBar

            if !fileItems.isEmpty {
                if isLoadingLiveDiffs {
                    DiffSyncStrip(lang: lang)
                } else if let failure = liveLoadFailure {
                    DiffRefreshFailedBanner(failure: failure, lang: lang, onRetry: retryLiveLoad)
                }

                fileChipStrip
                    .padding(.top, 4)
                    .padding(.bottom, 8)

                if let displayPath = activeDisplayPath {
                    activeFilePathBar(displayPath: displayPath)
                }
            }

            if let vFile = activeVerificationFile {
                verificationDiffBody(vFile)
            } else if let liveDiff = activeLiveDiff {
                liveDiffBody(liveDiff)
            } else if isLoadingLiveDiffs {
                DiffSkeletonRows(rowCount: 18)
                    .padding(.top, 10)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                    .clipped()
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(lang.t("Loading changed files…", "正在加载变更文件…"))
                    .accessibilityIdentifier("diff-loading-skeleton")
            } else if let failure = liveLoadFailure {
                DiffLoadFailureView(failure: failure, lang: lang, onRetry: retryLiveLoad)
            } else {
                liveEmptyDiffState
            }
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .confirmationDialog(
            lang.t("Revert file changes?", "还原此文件的更改？"),
            isPresented: $showRevertConfirmation,
            titleVisibility: .visible
        ) {
            Button(lang.t("Revert file", "还原文件"), role: .destructive) {
                if let live = activeLiveDiff,
                   let idx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == live.filePath }) {
                    store.selectedDiffFileIndex = idx
                    store.revertCurrentDiffFile()
                }
            }
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
        } message: {
            if let path = activeDisplayPath {
                Text(
                    lang.t(
                        "This discards uncommitted edits in \(path) on the connected host.",
                        "此操作将丢弃远程主机上 \(path) 的未提交更改。"
                    )
                )
            }
        }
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
            hasFinishedInitialLoad = true
        }
    }

    private func syncFileIndexFromStore() {
        guard !isVerify else { return }
        let list = liveDiffs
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
        currentFileIndex = min(max(0, store.selectedDiffFileIndex), list.count - 1)
    }

    private func selectFileIndex(_ newIndex: Int) {
        AntigravityHaptics.selection()
        withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
            currentFileIndex = newIndex
            selectedCommentLineNumber = nil
            commentDraft = ""
        }
        if !isVerify, let live = activeLiveDiff,
           let storeIdx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == live.filePath }) {
            store.selectedDiffFileIndex = storeIdx
        } else {
            store.selectedDiffFileIndex = newIndex
        }
    }

    private func toggleLineSelection(_ lineNumber: Int) {
        AntigravityHaptics.selection()
        withAnimation(interactionAnimation) {
            if selectedCommentLineNumber == lineNumber {
                selectedCommentLineNumber = nil
            } else {
                selectedCommentLineNumber = lineNumber
                if isVerify && lineNumber == 29 && commentDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    commentDraft = Self.verificationLine29DefaultDraft
                } else if !isVerify {
                    commentDraft = ""
                }
            }
        }
    }

    private func sendLineComment(filePath: String, lineNumber: Int) {
        let trimmed = commentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        store.addDiffComment(filePath: filePath, lineNumber: lineNumber, text: trimmed)
        store.composerDraftText = "\(filePath):\(lineNumber) — \(trimmed)"
        store.sendCurrentDraft()
        withAnimation(interactionAnimation) {
            commentDraft = ""
            selectedCommentLineNumber = nil
        }
        store.currentRoute = .chatAndComposer
    }

    // MARK: - 1. Minimal Top Bar

    private var topNavigationBar: some View {
        HStack(spacing: 10) {
            AntigravityBackButton(
                diameter: 38,
                iconSize: 15.5,
                accessibilityLabel: lang.t("Back", "返回"),
                accessibilityIdentifier: "btn-back-from-diff"
            ) {
                store.currentRoute = .chatAndComposer
            }

            VStack(alignment: .leading, spacing: 1.5) {
                Text(lang.t("Changed files", "变更文件"))
                    .font(.system(size: 16.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Text(headerSubtitle)
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }

            Spacer(minLength: 6)

            if !fileItems.isEmpty {
                HStack(spacing: 5) {
                    Text("+\(totalAdditions)")
                        .foregroundStyle(AntigravityTheme.statusDone)
                    Text("-\(totalDeletions)")
                        .foregroundStyle(AntigravityTheme.statusError)
                }
                .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                .padding(.horizontal, 11)
                .padding(.vertical, 6)
                .background(AntigravityTheme.surfacePill, in: Capsule())
                .overlay(
                    Capsule()
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("diff-summary-pill")
            }

            if canRevertActiveLiveFile {
                Menu {
                    Button(role: .destructive) {
                        showRevertConfirmation = true
                    } label: {
                        Label(lang.t("Revert file", "还原此文件"), systemImage: "arrow.uturn.backward")
                    }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(width: 36, height: 36)
                        .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                        .frame(minWidth: AntigravityTheme.minTouchTargetPt, minHeight: AntigravityTheme.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(lang.t("More actions", "更多操作"))
                .accessibilityIdentifier("btn-diff-overflow-menu")
            }
        }
        .padding(.leading, 12)
        .padding(.trailing, 14)
        .padding(.vertical, 4)
    }

    // MARK: - 2. Horizontal Changed-File Selector Strip

    private var fileChipStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(Array(fileItems.enumerated()), id: \.element.id) { index, item in
                    let isSelected = index == min(currentFileIndex, max(0, fileItems.count - 1))
                    Button {
                        selectFileIndex(index)
                    } label: {
                        HStack(spacing: 6) {
                            AntigravityFileIconView(path: item.filePath, size: 16)
                            Text(item.shortName)
                                .font(.system(size: 13, weight: isSelected ? .semibold : .medium, design: .monospaced))
                                .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                                .lineLimit(1)

                            HStack(spacing: 4) {
                                Text("+\(item.additions)")
                                    .foregroundStyle(AntigravityTheme.statusDone)
                                Text("-\(item.deletions)")
                                    .foregroundStyle(AntigravityTheme.statusError)
                            }
                            .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                        }
                        .padding(.horizontal, 12)
                        .frame(minHeight: 38)
                        .background(
                            isSelected ? AntigravityTheme.surfaceCard : AntigravityTheme.surfacePill,
                            in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(
                                    isSelected
                                        ? AntigravityTheme.accentPeriwinkle.opacity(colorScheme == .dark ? 0.65 : 0.75)
                                        : AntigravityTheme.glassHairline,
                                    lineWidth: isSelected ? 1.2 : 0.8
                                )
                        )
                        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("diff-file-chip-\(index)")
                }
            }
            .padding(.horizontal, 14)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-file-switcher")
    }

    // MARK: - 3. Slim Active File Path Strip

    private func activeFilePathBar(displayPath: String) -> some View {
        let total = max(1, fileItems.count)
        let displayIdx = min(currentFileIndex + 1, total)
        return HStack(spacing: 8) {
            Text(displayPath)
                .font(.system(size: 12, weight: .medium, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkLabel)
                .lineLimit(1)
                .truncationMode(.middle)

            Spacer(minLength: 6)

            if total > 1 {
                Text("\(displayIdx) / \(total)")
                    .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(AntigravityTheme.surfaceCodeBlock)
        .overlay(alignment: .top) {
            Divider().overlay(AntigravityTheme.subtleDivider)
        }
        .overlay(alignment: .bottom) {
            Divider().overlay(AntigravityTheme.subtleDivider)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-active-file-bar")
    }

    // MARK: - 4. Full-Viewport Unified Syntax-Highlighted Diff Bodies

    private func verificationDiffBody(_ file: DiffFilePageSpec) -> some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                DiffHunkGapRow(
                    header: file.hunkHeader,
                    hiddenLineCount: FilePatchDiff.hiddenLineCountBeforeHunk(file.hunkHeader, previousHeader: nil),
                    lang: lang
                )

                ForEach(file.rows) { row in
                    let isSelected = row.lineNumber != nil && row.lineNumber == selectedCommentLineNumber
                    diffCodeRow(
                        lineNumLabel: row.lineNumLabel,
                        prefixSymbol: row.prefixSymbol,
                        text: row.text,
                        emphasizedSpan: row.emphasizedSpan,
                        kind: row.kind,
                        isSelected: isSelected,
                        accessibilityId: (file.filePath == "middleware/ratelimit.go" && row.lineNumber == 29)
                            ? "diff-line-29"
                            : nil
                    ) {
                        if let lineNum = row.lineNumber {
                            toggleLineSelection(lineNum)
                        }
                    }

                    if isSelected, let targetLine = row.lineNumber {
                        inlineLineCommentCard(filePath: file.filePath, lineNumber: targetLine)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .transition(.opacity.combined(with: .move(edge: .top)))
                    }
                }

                tapLineHintFooter
            }
            .padding(.bottom, 24)
        }
        .antigravitySoftTopScrollEdge()
    }

    private func liveDiffBody(_ liveDiff: FilePatchDiff) -> some View {
        let displayPath = FilePatchDiff.cleanDisplayFilePath(liveDiff.filePath)
        let hiddenLineCounts = FilePatchDiff.hiddenLineCountsByHunkLineId(liveDiff.lines)
        return ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                if !liveDiff.hunkHeader.isEmpty && liveDiff.lines.first?.kind != .hunkHeader {
                    DiffHunkGapRow(
                        header: liveDiff.hunkHeader,
                        hiddenLineCount: FilePatchDiff.hiddenLineCountBeforeHunk(liveDiff.hunkHeader, previousHeader: nil),
                        lang: lang
                    )
                }

                if liveDiff.lines.isEmpty && store.isLoadingTurnDiffs {
                    HStack(spacing: 6) {
                        ProgressView()
                            .controlSize(.mini)
                            .tint(AntigravityTheme.inkMuted)
                        Text(lang.t("Fetching line changes…", "正在获取逐行变更…"))
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                    }
                    .padding(.horizontal, 18)
                    .padding(.top, 12)
                    .padding(.bottom, 6)
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("diff-file-lines-loading")
                    DiffSkeletonRows(rowCount: 8, seed: 2)
                } else if liveDiff.lines.isEmpty {
                    VStack(spacing: 10) {
                        AntigravityFileIconView(path: displayPath, size: 32)
                        Text(
                            lang.t(
                                "Patch lines were not returned by this host for \(displayPath).",
                                "当前主机未返回 \(displayPath) 的逐行变更内容。"
                            )
                        )
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 44)
                    .padding(.horizontal, 24)
                } else {
                    ForEach(liveDiff.lines) { line in
                        if line.kind == .hunkHeader {
                            DiffHunkGapRow(header: line.text, hiddenLineCount: hiddenLineCounts[line.id], lang: lang)
                        } else {
                            let lineNum = line.displayLineNumber
                            let isSelected = lineNum != nil && lineNum == selectedCommentLineNumber
                            let rowKind: DiffRowKind = line.kind == .addition
                                ? .addition
                                : (line.kind == .deletion ? .deletion : .context)
                            diffCodeRow(
                                lineNumLabel: lineNum.map(String.init) ?? "",
                                prefixSymbol: rowKind == .addition ? "+" : (rowKind == .deletion ? "-" : " "),
                                text: line.text,
                                emphasizedSpan: line.wordHighlightRange,
                                kind: rowKind,
                                isSelected: isSelected,
                                accessibilityId: nil
                            ) {
                                if let targetLine = lineNum {
                                    toggleLineSelection(targetLine)
                                }
                            }

                            if isSelected, let targetLine = lineNum {
                                inlineLineCommentCard(filePath: displayPath, lineNumber: targetLine)
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 8)
                                    .transition(.opacity.combined(with: .move(edge: .top)))
                            }
                        }
                    }

                    tapLineHintFooter
                }
            }
            .padding(.bottom, 24)
        }
        .antigravitySoftTopScrollEdge()
    }

    private func diffCodeRow(
        lineNumLabel: String,
        prefixSymbol: String,
        text: String,
        emphasizedSpan: String?,
        kind: DiffRowKind,
        isSelected: Bool,
        accessibilityId: String?,
        action: @escaping () -> Void
    ) -> some View {
        let rowBg: Color = {
            if isSelected { return AntigravityTheme.surfaceSelectionTint }
            switch kind {
            case .addition: return AntigravityTheme.surfaceDiffAdd
            case .deletion: return AntigravityTheme.surfaceDiffRemove
            case .context: return Color.clear
            }
        }()

        let lineNumTint: Color = {
            if isSelected { return AntigravityTheme.accentPeriwinkle }
            switch kind {
            case .addition: return AntigravityTheme.statusDone.opacity(0.88)
            case .deletion: return AntigravityTheme.statusError.opacity(0.88)
            case .context: return AntigravityTheme.inkMuted
            }
        }()

        let signTint: Color = {
            switch kind {
            case .addition: return AntigravityTheme.statusDone
            case .deletion: return AntigravityTheme.statusError
            case .context: return .clear
            }
        }()

        return Button(action: action) {
            HStack(alignment: .firstTextBaseline, spacing: 7) {
                Text(lineNumLabel)
                    .font(.system(size: 11.5, design: .monospaced))
                    .foregroundStyle(lineNumTint)
                    .frame(width: 24, alignment: .trailing)

                Text(prefixSymbol)
                    .font(.system(size: 12, weight: .bold, design: .monospaced))
                    .foregroundStyle(signTint)
                    .frame(width: 11)

                // Long lines wrap instead of being cut off with an ellipsis.
                Text(highlightedCode(text, kind: kind, emphasizedSpan: emphasizedSpan))
                    .font(.system(size: 12.5, design: .monospaced))
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.leading, 12)
            .padding(.trailing, 12)
            .padding(.vertical, isSelected ? 7 : 4.5)
            .frame(minHeight: isSelected ? 34 : 26)
            .background(rowBg)
            // Selection bar spans the full row height, including wrapped lines.
            .overlay(alignment: .leading) {
                if isSelected {
                    Rectangle()
                        .fill(AntigravityTheme.accentPeriwinkle)
                        .frame(width: 3)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .modifier(OptionalAccessibilityIdentifier(id: accessibilityId))
    }

    private func inlineLineCommentCard(filePath: String, lineNumber: Int) -> some View {
        let canSend = !commentDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(lang.t("Line \(lineNumber)", "第 \(lineNumber) 行"))
                    .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)

                Spacer()

                Button {
                    withAnimation(interactionAnimation) {
                        selectedCommentLineNumber = nil
                    }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: 28, height: 28)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Close comment", "关闭评论"))
                .accessibilityIdentifier("btn-close-line-comment")
            }

            TextField(
                lang.t("Ask agent about this line…", "针对此行向智能体提问或提出建议…"),
                text: $commentDraft,
                axis: .vertical
            )
            .lineLimit(1...4)
            .font(.system(size: 14.5))
            .foregroundStyle(AntigravityTheme.inkReading)
            .accessibilityIdentifier("line-comment-input")

            HStack {
                Spacer()

                Button {
                    sendLineComment(filePath: filePath, lineNumber: lineNumber)
                } label: {
                    HStack(spacing: 6) {
                        Text(lang.t("Send to agent", "发送给智能体"))
                            .font(.system(size: 13.5, weight: .bold))
                        Image(systemName: "arrow.up")
                            .font(.system(size: 12, weight: .bold))
                    }
                    .foregroundStyle(
                        canSend ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.inkMuted
                    )
                    .padding(.horizontal, 16)
                    .frame(minHeight: 38)
                    .background(
                        canSend ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.surfacePill,
                        in: Capsule()
                    )
                    .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(!canSend)
                .accessibilityIdentifier("btn-send-to-agent")
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .antigravityGlass(cornerRadius: 16, isHighlighted: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("line-comment-composer")
    }

    private var tapLineHintFooter: some View {
        HStack(spacing: 6) {
            Image(systemName: "text.bubble")
                .font(.system(size: 12))
            Text(
                lang.t(
                    "Tap any line to comment and send to agent",
                    "轻点任意代码行即可评论并发送给智能体"
                )
            )
            .font(.system(size: 12.5))
        }
        .foregroundStyle(AntigravityTheme.inkMuted)
        .frame(maxWidth: .infinity)
        .padding(.vertical, 20)
        .padding(.horizontal, 16)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("diff-tap-line-hint")
    }

    private var liveEmptyDiffState: some View {
        VStack(spacing: 12) {
            Image(systemName: "doc.text.magnifyingglass")
                .font(.system(size: 28))
                .foregroundStyle(AntigravityTheme.inkMuted)
            Text(lang.t("No changed files yet", "暂无变更文件"))
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
            Text(
                lang.t(
                    "Files edited during this conversation will appear here.",
                    "当前对话中修改过的文件会显示在这里。"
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

    // MARK: - Lightweight Syntax Highlighting (Dark & Light Adaptive)

    private func highlightedCode(
        _ line: String,
        kind: DiffRowKind,
        emphasizedSpan: String?
    ) -> AttributedString {
        guard !line.isEmpty else { return AttributedString(" ") }

        let keywords: Set<String> = [
            "type", "struct", "const", "func", "defer", "return", "if", "else", "for",
            "var", "let", "private", "public", "import", "package", "class", "val", "fun"
        ]
        let types: Set<String> = [
            "float64", "string", "bool", "int", "Time", "Mutex", "Limiter", "Router", "String", "Int", "Bool"
        ]

        let highlightRange: Range<String.Index>? = {
            guard let span = emphasizedSpan, !span.isEmpty else { return nil }
            return line.range(of: span)
        }()

        var result = AttributedString()
        var idx = line.startIndex

        while idx < line.endIndex {
            if let hr = highlightRange, idx == hr.lowerBound {
                var seg = AttributedString(line[hr])
                seg.swiftUI.foregroundColor = AntigravityTheme.inkReading
                seg.swiftUI.backgroundColor = kind == .deletion
                    ? AntigravityTheme.statusError.opacity(colorScheme == .dark ? 0.32 : 0.22)
                    : AntigravityTheme.statusDone.opacity(colorScheme == .dark ? 0.30 : 0.22)
                result.append(seg)
                idx = hr.upperBound
                continue
            }

            let ch = line[idx]
            if ch == "\"" {
                var end = line.index(after: idx)
                while end < line.endIndex && line[end] != "\"" {
                    end = line.index(after: end)
                }
                if end < line.endIndex {
                    end = line.index(after: end)
                }
                var seg = AttributedString(line[idx..<end])
                seg.swiftUI.foregroundColor = AntigravityTheme.syntaxString
                result.append(seg)
                idx = end
                continue
            }

            if ch.isLetter || ch == "_" {
                var end = idx
                while end < line.endIndex && (line[end].isLetter || line[end].isNumber || line[end] == "_") {
                    end = line.index(after: end)
                }
                let token = String(line[idx..<end])
                var seg = AttributedString(token)
                if keywords.contains(token) {
                    seg.swiftUI.foregroundColor = AntigravityTheme.syntaxKeyword
                } else if types.contains(token) {
                    seg.swiftUI.foregroundColor = AntigravityTheme.syntaxType
                } else {
                    seg.swiftUI.foregroundColor = AntigravityTheme.inkReading
                }
                result.append(seg)
                idx = end
                continue
            }

            var seg = AttributedString(String(ch))
            seg.swiftUI.foregroundColor = ch.isNumber ? AntigravityTheme.syntaxNumber : AntigravityTheme.inkReading
            result.append(seg)
            idx = line.index(after: idx)
        }

        return result
    }
}

private struct OptionalAccessibilityIdentifier: ViewModifier {
    let id: String?

    @ViewBuilder
    func body(content: Content) -> some View {
        if let id {
            content.accessibilityIdentifier(id)
        } else {
            content
        }
    }
}
