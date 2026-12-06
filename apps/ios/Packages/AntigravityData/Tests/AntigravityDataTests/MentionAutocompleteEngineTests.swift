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
}
