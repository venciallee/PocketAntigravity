import XCTest
@testable import AntigravityData

final class MentionAutocompleteEngineTests: XCTestCase {

    func testActiveMentionContextTriggersOnBareAtAndKeywordsAndIgnoresEmails() {
        let bare = MentionAutocompleteEngine.activeMentionContext(in: "@")
        XCTAssertNotNil(bare)
        XCTAssertEqual(bare?.query, "")
        XCTAssertTrue(bare?.isBareTrigger == true)

        let mid = MentionAutocompleteEngine.activeMentionContext(in: "check @read")
        XCTAssertNotNil(mid)
        XCTAssertEqual(mid?.query, "read")
        XCTAssertFalse(mid?.isBareTrigger == true)

        XCTAssertNil(MentionAutocompleteEngine.activeMentionContext(in: "dev@example.com"))
        XCTAssertNil(MentionAutocompleteEngine.activeMentionContext(in: "check @read "))
        XCTAssertNil(MentionAutocompleteEngine.activeMentionContext(in: "plain message"))
    }

    func testApplySelectionRemovesOnlyActiveMentionToken() {
        XCTAssertEqual(MentionAutocompleteEngine.applySelection(toDraft: "check @read"), "check ")
        XCTAssertEqual(MentionAutocompleteEngine.applySelection(toDraft: "@"), "")
        XCTAssertEqual(MentionAutocompleteEngine.applySelection(toDraft: "keep this "), "keep this ")
    }

    func testBuildCandidatesSeparatesCloudAndRemoteControl() {
        let hostFiles = [
            WorkspaceFileSearchItem(
                path: "README.md",
                displayName: "README.md",
                uri: "file:///Users/dev/app/README.md",
                isRecent: true
            )
        ]
        let rules = [
            RuleSummary(name: "swift-style", scope: "Workspace", preview: "Strict Swift 6 concurrency")
        ]
        let conversations = [
            CascadeSummary(
                cascadeId: "cas-1",
                title: "Auth refactor",
                projectSlug: "app",
                workspaceUri: "file:///Users/dev/app",
                status: .done,
                stepCount: 3
            )
        ]
        let plugins = [
            PluginCatalogItem(
                id: "chrome-devtools",
                name: "Chrome DevTools",
                provider: "Google",
                description: "Inspect tabs",
                isInstalled: true,
                isEnabled: true
            )
        ]

        let remote = MentionAutocompleteEngine.buildCandidates(
            query: "",
            isCloudSession: false,
            hostSearchFiles: hostFiles,
            rules: rules,
            conversations: conversations,
            plugins: plugins
        )
        XCTAssertTrue(remote.contains(where: { $0.category == .files && $0.isRecent }))
        XCTAssertTrue(remote.contains(where: { $0.category == .rules }))
        XCTAssertTrue(remote.contains(where: { $0.category == .mentions }))
        XCTAssertTrue(remote.contains(where: { $0.category == .plugins }))

        let cloud = MentionAutocompleteEngine.buildCandidates(
            query: "",
            isCloudSession: true,
            hostSearchFiles: hostFiles,
            rules: rules,
            conversations: conversations,
            plugins: plugins
        )
        XCTAssertFalse(cloud.contains(where: { $0.category == .files }))
        XCTAssertFalse(cloud.contains(where: { $0.category == .folder }))
        XCTAssertFalse(cloud.contains(where: { $0.category == .plugins }))
        XCTAssertTrue(cloud.contains(where: { $0.category == .rules }))
        XCTAssertTrue(cloud.contains(where: { $0.category == .mentions }))
    }

    func testToAttachmentChipPreservesTrueKindAndTargetUri() {
        let conv = ContextCandidateItem(
            id: "conv:cas-42",
            category: .mentions,
            title: "Auth refactor",
            subtitle: "Conversation",
            chipLabel: "@Auth refactor",
            targetUri: "cas-42"
        )
        let convChip = MentionAutocompleteEngine.toAttachmentChip(candidate: conv, workspaceUri: "file:///Users/dev/app")
        XCTAssertEqual(convChip.kind, .conversationMention)
        XCTAssertEqual(convChip.targetUri, "cas-42")

        let rule = ContextCandidateItem(
            id: "rule:swift-style",
            category: .rules,
            title: "swift-style",
            subtitle: "Workspace rule",
            chipLabel: "@rule:swift-style",
            targetUri: "rule://workspace/swift-style"
        )
        let ruleChip = MentionAutocompleteEngine.toAttachmentChip(candidate: rule, workspaceUri: "file:///Users/dev/app")
        XCTAssertEqual(ruleChip.kind, .ruleMention)
        XCTAssertEqual(ruleChip.targetUri, "rule://workspace/swift-style")

        let plugin = ContextCandidateItem(
            id: "plugin:swarm",
            category: .plugins,
            title: "Swarm",
            subtitle: "Plugin",
            chipLabel: "@Swarm",
            targetUri: "plugin://swarm"
        )
        let pluginChip = MentionAutocompleteEngine.toAttachmentChip(candidate: plugin, workspaceUri: "file:///Users/dev/app")
        XCTAssertEqual(pluginChip.kind, .pluginMention)
        XCTAssertEqual(pluginChip.targetUri, "plugin://swarm")
    }

