import SwiftUI
import AntigravityData

/// State `UE12_TURN_DIFF_REVIEW`: Minimalist Changed Files & Unified Diff view aligned with
/// Antigravity Web/Browser ("Make Things Simple and Safe").
///
/// Surfaces only real-protocol capabilities:
/// - Compact top bar (`Changed files` + conversation title + `N files +A -D` pill that opens the
///   Go-to-file list when there is more than one file).
/// - Every changed file in one continuous scroll, each under a sticky file header with `↗` (open the
///   single-file sheet) and, live-only, `⋯` -> `Revert file` with confirmation when the active host
///   supports `.turnDiff`.
/// - Unified syntax-highlighted code diff with word-level emphasis.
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
    }

    /// One changed file in the continuous list, from the verification fixture or the live host.
    private struct DiffFileItem: Identifiable {
        enum Content {
            case fixture(DiffFilePageSpec)
            case live(FilePatchDiff)
        }

        let id: String
        /// Path as the host reports it; used to open the single-file sheet and to revert.
        let sourcePath: String
        let displayPath: String
        let additions: Int
        let deletions: Int
        let content: Content

        var fileName: String {
            let base = (displayPath as NSString).lastPathComponent
            return base.isEmpty ? displayPath : base
        }

        /// Parent directory with a trailing `/`, or empty for a top-level file.
        var directory: String {
            let dir = (displayPath as NSString).deletingLastPathComponent
            return dir.isEmpty ? "" : dir + "/"
        }
    }

    /// The tapped row. Keyed by row id, because a deleted and an added line can share a line number.
    private struct LineSelection: Equatable {
        let fileId: String
        let rowId: String
        let lineNumber: Int
    }

    private enum ReviewSheet: Identifiable {
        case goToFile
        case file(DiffFileItem)

        var id: String {
            switch self {
            case .goToFile: return "go-to-file"
            case .file(let file): return "file:\(file.id)"
            }
        }
    }

    @Bindable public var store: AntigravitySessionStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout

    @State private var selectedLine: LineSelection? = nil
    @State private var commentDraft: String = ""
    @State private var revertTarget: DiffFileItem? = nil
    @State private var presentedSheet: ReviewSheet? = nil
    /// File whose header the list scrolls to next (Go-to-file, or a file another screen asked for).
    @State private var scrollTargetFileId: String? = nil
    /// File another screen asked for, kept until it shows up in the list.
    @State private var requestedFilePath: String? = nil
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

    private var fileItems: [DiffFileItem] {
        if isVerify {
            return verificationFiles.map { spec in
                DiffFileItem(
                    id: spec.id,
                    sourcePath: spec.filePath,
                    displayPath: spec.filePath,
                    additions: spec.additions,
                    deletions: spec.deletions,
                    content: .fixture(spec)
                )
            }
        }
        return liveDiffs.map { diff in
            DiffFileItem(
                id: diff.id,
                sourcePath: diff.filePath,
                displayPath: FilePatchDiff.cleanDisplayFilePath(diff.filePath),
                additions: diff.additions,
                deletions: diff.deletions,
                content: .live(diff)
            )
        }
    }

    private var headerSubtitle: String {
        if isVerify {
            return "Add rate limiter to /transfers"
        }
        let title = store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return title.isEmpty ? lang.t("Conversation changes", "当前对话变更") : title
    }

    /// Revert is offered only for live files the host can discard (`.turnDiff`).
    private func canRevert(_ file: DiffFileItem) -> Bool {
        guard !isVerify, store.isCapabilitySupportedOnActiveHost(.turnDiff) else { return false }
        return store.activeTurnDiffs.contains { $0.filePath == file.sourcePath }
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
        let files = fileItems
        return VStack(spacing: 0) {
            topNavigationBar(files)

            if !files.isEmpty {
                if isLoadingLiveDiffs {
                    DiffSyncStrip(lang: lang)
                } else if let failure = liveLoadFailure {
                    DiffRefreshFailedBanner(failure: failure, lang: lang, onRetry: retryLiveLoad)
                }

                if duoLayout.isPartiallyFolded,
                   let activeLine = selectedLine,
                   let activeFile = files.first(where: { $0.id == activeLine.fileId }) {
                    AntigravityDuoFoldedSplitContainer {
                        continuousDiffList(files)
                    } secondary: {
                        inlineLineCommentCard(
                            filePath: activeFile.displayPath,
                            lineNumber: activeLine.lineNumber
                        )
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .antigravityReadableContentWidth()
                    }
                } else {
                    continuousDiffList(files)
                }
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
            isPresented: Binding(
                get: { revertTarget != nil },
                set: { if !$0 { revertTarget = nil } }
            ),
            titleVisibility: .visible,
            presenting: revertTarget
        ) { file in
            Button(lang.t("Revert file", "还原文件"), role: .destructive) {
                revert(file)
            }
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
        } message: { file in
            Text(
                lang.t(
                    "This discards uncommitted edits in \(file.displayPath) on the connected host.",
                    "此操作将丢弃远程主机上 \(file.displayPath) 的未提交更改。"
                )
            )
        }
        .sheet(item: $presentedSheet) { sheet in
            switch sheet {
            case .goToFile:
                goToFileSheet(files)
            case .file(let file):
                SingleFileDiffSheetView(store: store, filePath: file.sourcePath, showsReviewAllFiles: false)
            }
        }
        .onAppear {
            guard !isVerify else { return }
            // Read before hydration, which may consume the pending path.
            requestedFilePath = store.pendingSelectedDiffFilePath
            store.hydrateLiveTurnDiffsFromStepsIfEmpty()
            // Otherwise start at the file selected last time (same as Android).
            let selectedIndex = store.selectedDiffFileIndex
            if requestedFilePath == nil, selectedIndex > 0, store.activeTurnDiffs.indices.contains(selectedIndex) {
                requestedFilePath = store.activeTurnDiffs[selectedIndex].filePath
            }
            scrollToRequestedFileIfListed()
        }
        .onChange(of: store.pendingSelectedDiffFilePath) { _, _ in
            scrollToRequestedFileIfListed()
        }
        .onChange(of: store.activeTurnDiffs.count) { _, _ in
            scrollToRequestedFileIfListed()
        }
        .task {
            if !isVerify {
                await store.loadLiveArtifactsAndDiffs()
                scrollToRequestedFileIfListed()
            }
            hasFinishedInitialLoad = true
        }
    }

    /// Scrolls to the file another screen asked for (`selectedDiffFilePath`) once that file is listed.
    private func scrollToRequestedFileIfListed() {
        guard !isVerify, let path = store.pendingSelectedDiffFilePath ?? requestedFilePath else { return }
        let list = liveDiffs
        guard let index = list.firstIndex(where: { FilePatchDiff.matchesFilePath($0.filePath, path) }) else { return }
        requestedFilePath = nil
        if store.pendingSelectedDiffFilePath != nil {
            store.pendingSelectedDiffFilePath = nil
        }
        store.selectedDiffFileIndex = index
        scrollTargetFileId = list[index].id
    }

    private func goToFile(_ file: DiffFileItem) {
        AntigravityHaptics.selection()
        presentedSheet = nil
        scrollTargetFileId = file.id
        if !isVerify, let storeIdx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == file.sourcePath }) {
            store.selectedDiffFileIndex = storeIdx
        }
    }

    private func revert(_ file: DiffFileItem) {
        guard let idx = store.activeTurnDiffs.firstIndex(where: { $0.filePath == file.sourcePath }) else { return }
        store.selectedDiffFileIndex = idx
        store.revertCurrentDiffFile()
    }

    private func toggleLineSelection(_ selection: LineSelection) {
        AntigravityHaptics.selection()
        withAnimation(interactionAnimation) {
            if selectedLine == selection {
                selectedLine = nil
            } else {
                selectedLine = selection
                if isVerify && selection.lineNumber == 29 && commentDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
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
            selectedLine = nil
        }
        store.currentRoute = .chatAndComposer
    }

    // MARK: - 1. Minimal Top Bar

    private func topNavigationBar(_ files: [DiffFileItem]) -> some View {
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

            if !files.isEmpty {
                summaryPill(files)
            }
        }
        .padding(.leading, 12)
        .padding(.trailing, 14)
        .padding(.vertical, 4)
    }

    /// `N files +A -D`. With more than one file it is the Go-to-file button.
    @ViewBuilder
    private func summaryPill(_ files: [DiffFileItem]) -> some View {
        let additions = files.reduce(0) { $0 + max(0, $1.additions) }
        let deletions = files.reduce(0) { $0 + max(0, $1.deletions) }
        let countLabel = files.count == 1
            ? lang.t("1 file", "1 个文件")
            : lang.t("\(files.count) files", "\(files.count) 个文件")
        let canGoToFile = files.count > 1
        let label = HStack(spacing: 5) {
            Text(countLabel)
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Text("+\(additions)")
                .foregroundStyle(AntigravityTheme.statusDone)
            Text("-\(deletions)")
                .foregroundStyle(AntigravityTheme.statusError)
            if canGoToFile {
                Image(systemName: "chevron.down")
                    .font(.system(size: 9.5, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
        }
        .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
        .lineLimit(1)
        .padding(.horizontal, 11)
        .padding(.vertical, 6)
        .background(AntigravityTheme.surfacePill, in: Capsule())
        .overlay(
            Capsule()
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .fixedSize(horizontal: true, vertical: false)

        if canGoToFile {
            Button {
                AntigravityHaptics.selection()
                presentedSheet = .goToFile
            } label: {
                label
                    .frame(minHeight: AntigravityTheme.minTouchTargetPt)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint(lang.t("Go to file", "跳转到文件"))
            .accessibilityIdentifier("diff-summary-pill")
        } else {
            label
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("diff-summary-pill")
        }
    }

    // MARK: - 2. Go-to-file List

    private func goToFileSheet(_ files: [DiffFileItem]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(lang.t("Go to file", "跳转到文件"))
                .font(.system(size: 16, weight: .bold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(.horizontal, 20)
                .padding(.top, 22)
                .padding(.bottom, 8)
                .accessibilityAddTraits(.isHeader)

            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(files.enumerated()), id: \.element.id) { index, file in
                        Button {
                            goToFile(file)
                        } label: {
                            HStack(spacing: 10) {
                                AntigravityFileIconView(path: file.displayPath, size: 18)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(file.fileName)
                                        .font(.system(size: 14, weight: .semibold, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                        .truncationMode(.middle)
                                    if !file.directory.isEmpty {
                                        Text(file.directory)
                                            .font(.system(size: 11.5, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.inkMuted)
                                            .lineLimit(1)
                                            .truncationMode(.head)
                                    }
                                }
                                Spacer(minLength: 8)
                                additionsDeletions(file, fontSize: 12)
                            }
                            .padding(.horizontal, 20)
                            .frame(minHeight: 52)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("diff-file-row-\(index)")
                    }
                }
                .padding(.bottom, 16)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-file-switcher")
        .antigravityLiquidGlassSheet(detents: [.medium, .large], dragIndicator: .visible)
    }

    // MARK: - 3. Continuous Diff of Every File Under Sticky Headers

    private func continuousDiffList(_ files: [DiffFileItem]) -> some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0, pinnedViews: [.sectionHeaders]) {
                    ForEach(Array(files.enumerated()), id: \.element.id) { index, file in
                        Section {
                            fileRows(file)
                        } header: {
                            fileHeader(file, index: index)
                        }
                    }

                    tapLineHintFooter
                }
                .padding(.bottom, 24)
            }
            .antigravitySoftTopScrollEdge()
            .onChange(of: scrollTargetFileId) { _, target in
                guard let target else { return }
                withAnimation(interactionAnimation) {
                    proxy.scrollTo(target, anchor: .top)
                }
                scrollTargetFileId = nil
            }
            .onAppear {
                // A file requested before the list existed (first load) is scrolled to once it appears.
                guard let target = scrollTargetFileId else { return }
                scrollTargetFileId = nil
                Task { @MainActor in
                    proxy.scrollTo(target, anchor: .top)
                }
            }
        }
    }

    private func fileHeader(_ file: DiffFileItem, index: Int) -> some View {
        HStack(spacing: 8) {
            AntigravityFileIconView(path: file.displayPath, size: 16)

            HStack(spacing: 0) {
                if !file.directory.isEmpty {
                    Text(file.directory)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                        .truncationMode(.head)
                }
                Text(file.fileName)
                    .fontWeight(.semibold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.middle)
                    .layoutPriority(1)
            }
            .font(.system(size: 12.5, design: .monospaced))
            .accessibilityElement(children: .combine)
            .accessibilityLabel(file.displayPath)

            Spacer(minLength: 6)

            additionsDeletions(file, fontSize: 11.5)

            Button {
                AntigravityHaptics.selection()
                presentedSheet = .file(file)
            } label: {
                Image(systemName: "arrow.up.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(lang.t("Open \(file.fileName)", "打开 \(file.fileName)"))
            .accessibilityIdentifier("btn-open-file-\(index)")

            if canRevert(file) {
                Menu {
                    Button(role: .destructive) {
                        revertTarget = file
                    } label: {
                        Label(lang.t("Revert file", "还原此文件"), systemImage: "arrow.uturn.backward")
                    }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: AntigravityTheme.minTouchTargetPt, height: AntigravityTheme.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(lang.t("More actions for \(file.fileName)", "\(file.fileName) 的更多操作"))
                .accessibilityIdentifier("btn-file-menu-\(index)")
            }
        }
        .padding(.leading, 14)
        .padding(.trailing, 4)
        .frame(minHeight: AntigravityTheme.minTouchTargetPt)
        // Opaque so code scrolling under the pinned header does not show through.
        .background(AntigravityTheme.surfaceCodeBlock)
        .background(AntigravityTheme.canvasObsidian)
        .overlay(alignment: .top) {
            Divider().overlay(AntigravityTheme.subtleDivider)
        }
        .overlay(alignment: .bottom) {
            Divider().overlay(AntigravityTheme.subtleDivider)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-file-header-\(index)")
    }

    private func additionsDeletions(_ file: DiffFileItem, fontSize: CGFloat) -> some View {
        HStack(spacing: 4) {
            Text("+\(file.additions)")
                .foregroundStyle(AntigravityTheme.statusDone)
            Text("-\(file.deletions)")
                .foregroundStyle(AntigravityTheme.statusError)
        }
        .font(.system(size: fontSize, weight: .semibold, design: .monospaced))
    }

    @ViewBuilder
    private func fileRows(_ file: DiffFileItem) -> some View {
        switch file.content {
        case .fixture(let spec):
            DiffHunkGapRow(
                header: spec.hunkHeader,
                hiddenLineCount: FilePatchDiff.hiddenLineCountBeforeHunk(spec.hunkHeader, previousHeader: nil),
                lang: lang
            )
            ForEach(spec.rows) { row in
                selectableCodeRow(
                    file: file,
                    rowId: row.id,
                    lineNumber: row.lineNumber,
                    prefixSymbol: row.prefixSymbol,
                    text: row.text,
                    emphasizedSpan: row.emphasizedSpan,
                    kind: row.kind,
                    accessibilityId: (spec.filePath == "middleware/ratelimit.go" && row.lineNumber == 29)
                        ? "diff-line-29"
                        : nil
                )
            }
        case .live(let liveDiff):
            liveFileRows(liveDiff, file: file)
        }
    }

    @ViewBuilder
    private func liveFileRows(_ liveDiff: FilePatchDiff, file: DiffFileItem) -> some View {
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
            DiffSkeletonRows(rowCount: 4, seed: 2)
        } else if liveDiff.lines.isEmpty {
            Text(
                lang.t(
                    "Patch lines were not returned by this host for this file.",
                    "当前主机未返回此文件的逐行变更内容。"
                )
            )
            .font(.system(size: 12.5))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 18)
            .padding(.vertical, 14)
        } else {
            let hiddenLineCounts = FilePatchDiff.hiddenLineCountsByHunkLineId(liveDiff.lines)
            ForEach(liveDiff.lines) { line in
                if line.kind == .hunkHeader {
                    DiffHunkGapRow(header: line.text, hiddenLineCount: hiddenLineCounts[line.id], lang: lang)
                } else {
                    let rowKind: DiffRowKind = line.kind == .addition
                        ? .addition
                        : (line.kind == .deletion ? .deletion : .context)
                    selectableCodeRow(
                        file: file,
                        rowId: String(line.id),
                        lineNumber: line.displayLineNumber,
                        prefixSymbol: rowKind == .addition ? "+" : (rowKind == .deletion ? "-" : " "),
                        text: line.text,
                        emphasizedSpan: line.wordHighlightRange,
                        kind: rowKind,
                        accessibilityId: nil
                    )
                }
            }
        }
    }

    /// A code row plus, when it is the tapped row, the inline comment composer under it.
    @ViewBuilder
    private func selectableCodeRow(
        file: DiffFileItem,
        rowId: String,
        lineNumber: Int?,
        prefixSymbol: String,
        text: String,
        emphasizedSpan: String?,
        kind: DiffRowKind,
        accessibilityId: String?
    ) -> some View {
        let isSelected = selectedLine?.fileId == file.id && selectedLine?.rowId == rowId
        diffCodeRow(
            lineNumLabel: lineNumber.map(String.init) ?? "",
            prefixSymbol: prefixSymbol,
            text: text,
            emphasizedSpan: emphasizedSpan,
            kind: kind,
            isSelected: isSelected,
            accessibilityId: accessibilityId
        ) {
            if let lineNumber {
                toggleLineSelection(LineSelection(fileId: file.id, rowId: rowId, lineNumber: lineNumber))
            }
        }

        if isSelected, !duoLayout.isPartiallyFolded, let lineNumber {
            inlineLineCommentCard(filePath: file.displayPath, lineNumber: lineNumber)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .transition(.opacity.combined(with: .move(edge: .top)))
        }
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
                        selectedLine = nil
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
