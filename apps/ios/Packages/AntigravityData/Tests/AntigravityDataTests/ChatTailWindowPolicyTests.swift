import Foundation
import Testing
@testable import AntigravityData

struct ChatTailWindowPolicyTests {
    @Test
    func initialOpenSlicesLastPageAndAppendsNeverEvictTopItem() {
        let initialIds = (0..<80).map { "item-\($0)" }
        let initial = ChatTailWindowPolicy.resolve(
            itemIds: initialIds,
            anchoredTopItemId: nil,
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: 0,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(initial.hiddenPrefixCount == 20)
        #expect(initial.nextAnchoredTopItemId == "item-20")
        #expect(initial.nextAnchoredHiddenPrefixCount == 20)
        #expect(!initial.didBackfillHistoryPrepend)

        // User sends a message + assistant streams 15 new items at the tail.
        let afterSendIds = (0..<96).map { "item-\($0)" }
        let afterSend = ChatTailWindowPolicy.resolve(
            itemIds: afterSendIds,
            anchoredTopItemId: initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount: initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount: initialIds.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(afterSend.hiddenPrefixCount == 20)
        #expect(afterSend.nextAnchoredTopItemId == "item-20")
        #expect(afterSend.nextAnchoredHiddenPrefixCount == 20)
        #expect(!afterSend.didBackfillHistoryPrepend)
    }

    @Test
    func historyBackfillPrependReanchorsToTailAndFlagsBackfill() {
        let optimisticOnly = ["cas-1-80-user"]
        let initial = ChatTailWindowPolicy.resolve(
            itemIds: optimisticOnly,
            anchoredTopItemId: nil,
            anchoredHiddenPrefixCount: 0,
            previousTotalCount: 0,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(initial.hiddenPrefixCount == 0)
        #expect(initial.nextAnchoredTopItemId == "cas-1-80-user")
        #expect(!initial.didBackfillHistoryPrepend)

        let hydrated = (0..<80).map { "cas-1-\($0)-assistant" } + ["cas-1-80-user"]
        let afterBackfill = ChatTailWindowPolicy.resolve(
            itemIds: hydrated,
            anchoredTopItemId: initial.nextAnchoredTopItemId,
            anchoredHiddenPrefixCount: initial.nextAnchoredHiddenPrefixCount,
            previousTotalCount: optimisticOnly.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(afterBackfill.didBackfillHistoryPrepend)
        #expect(afterBackfill.hiddenPrefixCount == 21)
        #expect(afterBackfill.nextAnchoredTopItemId == "cas-1-21-assistant")
    }

    @Test
    func expandOlderPagePullsAnchorEarlierAndKeepsItStableAcrossTailAppends() {
        let ids = (0..<140).map { "item-\($0)" }
        let expanded1 = ChatTailWindowPolicy.expandOlderPage(
            itemIds: ids,
            currentHiddenPrefixCount: 80,
            pageSize: 60
        )
        #expect(expanded1.hiddenPrefixCount == 20)
        #expect(expanded1.anchoredTopItemId == "item-20")

        let expanded2 = ChatTailWindowPolicy.expandOlderPage(
            itemIds: ids,
            currentHiddenPrefixCount: expanded1.hiddenPrefixCount,
            pageSize: 60
        )
        #expect(expanded2.hiddenPrefixCount == 0)
        #expect(expanded2.anchoredTopItemId == "item-0")

        let afterAppend = ChatTailWindowPolicy.resolve(
            itemIds: ids + ["item-140", "item-141"],
            anchoredTopItemId: expanded2.anchoredTopItemId,
            anchoredHiddenPrefixCount: expanded2.hiddenPrefixCount,
            previousTotalCount: ids.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(afterAppend.hiddenPrefixCount == 0)
        #expect(afterAppend.nextAnchoredTopItemId == "item-0")
    }

    @Test
    func revertShrinkingListReanchorsGracefully() {
        let fullIds = (0..<90).map { "item-\($0)" }
        let revertedIds = (0..<25).map { "item-\($0)" }
        let resolved = ChatTailWindowPolicy.resolve(
            itemIds: revertedIds,
            anchoredTopItemId: "item-30",
            anchoredHiddenPrefixCount: 30,
            previousTotalCount: fullIds.count,
            pageSize: 60,
            disableWindowing: false
        )
        #expect(resolved.hiddenPrefixCount == 0)
        #expect(resolved.nextAnchoredTopItemId == "item-0")
        #expect(!resolved.didBackfillHistoryPrepend)
    }

    @Test
    @MainActor
    func cachedEmbedResourceIsSynchronouslyReadableForFrameZeroSeeding() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let pngData = Data([0x89, 0x50, 0x4E, 0x47])
        let resource = ResolvedEmbedResource(
            uri: "file:///Users/dev/demo-repo/screenshots/preview.png",
            normalizedPath: "/Users/dev/demo-repo/screenshots/preview.png",
            mimeType: "image/png",
            textContent: nil,
            binaryData: pngData,
            source: .remoteHost
        )
        store.storeResolvedEmbedInCache(resource)

        let hit = store.cachedEmbedResource(for: "file:///Users/dev/demo-repo/screenshots/preview.png")
        #expect(hit?.binaryData == pngData)
        #expect(hit?.mimeType == "image/png")
    }

    @Test
    func markdownInlineFastPathSkipsPillTextKitForPlainAndRichTextWithoutPills() {
        let plainParagraph = AntigravityMarkdownParser.parse("Hello **bold** *italic* [docs](https://example.com) ~~old~~.")
        if case .paragraph(_, let inlines) = plainParagraph.first {
            #expect(!MarkdownInline.requiresPillLayoutManager(inlines))
            let cache: [[MarkdownInline]: Int] = [inlines: 1]
            #expect(cache[inlines] == 1)
        } else {
            Issue.record("Expected paragraph block")
        }

        let codeParagraph = AntigravityMarkdownParser.parse("Run `swift test` to verify.")
        if case .paragraph(_, let inlines) = codeParagraph.first {
            #expect(MarkdownInline.requiresPillLayoutManager(inlines))
        } else {
            Issue.record("Expected paragraph block with inline code")
        }

        let nestedCodeLink = AntigravityMarkdownParser.parse("Open **[`App.swift`](file:///Users/dev/demo/App.swift)** now.")
        if case .paragraph(_, let inlines) = nestedCodeLink.first {
            #expect(MarkdownInline.requiresPillLayoutManager(inlines))
        } else {
            Issue.record("Expected paragraph block with nested inline code")
        }

        let kbdParagraph = AntigravityMarkdownParser.parse("Press <kbd>Cmd</kbd> to search.")
        if case .paragraph(_, let inlines) = kbdParagraph.first {
            #expect(MarkdownInline.requiresPillLayoutManager(inlines))
        } else {
            Issue.record("Expected paragraph block with keyboard key")
        }
    }
}
