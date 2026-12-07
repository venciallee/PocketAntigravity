import Foundation

/// Immutable, precomputed chat timeline projection produced off the main actor.
public struct ChatDisplayItemsProjection: Sendable {
    public let cascadeId: String
    public let epoch: UInt64
    public let revision: UInt64
    public let canonicalSteps: [CascadeStep]
    public let displayItems: [CascadeDisplayItem]
    public let harvestedEmbeds: [ResolvedEmbedResource]

    public init(
        cascadeId: String,
        epoch: UInt64,
        revision: UInt64,
        canonicalSteps: [CascadeStep],
        displayItems: [CascadeDisplayItem],
        harvestedEmbeds: [ResolvedEmbedResource]
    ) {
        self.cascadeId = cascadeId
        self.epoch = epoch
        self.revision = revision
        self.canonicalSteps = canonicalSteps
        self.displayItems = displayItems
        self.harvestedEmbeds = harvestedEmbeds
    }
}

/// Immutable, precomputed conversation search projection produced off the main actor.
public struct ConversationSearchProjection: Sendable {
    public let query: String
    public let epoch: UInt64
    public let matches: [CascadeSummary]

    public init(query: String, epoch: UInt64, matches: [CascadeSummary]) {
        self.query = query
        self.epoch = epoch
        self.matches = matches
    }
}

/// Dedicated background Swift `actor` that owns all CPU-intensive data projection work
/// (`canonicalizeSteps`, `buildDisplayItems`, embed resource extraction, and search filtering)
/// with monotonic `revision` and per-cascade `epoch` fencing so `@MainActor` only performs
/// O(1) snapshot swaps and UI rendering.
public actor SessionProjectionEngine {
    private var nextRevision: UInt64 = 0
    private var latestEpochByCascadeId: [String: UInt64] = [:]
    private var latestSearchEpoch: UInt64 = 0

    public init() {}

    /// Advances and returns the latest epoch for `cascadeId` (used on switch/refresh to fence stale results).
    public func advanceEpoch(for cascadeId: String) -> UInt64 {
        let next = (latestEpochByCascadeId[cascadeId] ?? 0) &+ 1
        latestEpochByCascadeId[cascadeId] = next
        return next
    }

    /// Computes canonicalized steps, grouped `CascadeDisplayItem`s, and harvested embed resources
    /// entirely off `@MainActor`. Returns `nil` if a newer epoch has already superseded `epoch`.
    public func buildChatProjection(
        cascadeId: String,
        steps: [CascadeStep],
        epoch: UInt64? = nil,
        includeEmbedHarvest: Bool = true
    ) -> ChatDisplayItemsProjection? {
        let resolvedEpoch: UInt64
        if let epoch {
            if let current = latestEpochByCascadeId[cascadeId], epoch < current {
                return nil
            }
            latestEpochByCascadeId[cascadeId] = max(latestEpochByCascadeId[cascadeId] ?? 0, epoch)
            resolvedEpoch = epoch
        } else {
            resolvedEpoch = advanceEpoch(for: cascadeId)
        }

        let canonical = CascadeStep.canonicalizeSteps(steps)
        let displayItems = CascadeDisplayItem.buildDisplayItems(from: canonical)
        let embeds = includeEmbedHarvest ? Self.extractEmbedResources(from: canonical) : []

        if let current = latestEpochByCascadeId[cascadeId], resolvedEpoch < current {
            return nil
        }

        nextRevision &+= 1
        return ChatDisplayItemsProjection(
            cascadeId: cascadeId,
            epoch: resolvedEpoch,
            revision: nextRevision,
            canonicalSteps: canonical,
            displayItems: displayItems,
            harvestedEmbeds: embeds
        )
    }

    /// Extracts `<agent-embed>` / file-view resources off the main thread.
    public nonisolated static func extractEmbedResources(from steps: [CascadeStep]) -> [ResolvedEmbedResource] {
        guard !steps.isEmpty else { return [] }
        var byPath: [String: ResolvedEmbedResource] = [:]
        var orderedPaths: [String] = []
        for step in steps {
            if let ca = step.codeAction, let content = ca.fileContent, !content.isEmpty {
                let norm = ResolvedEmbedResource.normalizePath(ca.targetFileUri)
                if byPath[norm]?.textContent != content {
                    if byPath[norm] == nil {
                        orderedPaths.append(norm)
                    }
                    byPath[norm] = ResolvedEmbedResource(
                        uri: ca.targetFileUri,
                        normalizedPath: norm,
                        mimeType: ResolvedEmbedResource.inferredMimeType(for: ca.targetFileUri),
                        textContent: content,
                        binaryData: Data(content.utf8),
                        source: .trajectoryStep
                    )
                }
            }
            if let vf = step.viewFile, let content = vf.fileContent, !content.isEmpty {
                let norm = ResolvedEmbedResource.normalizePath(vf.fileUri)
                if byPath[norm]?.textContent != content {
                    if byPath[norm] == nil {
                        orderedPaths.append(norm)
                    }
                    byPath[norm] = ResolvedEmbedResource(
                        uri: vf.fileUri,
                        normalizedPath: norm,
                        mimeType: ResolvedEmbedResource.inferredMimeType(for: vf.fileUri),
                        textContent: content,
                        binaryData: Data(content.utf8),
                        source: .trajectoryStep
                    )
                }
            }
        }
        return orderedPaths.compactMap { byPath[$0] }
    }

    /// Runs case-insensitive conversation search off `@MainActor` with monotonic epoch fencing.
    public func filterConversations(
        summaries: [CascadeSummary],
        displayTitlesById: [String: String],
        query: String,
        limit: Int = 100
    ) -> ConversationSearchProjection {
        latestSearchEpoch &+= 1
        let epoch = latestSearchEpoch
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            return ConversationSearchProjection(
                query: trimmed,
                epoch: epoch,
                matches: Array(summaries.prefix(min(limit, 12)))
            )
        }
        let q = trimmed.lowercased()
        var matches: [CascadeSummary] = []
        matches.reserveCapacity(min(summaries.count, limit))
        for summary in summaries {
            let title = displayTitlesById[summary.cascadeId] ?? summary.title
            if title.lowercased().contains(q)
                || summary.projectSlug.lowercased().contains(q)
                || summary.statusSubtitle.lowercased().contains(q)
                || summary.branchName.lowercased().contains(q)
                || (summary.lastMessagePreview?.lowercased().contains(q) ?? false) {
                matches.append(summary)
                if matches.count >= limit { break }
            }
        }
        return ConversationSearchProjection(query: trimmed, epoch: epoch, matches: matches)
    }

    /// Clears cached epochs (e.g. on sign-out / disconnect).
    public func reset() {
        latestEpochByCascadeId.removeAll()
        latestSearchEpoch &+= 1
    }
}
