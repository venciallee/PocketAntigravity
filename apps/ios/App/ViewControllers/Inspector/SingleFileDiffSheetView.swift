import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Lightweight single-file Diff & Content preview sheet opened when tapping an edited or viewed file
/// inside chat steps or Conversation Overview. Keeps chrome minimal (single top bar + full code area)
/// while offering one-tap escalation to the multi-file `TurnDiffReviewViewController` when needed.
public struct SingleFileDiffSheetView: View {
    private enum DisplayMode: String, CaseIterable {
        case diff
        case content
    }

    @Bindable public var store: AntigravitySessionStore
    public let filePath: String
    public let stepIndex: Int?
    /// `false` when opened from the multi-file review page itself, so the sheet does not offer to go back there.
    public let showsReviewAllFiles: Bool

    @Environment(\.dismiss) private var dismiss
    @State private var displayMode: DisplayMode = .diff
    @State private var remoteContent: String? = nil
    @State private var isLoadingRemote: Bool = false
    /// `false` until the first load pass ends, so the first frame shows a skeleton, not an empty state.
    @State private var hasFinishedInitialLoad: Bool = false
    @State private var loadFailure: DiffLoadFailure? = nil
    @State private var didCopy: Bool = false

    public init(
        store: AntigravitySessionStore,
        filePath: String,
        stepIndex: Int? = nil,
        showsReviewAllFiles: Bool = true
    ) {
        self.store = store
        self.filePath = filePath
        self.stepIndex = stepIndex
        self.showsReviewAllFiles = showsReviewAllFiles
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var effectiveFilePath: String {
        if let ca = matchedStep?.codeAction, ca.hasResolvedFilePath {
            return ca.targetFileUri
        }
        if let vf = matchedStep?.viewFile, !CodeActionPayload.isPlaceholderUri(vf.fileUri) {
            return vf.fileUri
        }
        return filePath
    }

    private var hasValidFilePath: Bool {
        !CodeActionPayload.isPlaceholderUri(effectiveFilePath)
    }

    private var displayPath: String {
        guard hasValidFilePath else { return "" }
        return FilePatchDiff.cleanDisplayFilePath(effectiveFilePath)
    }

    private var fileName: String {
        guard hasValidFilePath else { return lang.t("File change", "文件变更") }
        let base = (displayPath as NSString).lastPathComponent
        return base.isEmpty ? displayPath : base
    }

    private var matchedStep: CascadeStep? {
        if let idx = stepIndex,
           let exact = store.activeSteps.first(where: { $0.stepIndex == idx }) {
            return exact
        }
        guard !CodeActionPayload.isPlaceholderUri(filePath) else { return nil }
        return store.activeSteps.last(where: { step in
            if let ca = step.codeAction, ca.hasResolvedFilePath, FilePatchDiff.matchesFilePath(ca.targetFileUri, filePath) {
                return true
            }
            if let vf = step.viewFile, FilePatchDiff.matchesFilePath(vf.fileUri, filePath) {
                return true
            }
            return false
        })
    }

    private var matchedCodeAction: CodeActionPayload? {
        if let ca = matchedStep?.codeAction {
            return ca
        }
        guard hasValidFilePath else { return nil }
        return store.activeSteps.reversed().compactMap(\.codeAction).first(where: {
            $0.hasResolvedFilePath && FilePatchDiff.matchesFilePath($0.targetFileUri, effectiveFilePath)
        })
    }

    private var matchedViewFile: ViewFilePayload? {
        if let vf = matchedStep?.viewFile {
            return vf
        }
        guard hasValidFilePath else { return nil }
        return store.activeSteps.reversed().compactMap(\.viewFile).first(where: {
            FilePatchDiff.matchesFilePath($0.fileUri, effectiveFilePath)
        })
    }

    private var matchedLivePatch: FilePatchDiff? {
        guard hasValidFilePath else { return nil }
        let candidates = store.isVerificationMode ? store.activeTurnDiffs : store.effectiveLiveTurnDiffs
        return candidates.first(where: { FilePatchDiff.matchesFilePath($0.filePath, effectiveFilePath) })
    }

    private var stepParsedDiffLines: [DiffLine] {
        guard let ca = matchedCodeAction, !ca.diffPreviewLines.isEmpty else { return [] }
        return FilePatchDiff.parseUnifiedDiffLines(ca.diffPreviewLines, startLineHint: ca.startLine)
    }

    private var resolvedDiffLines: [DiffLine] {
        if !stepParsedDiffLines.isEmpty {
            return stepParsedDiffLines
        }
        if let patch = matchedLivePatch, !patch.lines.isEmpty {
            return patch.lines
        }
        return []
    }

    private var resolvedTextContent: String? {
        if let content = matchedCodeAction?.fileContent, !content.isEmpty {
            return content
        }
        if let content = matchedViewFile?.fileContent, !content.isEmpty {
            return content
        }
        if hasValidFilePath,
           let cached = store.cachedEmbedResource(for: effectiveFilePath)?.textContent,
           !cached.isEmpty {
            return cached
        }
        if let remoteContent, !remoteContent.isEmpty {
            return remoteContent
        }
        return nil
    }

    private var additionsCount: Int {
        if let ca = matchedCodeAction, ca.additions > 0 || ca.deletions > 0 {
            return ca.additions
        }
        if let patch = matchedLivePatch {
            return patch.additions
        }
        return resolvedDiffLines.filter { $0.kind == .addition }.count
    }

    private var deletionsCount: Int {
        if let ca = matchedCodeAction, ca.additions > 0 || ca.deletions > 0 {
            return ca.deletions
        }
        if let patch = matchedLivePatch {
            return patch.deletions
        }
        return resolvedDiffLines.filter { $0.kind == .deletion }.count
    }

    private var totalChangedFilesCount: Int {
        store.isVerificationMode ? store.activeTurnDiffs.count : store.effectiveLiveTurnDiffs.count
    }

    private var canToggleDiffAndContent: Bool {
        !resolvedDiffLines.isEmpty && resolvedTextContent != nil
    }

    private var effectiveMode: DisplayMode {
        if !resolvedDiffLines.isEmpty && (displayMode == .diff || resolvedTextContent == nil) {
            return .diff
        }
        if resolvedTextContent != nil {
            return .content
        }
        return .diff
    }

    private var copyablePayload: String {
        if effectiveMode == .diff, !resolvedDiffLines.isEmpty {
            return resolvedDiffLines.map { line in
                switch line.kind {
                case .addition: return "+\(line.text)"
                case .deletion: return "-\(line.text)"
                case .hunkHeader: return line.text
                case .context: return " \(line.text)"
                }
            }.joined(separator: "\n")
        }
        if let text = resolvedTextContent, !text.isEmpty {
            return text
        }
        return displayPath
    }

    public var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if hasValidFilePath || additionsCount > 0 || deletionsCount > 0 || canToggleDiffAndContent {
                    compactPathStrip

                    Divider()
                        .overlay(AntigravityTheme.subtleDivider)
                }

                contentBody

                if showsReviewAllFiles && totalChangedFilesCount > 1 {
                    Divider()
                        .overlay(AntigravityTheme.subtleDivider)
                    openFullReviewFooter
                }
            }
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            .navigationTitle(fileName)
            #if os(iOS)
            .navigationBarTitleDisplayMode(.inline)
            #endif
            .toolbar {
                if !copyablePayload.isEmpty {
                    ToolbarItem(placement: .topBarLeading) {
                        Button {
                            copyText(copyablePayload)
                            withAnimation(.easeInOut(duration: 0.16)) { didCopy = true }
                            Task { @MainActor in
                                try? await Task.sleep(nanoseconds: 1_500_000_000)
                                withAnimation(.easeInOut(duration: 0.16)) { didCopy = false }
                            }
                        } label: {
                            Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(didCopy ? AntigravityTheme.statusDone : AntigravityTheme.inkSecondary)
                        }
                        .accessibilityLabel(lang.t("Copy", "复制"))
                        .accessibilityIdentifier("btn-single-file-copy")
                    }
                }

                ToolbarItem(placement: .confirmationAction) {
                    Button(lang.t("Done", "完成")) {
                        store.presentedSheet = nil
                        dismiss()
                    }
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    .accessibilityIdentifier("btn-single-file-done")
                }
            }
            .task(id: "\(filePath)#\(stepIndex ?? -1)") {
                await loadIfNeeded(forceTurnDiffReload: false)
            }
        }
        .accessibilityIdentifier("sheet-single-file-diff")
    }

    private func loadIfNeeded(forceTurnDiffReload: Bool) async {
        defer { hasFinishedInitialLoad = true }
        guard !store.isVerificationMode else { return }
        loadFailure = nil
        if let idx = stepIndex,
           (!hasValidFilePath || (resolvedDiffLines.isEmpty && resolvedTextContent == nil)) {
            isLoadingRemote = true
            _ = await store.repairStepDetailIfNeeded(stepIndex: idx)
            isLoadingRemote = false
        }
        if resolvedDiffLines.isEmpty && (forceTurnDiffReload || store.activeTurnDiffs.isEmpty) {
            isLoadingRemote = true
            await store.loadLiveArtifactsAndDiffs()
            isLoadingRemote = false
        }
        if resolvedDiffLines.isEmpty && resolvedTextContent == nil && hasValidFilePath {
            isLoadingRemote = true
            if let fetched = await store.resolveEmbedResource(uri: effectiveFilePath),
               let text = fetched.textContent, !text.isEmpty {
                remoteContent = text
            }
            isLoadingRemote = false
        }
        if resolvedDiffLines.isEmpty && resolvedTextContent == nil {
            // A failed request is reported as such, not as "the host did not include line changes".
            loadFailure = store.turnDiffLoadFailure
        }
    }

    private var isAwaitingFirstLoad: Bool {
        !hasFinishedInitialLoad && !store.isVerificationMode
    }

    private var compactPathStrip: some View {
        HStack(spacing: 8) {
            AntigravityFileIconView(path: displayPath, size: 18)
            Text(displayPath)
                .font(.system(size: 12, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.middle)

            Spacer(minLength: 6)

            if additionsCount > 0 || deletionsCount > 0 {
                HStack(spacing: 4) {
                    if additionsCount > 0 {
                        Text("+\(additionsCount)")
                            .foregroundStyle(AntigravityTheme.statusDone)
                    }
                    if deletionsCount > 0 {
                        Text("-\(deletionsCount)")
                            .foregroundStyle(AntigravityTheme.statusError)
                    }
                }
                .font(.system(size: 12, weight: .semibold, design: .monospaced))
            } else if let vf = matchedViewFile {
                Text("L\(vf.startLine)–\(vf.endLine)")
                    .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }

            if canToggleDiffAndContent {
                Picker("", selection: $displayMode) {
                    Text(lang.t("Diff", "变更")).tag(DisplayMode.diff)
                    Text(lang.t("File", "全文")).tag(DisplayMode.content)
                }
                .pickerStyle(.segmented)
                .frame(width: 116)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(AntigravityTheme.surfaceCodeBlock)
    }

    @ViewBuilder
    private var contentBody: some View {
        if effectiveMode == .diff && !resolvedDiffLines.isEmpty {
            let diffLines = resolvedDiffLines
            let hiddenLineCounts = FilePatchDiff.hiddenLineCountsByHunkLineId(diffLines)
            ScrollView(.vertical) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(diffLines) { line in
                        diffLineRow(line, hiddenLineCount: hiddenLineCounts[line.id])
                    }
                }
                .padding(.vertical, 6)
            }
        } else if effectiveMode == .content, let text = resolvedTextContent {
            let lines = text.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n")
            let startLineOffset = max(1, matchedViewFile?.startLine ?? 1)
            ScrollView(.vertical) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(lines.enumerated()), id: \.offset) { idx, lineText in
                        plainCodeLineRow(lineNumber: startLineOffset + idx, text: lineText)
                    }
                }
                .padding(.vertical, 6)
            }
        } else if isLoadingRemote || store.isLoadingTurnDiffs || isAwaitingFirstLoad {
            DiffSkeletonRows(rowCount: 16, seed: 3)
                .padding(.top, 8)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .clipped()
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(lang.t("Loading file changes…", "正在加载文件变更…"))
                .accessibilityIdentifier("single-file-loading-skeleton")
        } else if let loadFailure {
            DiffLoadFailureView(
                failure: loadFailure,
                lang: lang,
                title: loadFailure.kind == .other ? lang.t("Couldn't load this file's changes", "无法获取这个文件的变更") : nil
            ) {
                Task { await loadIfNeeded(forceTurnDiffReload: true) }
            }
        } else {
            emptyDetailView
        }
    }

    private func diffLineRow(_ line: DiffLine, hiddenLineCount: Int?) -> some View {
        Group {
            if line.kind == .hunkHeader {
                DiffHunkGapRow(header: line.text, hiddenLineCount: hiddenLineCount, lang: lang)
            } else {
                let isAdd = line.kind == .addition
                let isDel = line.kind == .deletion
                let lineNum = line.displayLineNumber.map(String.init) ?? ""
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(lineNum)
                        .font(.system(size: 11.5, design: .monospaced))
                        .foregroundStyle(
                            isDel
                                ? AntigravityTheme.statusError.opacity(0.85)
                                : (isAdd ? AntigravityTheme.statusDone.opacity(0.85) : AntigravityTheme.inkMuted)
                        )
                        .frame(width: 34, alignment: .trailing)

                    Text(isAdd ? "+" : (isDel ? "-" : " "))
                        .font(.system(size: 12, weight: .bold, design: .monospaced))
                        .foregroundStyle(
                            isAdd
                                ? AntigravityTheme.statusDone
                                : (isDel ? AntigravityTheme.statusError : .clear)
                        )
                        .frame(width: 10)

                    Text(line.text.isEmpty ? " " : line.text)
                        .font(.system(size: 12.5, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.leading, 10)
                .padding(.trailing, 14)
                .padding(.vertical, 3)
                .frame(minHeight: 22)
                .background(
                    isAdd
                        ? AntigravityTheme.surfaceDiffAdd
                        : (isDel ? AntigravityTheme.surfaceDiffRemove : Color.clear)
                )
            }
        }
    }

    private func plainCodeLineRow(lineNumber: Int, text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Text("\(lineNumber)")
                .font(.system(size: 11.5, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .frame(width: 36, alignment: .trailing)

            Text(text.isEmpty ? " " : text)
                .font(.system(size: 12.5, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, 10)
        .padding(.trailing, 14)
        .padding(.vertical, 2.5)
        .frame(minHeight: 21)
    }

    private var emptyDetailView: some View {
        VStack(spacing: 14) {
            AntigravityFileIconView(path: displayPath, size: 34)

            Text(fileName)
                .font(.system(size: 15, weight: .semibold, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkReading)

            if let ca = matchedCodeAction, ca.hasMeaningfulDescription {
                Text(ca.description)
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 24)
            }

            Text(
                lang.t(
                    "Line-by-line patch content was not included by this host for this step.",
                    "当前主机未返回此步骤的逐行变更内容。"
                )
            )
            .font(.system(size: 12.5))
            .foregroundStyle(AntigravityTheme.inkMuted)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 28)

            if hasValidFilePath {
                Button {
                    copyText(displayPath)
                    withAnimation(.easeInOut(duration: 0.16)) { didCopy = true }
                } label: {
                    Label(
                        didCopy ? lang.t("Copied path", "已复制路径") : lang.t("Copy file path", "复制文件路径"),
                        systemImage: didCopy ? "checkmark" : "doc.on.doc"
                    )
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 9)
                    .background(AntigravityTheme.surfacePill, in: Capsule())
                }
                .buttonStyle(.plain)
            } else if showsReviewAllFiles && totalChangedFilesCount > 0 {
                Button {
                    store.presentedSheet = nil
                    dismiss()
                    store.currentRoute = .turnDiffReview
                } label: {
                    Label(
                        lang.t("Review changed files", "查看变更文件"),
                        systemImage: "rectangle.stack"
                    )
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 9)
                    .background(AntigravityTheme.surfacePill, in: Capsule())
                }
                .buttonStyle(.plain)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(24)
    }

    private var openFullReviewFooter: some View {
        Button {
            store.selectedDiffFilePath = displayPath
            store.presentedSheet = nil
            dismiss()
            store.currentRoute = .turnDiffReview
        } label: {
            HStack {
                Image(systemName: "rectangle.stack")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                Text(
                    lang.t(
                        "Review all \(totalChangedFilesCount) changed files",
                        "审查全部 \(totalChangedFilesCount) 个变更文件"
                    )
                )
                .font(.system(size: 13.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(AntigravityTheme.surfaceCard)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("btn-single-file-open-full-review")
    }

    private func copyText(_ text: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
    }
}