    func testHostCapabilityRegistersSearchWorkspaceFiles() {
        XCTAssertEqual(HostCapability.capability(forMethod: "SearchWorkspaceFiles"), .workspaceFileSearch)
        XCTAssertTrue(HostCapability.allRegisteredMethods.contains("SearchWorkspaceFiles"))
        XCTAssertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("SearchWorkspaceFiles"))
    }

    func testAddContextTriggersAndGoogleDrivePluginDetection() {
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: ""), "@")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "Fix bug"), "Fix bug @")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "Fix bug "), "Fix bug @")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "Fix bug @"), "Fix bug @")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "", token: "@drive:"), "@drive:")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "Check", token: "@drive:"), "Check @drive:")

        XCTAssertEqual(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: ""), "/")
        XCTAssertEqual(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: "   "), "/")
        XCTAssertEqual(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: "/pl"), "/pl")
        XCTAssertEqual(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: "/plan "), "/plan /")
        XCTAssertNil(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: "Fix auth timeout"))

        let disabledDrive = PluginCatalogItem(
            id: "antigravity-plugins-official/plugin/gdrive",
            name: "Google Drive",
            provider: "Google",
            description: "Search, upload, download, and share files.",
            isInstalled: true,
            isEnabled: false,
            directoryName: "gdrive"
        )
        XCTAssertTrue(MentionAutocompleteEngine.isGoogleDrivePlugin(disabledDrive))
        XCTAssertFalse(MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: [disabledDrive]))

        var enabledDrive = disabledDrive
        enabledDrive.isEnabled = true
        XCTAssertTrue(MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: [enabledDrive]))

        let unrelated = PluginCatalogItem(
            id: "plugin-github",
            name: "GitHub",
            provider: "GitHub",
            description: "PRs and Issues",
            isInstalled: true,
            isEnabled: true
        )
        XCTAssertFalse(MentionAutocompleteEngine.isGoogleDrivePlugin(unrelated))
        XCTAssertFalse(MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: [unrelated]))
    }

    func testMentionJsonAndProtobufRoundTripAndCloudOnePlatformEncoding() {
        // 1. JSON step decoder extracts file, mention (rule/conversation/plugin), and codeQuote chips
        let stepJson: JSONValue = .object([
            "stepIndex": .int(0),
            "type": .string("CORTEX_STEP_TYPE_USER_INPUT"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "userInput": .object([
                "userResponse": .string("/plan /grill-me Audit auth"),
                "items": .array([
                    .object(["text": .string("/plan /grill-me Audit auth")]),
                    .object(["item": .object(["file": .object([
                        "absoluteUri": .string("file:///Users/dev/app/README.md"),
                        "label": .string("@README.md")
                    ])])]),
                    .object(["item": .object(["mention": .object([
                        "kind": .string("rule_mention"),
                        "targetUri": .string("rule://workspace/AGENTS.md"),
                        "label": .string("@rule:AGENTS.md")
                    ])])]),
                    .object(["item": .object(["mention": .object([
                        "kind": .string("conversation_mention"),
                        "targetUri": .string("cas-prev-1"),
                        "label": .string("@Auth Refactor")
                    ])])]),
                    .object(["item": .object(["mention": .object([
                        "kind": .string("plugin_mention"),
                        "targetUri": .string("plugin://github"),
                        "label": .string("@GitHub")
                    ])])]),
                    .object(["item": .object(["codeQuote": .object([
                        "uri": .string("file:///Users/dev/app/auth.go#L12"),
                        "label": .string("auth.go:12")
                    ])])])
                ])
            ])
        ])
        let decoded = AntigravityRPCClient.decodeJSONStep(stepJson, cascadeId: "cas-rt", fallbackIndex: 0)
        XCTAssertNotNil(decoded)
        XCTAssertEqual(decoded?.userInput, "/plan /grill-me Audit auth")
        XCTAssertTrue(decoded?.attachedMentions.contains("@README.md") == true)
        XCTAssertTrue(decoded?.attachedMentions.contains("@rule:AGENTS.md") == true)
        XCTAssertTrue(decoded?.attachedMentions.contains("@Auth Refactor") == true)
        XCTAssertTrue(decoded?.attachedMentions.contains("@GitHub") == true)
        XCTAssertTrue(decoded?.attachedMentions.contains("auth.go:12") == true)

        // 2. DirectOnePlatformCodec encodes rule/plugin mentions as explicit text context (never as file URIs)
        let chips = [
            ComposerAttachmentChip(kind: .fileMention, label: "@README.md", targetUri: "file:///Users/dev/app/README.md"),
            ComposerAttachmentChip(kind: .folder, label: "@src/", targetUri: "file:///Users/dev/app/src/"),
            ComposerAttachmentChip(kind: .conversationMention, label: "@Auth Refactor", targetUri: "cas-prev-1"),
            ComposerAttachmentChip(kind: .ruleMention, label: "@rule:AGENTS.md", targetUri: "rule://workspace/AGENTS.md"),
            ComposerAttachmentChip(kind: .pluginMention, label: "@GitHub", targetUri: "plugin://github")
        ]
        let encodedCloud = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId: "cas-cloud-1",
            messageText: "/plan Review cloud context",
            attachments: chips
        )
        let encodedText = String(decoding: encodedCloud, as: UTF8.self)
        XCTAssertTrue(encodedText.contains("[Attached rule: @rule:AGENTS.md]"))
        XCTAssertTrue(encodedText.contains("[Attached plugin: @GitHub]"))
        XCTAssertFalse(encodedText.contains("rule://workspace/AGENTS.md"))
        XCTAssertFalse(encodedText.contains("plugin://github"))

        // 3. ProtobufStepCodec decodes file (field 5), folder (field 2), codeQuote (field 10), and conversation (field 23)
        func protoField(_ fieldNum: Int, _ payload: Data) -> Data {
            var out = Data()
            var tag = (fieldNum << 3) | 2
            while tag >= 0x80 {
                out.append(UInt8((tag & 0x7F) | 0x80))
                tag >>= 7
            }
            out.append(UInt8(tag))
            var len = payload.count
            while len >= 0x80 {
                out.append(UInt8((len & 0x7F) | 0x80))
                len >>= 7
            }
            out.append(UInt8(len))
            out.append(payload)
            return out
        }
        func protoVarintField(_ fieldNum: Int, _ value: Int) -> Data {
            Data([UInt8((fieldNum << 3) | 0), UInt8(value)])
        }

        let fileItem = protoField(2, protoField(1, protoField(5, Data("file:///Users/dev/app/README.md".utf8))))
        let dirItem = protoField(2, protoField(2, protoField(5, Data("file:///Users/dev/app/src/".utf8))))
        let quoteItem = protoField(2, protoField(10, protoField(1, Data("auth.go:12".utf8))))
        let convItem = protoField(
            2,
            protoField(23, protoField(1, Data("cas-prev-1".utf8)) + protoField(2, Data("@Auth Refactor".utf8)))
        )
        let userInput = protoField(2, Data("/plan Review cloud context".utf8))
            + protoField(3, fileItem)
            + protoField(3, dirItem)
            + protoField(3, quoteItem)
            + protoField(3, convItem)
        let stepMsg = protoVarintField(1, 14) + protoVarintField(4, 3) + protoField(19, userInput)
        let respData = protoField(1, stepMsg)
        let protoSteps = ProtobufStepCodec.decodeStepsResponse(respData, cascadeId: "cas-cloud-1")
        XCTAssertEqual(protoSteps.count, 1)
        let mentions = protoSteps[0].attachedMentions
        XCTAssertTrue(mentions.contains("@README.md"), "Expected @README.md in \(mentions)")
        XCTAssertTrue(mentions.contains("@src/"), "Expected @src/ in \(mentions)")
        XCTAssertTrue(mentions.contains("auth.go:12"), "Expected auth.go:12 in \(mentions)")
        XCTAssertTrue(mentions.contains("@Auth Refactor"), "Expected @Auth Refactor in \(mentions)")
    }

    @MainActor
    func testImmediateClientSlashActionsAndModeAliasAndNewClearsAttachments() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let initialAttachment = ComposerAttachmentChip(
            kind: .fileMention,
            label: "@README.md",
            targetUri: "file:///Users/dev/app/README.md"
        )
        store.composerAttachments = [initialAttachment]

        // Typing `/mode` + Send must open Model Picker (alias for `/model`), never silently toggle legacy Planning/Fast
        let modeBefore = store.selectedModelConfig.mode
        store.composerDraftText = "/mode"
        store.sendCurrentDraft()
        XCTAssertEqual(store.presentedSheet, .modelAndMode)
        XCTAssertEqual(store.composerDraftText, "")
        XCTAssertEqual(store.selectedModelConfig.mode, modeBefore)

        // `/permissions` opens Permissions Preset sheet
        store.presentedSheet = nil
        store.composerDraftText = "/permissions"
        store.sendCurrentDraft()
        XCTAssertEqual(store.presentedSheet, .permissionsPreset)

        // `/voice` is no longer a fake local client action
        XCTAssertNil(SlashCommandItem.matchImmediateClientAction(for: "/voice"))

        // `/clear` (alias for `/new`) clears stale composerAttachments before creating fresh thread
        store.presentedSheet = nil
        store.composerAttachments = [initialAttachment]
        store.composerDraftText = "/clear"
        store.sendCurrentDraft()
        XCTAssertTrue(store.composerAttachments.isEmpty, "/new (/clear) must clear stale @ mention chips")
    }

    func testParseSearchWorkspaceFilesResponseHandlesRecentFilesAndDirectories() {
        let resp: [String: JSONValue] = [
            "recentFiles": .array([
                .object([
                    "path": .string("README.md"),
                    "displayName": .string("README.md"),
                    "uri": .string("file:///Users/dev/app/README.md"),
                    "isRecent": .bool(true)
                ])
            ]),
            "files": .array([
                .object([
                    "path": .string("src/"),
                    "displayName": .string("src/"),
                    "isDirectory": .bool(true)
                ]),
                .string("internal/auth.go")
            ])
        ]
        let parsed = AntigravityRPCClient.parseSearchWorkspaceFilesResponse(resp, workspaceUri: "file:///Users/dev/app")
        XCTAssertEqual(parsed.count, 3)
        XCTAssertEqual(parsed[0].displayName, "README.md")
        XCTAssertTrue(parsed[0].isRecent)
        XCTAssertEqual(parsed[1].displayName, "src/")
        XCTAssertTrue(parsed[1].isDirectory)
        XCTAssertEqual(parsed[1].uri, "file:///Users/dev/app/src/")
        XCTAssertEqual(parsed[2].displayName, "auth.go")
        XCTAssertEqual(parsed[2].uri, "file:///Users/dev/app/internal/auth.go")
    }

    @MainActor
    func testSearchWorkspaceFilesRPCAndStoreFallbackAndUnimplementedNegativeCache() async {
        final class CounterBox: @unchecked Sendable {
            private let lock = NSLock()
            var hits = 0
            var returnUnimplemented = false
            func nextMode() -> Bool {
                lock.lock()
                defer { lock.unlock() }
                hits += 1
                return returnUnimplemented
            }
            func setUnimplemented(_ v: Bool) {
                lock.lock()
                returnUnimplemented = v
                lock.unlock()
            }
            func currentHits() -> Int {
                lock.lock()
                defer { lock.unlock() }
                return hits
            }
        }
        let box = CounterBox()
        MentionMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "http://127.0.0.1:8787/")!
            if url.path.hasSuffix("/SearchFiles") {
                let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"SearchFiles not implemented\"}".utf8))
            }
            if url.path.hasSuffix("/SearchWorkspaceFiles") {
                if box.nextMode() {
                    let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                    return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"SearchWorkspaceFiles not implemented\"}".utf8))
                }
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                let body = """
                {"recentFiles":[{"path":"README.md","displayName":"README.md","uri":"file:///Users/dev/app/README.md","isRecent":true}],"files":[{"path":"src/auth.swift","displayName":"auth.swift","uri":"file:///Users/dev/app/src/auth.swift"}]}
                """
                return (resp, Data(body.utf8))
            }
            let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
            return (resp, Data("{}".utf8))
        }
        defer { MentionMockURLProtocol.storage.setHandler(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MentionMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: "host-swift-mention",
            hostname: "Dev-Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:8787")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "csrf-test", urlSession: session)

        let liveStore = AntigravitySessionStore.makeLiveStore()
        liveStore.rpcClient = client
        liveStore.kmpEngine = nil

        // 1. Cloud session skips SearchWorkspaceFiles completely (0 hits)
        let cloudRes = await liveStore.searchWorkspaceFilesForMention(
            query: "auth",
            workspaceUri: "cloud://demo/repo",
            isCloudSession: true
        )
        XCTAssertTrue(cloudRes.files.isEmpty)
        XCTAssertEqual(box.currentHits(), 0)

        // 2. Local Desktop session uses pure-Swift RPC fallback when kmpEngine is nil
        let localRes = await liveStore.searchWorkspaceFilesForMention(
            query: "",
            workspaceUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertFalse(localRes.isHostUnsupported)
        XCTAssertEqual(localRes.files.count, 2)
        XCTAssertTrue(localRes.files.contains(where: { $0.displayName == "README.md" && $0.isRecent }))
        XCTAssertTrue(localRes.files.contains(where: { $0.displayName == "auth.swift" }))
        XCTAssertEqual(box.currentHits(), 1)

        // 3. Unsupported host returns explicit unsupportedMessage and negative-caches subsequent searches
        box.setUnimplemented(true)
        let unsupportedFirst = await liveStore.searchWorkspaceFilesForMention(
            query: "auth",
            workspaceUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertTrue(unsupportedFirst.isHostUnsupported)
        XCTAssertNotNil(unsupportedFirst.unsupportedMessage)
        let hitsAfterFirst = box.currentHits()
        let unsupportedCached = await liveStore.searchWorkspaceFilesForMention(
            query: "readme",
            workspaceUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertTrue(unsupportedCached.isHostUnsupported)
        XCTAssertEqual(box.currentHits(), hitsAfterFirst, "Negative-cached SearchWorkspaceFiles must skip redundant RPCs")

        // 4. Home mention filtering with activeCascadeId: "" must NOT exclude store.activeCascadeId
        let convSummary = CascadeSummary(
            cascadeId: "cid-home-mentionable",
            title: "Active Conv Mentionable From Home",
            projectSlug: "app",
            workspaceUri: "file:///Users/dev/app",
            branchName: "main",
            status: .done,
            stepCount: 2
        )
        liveStore.summaries = [convSummary]
        liveStore.activeCascadeId = convSummary.cascadeId
        let chatFiltered = liveStore.filteredMentionCandidates(
            for: "",
            isCloudSession: false,
            workspaceUri: "file:///Users/dev/app"
        )
        XCTAssertFalse(chatFiltered.contains(where: { $0.id == "conv:cid-home-mentionable" }), "Active chat must exclude itself from @ conversations")
        let homeFiltered = liveStore.filteredMentionCandidates(
            for: "",
            isCloudSession: false,
            workspaceUri: "file:///Users/dev/app",
            activeCascadeId: ""
        )
        XCTAssertTrue(homeFiltered.contains(where: { $0.id == "conv:cid-home-mentionable" }), "Home new conversation must allow mentioning all conversations")
    }

    @MainActor
    func testSelectCascadeClearsStaleComposerDraftAndAttachmentsOnConversationSwitch() {
        let liveStore = AntigravitySessionStore.makeLiveStore()
        liveStore.summaries = [
            CascadeSummary(
                cascadeId: "cid-cloud-a",
                title: "Cloud A",
                projectSlug: "repo",
                workspaceUri: "file:///home/antigravity/demo/repo",
                branchName: "main",
                status: .done,
                stepCount: 2
            ),
            CascadeSummary(
                cascadeId: "cid-local-b",
                title: "Local B",
                projectSlug: "app",
                workspaceUri: "file:///Users/dev/app",
                branchName: "main",
                status: .done,
                stepCount: 2
            )
        ]
        liveStore.selectCascade("cid-cloud-a")
        liveStore.composerDraftText = "@"
        liveStore.composerAttachments = [
            ComposerAttachmentChip(kind: .ruleMention, label: "@rule:AGENTS.md", targetUri: "rule://workspace/AGENTS.md")
        ]

        // Re-selecting the same cascade preserves the in-progress draft & chips
        liveStore.selectCascade("cid-cloud-a")
        XCTAssertEqual(liveStore.composerDraftText, "@")
        XCTAssertEqual(liveStore.composerAttachments.count, 1)

        // Switching to a different conversation clears stale draft & chips so they never leak across chats
        liveStore.selectCascade("cid-local-b")
        XCTAssertEqual(liveStore.composerDraftText, "")
        XCTAssertTrue(liveStore.composerAttachments.isEmpty)
    }
}

private final class MentionMockHandlerBox: @unchecked Sendable {
    private let lock = NSLock()
    private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?

    func setHandler(_ h: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        handler = h
        lock.unlock()
    }

    func currentHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
        lock.lock()
        defer { lock.unlock() }
        return handler
    }
}

private final class MentionMockURLProtocol: URLProtocol, @unchecked Sendable {
    static let storage = MentionMockHandlerBox()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.storage.currentHandler() else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (resp, data) = try handler(request)
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}
