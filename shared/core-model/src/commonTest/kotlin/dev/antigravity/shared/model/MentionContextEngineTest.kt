package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MentionContextEngineTest {

    @Test
    fun activeMentionContext_triggersOnBareAtAndKeywords_ignoresEmailsAndTrailingSpace() {
        val bare = MentionContextEngine.activeMentionContext("@")
        assertNotNull(bare)
        assertEquals("", bare.query)
        assertEquals(0, bare.tokenStartIndex)
        assertTrue(bare.isBareTrigger)

        val midSentence = MentionContextEngine.activeMentionContext("please check @read")
        assertNotNull(midSentence)
        assertEquals("read", midSentence.query)
        assertEquals(13, midSentence.tokenStartIndex)
        assertFalse(midSentence.isBareTrigger)

        assertNull(MentionContextEngine.activeMentionContext("contact dev@example.com"))
        assertNull(MentionContextEngine.activeMentionContext("check @read "))
        assertNull(MentionContextEngine.activeMentionContext("hello world"))
    }

    @Test
    fun applySelection_removesOnlyActiveMentionToken() {
        assertEquals("please check ", MentionContextEngine.applySelection("please check @read"))
        assertEquals("", MentionContextEngine.applySelection("@"))
        assertEquals("unchanged text ", MentionContextEngine.applySelection("unchanged text "))
    }

    @Test
    fun buildCandidates_filtersCloudVsRemoteControlProperly() {
        val hostFiles = listOf(
            WorkspaceFileSearchItem(
                path = "README.md",
                displayName = "README.md",
                uri = "file:///Users/dev/app/README.md",
                isRecent = true,
            ),
            WorkspaceFileSearchItem(
                path = "src/ratelimit.go",
                displayName = "ratelimit.go",
                uri = "file:///Users/dev/app/src/ratelimit.go",
                isRecent = false,
            ),
        )
        val rules = listOf(
            RuleSummary(name = "go-conventions", scope = "Workspace", preview = "Table-driven tests"),
        )
        val conversations = listOf(
            CascadeSummary(
                cascadeId = "cas-123",
                title = "Rate limiter design",
                workspaceUri = "file:///Users/dev/app",
                projectSlug = "app",
                status = CortexStepStatus.DONE,
                stepCount = 3,
            ),
        )
        val plugins = listOf(
            PluginCatalogItem(
                id = "chrome-devtools",
                name = "Chrome DevTools",
                summary = "Inspect live browser tabs",
                isInstalled = true,
                isEnabled = true,
            ),
        )

        val remoteAll = MentionContextEngine.buildCandidates(
            query = "",
            isCloudSession = false,
            hostSearchFiles = hostFiles,
            rules = rules,
            conversations = conversations,
            plugins = plugins,
        )
        assertTrue(remoteAll.any { it.category == ContextCandidateCategory.FILES && it.isRecent })
        assertTrue(remoteAll.any { it.category == ContextCandidateCategory.RULES })
        assertTrue(remoteAll.any { it.category == ContextCandidateCategory.MENTIONS })
        assertTrue(remoteAll.any { it.category == ContextCandidateCategory.PLUGINS })

        val cloudAll = MentionContextEngine.buildCandidates(
            query = "",
            isCloudSession = true,
            hostSearchFiles = hostFiles,
            rules = rules,
            conversations = conversations,
            plugins = plugins,
        )
        assertTrue(cloudAll.none { it.category == ContextCandidateCategory.FILES })
        assertTrue(cloudAll.none { it.category == ContextCandidateCategory.FOLDER })
        assertTrue(cloudAll.none { it.category == ContextCandidateCategory.PLUGINS })
        assertTrue(cloudAll.any { it.category == ContextCandidateCategory.RULES })
        assertTrue(cloudAll.any { it.category == ContextCandidateCategory.MENTIONS })
    }

    @Test
    fun toAttachmentChip_preservesTrueKindAndTargetUri() {
        val convItem = ContextCandidateItem(
            id = "conv:cas-42",
            category = ContextCandidateCategory.MENTIONS,
            title = "Auth refactor",
            subtitle = "Conversation · core",
            chipLabel = "@Auth refactor",
            targetUri = "cas-42",
        )
        val convChip = MentionContextEngine.toAttachmentChip(convItem, workspaceUri = "file:///Users/dev/core")
        assertEquals(ComposerAttachmentChip.Kind.CONVERSATION_MENTION, convChip.kind)
        assertEquals("cas-42", convChip.targetUri)

        val ruleItem = ContextCandidateItem(
            id = "rule:swift-style",
            category = ContextCandidateCategory.RULES,
            title = "swift-style",
            subtitle = "Workspace rule",
            chipLabel = "@rule:swift-style",
            targetUri = "rule://workspace/swift-style",
        )
        val ruleChip = MentionContextEngine.toAttachmentChip(ruleItem, workspaceUri = "file:///Users/dev/core")
        assertEquals(ComposerAttachmentChip.Kind.RULE_MENTION, ruleChip.kind)
        assertEquals("rule://workspace/swift-style", ruleChip.targetUri)

        val pluginItem = ContextCandidateItem(
            id = "plugin:swarm",
            category = ContextCandidateCategory.PLUGINS,
            title = "Swarm",
            subtitle = "Multi-agent plugin",
            chipLabel = "@Swarm",
            targetUri = "plugin://swarm",
        )
        val pluginChip = MentionContextEngine.toAttachmentChip(pluginItem, workspaceUri = "file:///Users/dev/core")
        assertEquals(ComposerAttachmentChip.Kind.PLUGIN_MENTION, pluginChip.kind)
        assertEquals("plugin://swarm", pluginChip.targetUri)
    }

    @Test
    fun addContextTriggersAndGoogleDrivePluginDetection() {
        assertEquals("@", MentionContextEngine.appendMentionTrigger(""))
        assertEquals("Fix bug @", MentionContextEngine.appendMentionTrigger("Fix bug"))
        assertEquals("Fix bug @", MentionContextEngine.appendMentionTrigger("Fix bug "))
        assertEquals("Fix bug @", MentionContextEngine.appendMentionTrigger("Fix bug @"))
        assertEquals("@drive:", MentionContextEngine.appendMentionTrigger("", token = "@drive:"))
        assertEquals("Check @drive:", MentionContextEngine.appendMentionTrigger("Check", token = "@drive:"))

        assertEquals("/", MentionContextEngine.prepareSlashTriggerDraft(""))
        assertEquals("/", MentionContextEngine.prepareSlashTriggerDraft("   "))
        assertEquals("/pl", MentionContextEngine.prepareSlashTriggerDraft("/pl"))
        assertEquals("/plan /", MentionContextEngine.prepareSlashTriggerDraft("/plan "))
        assertNull(MentionContextEngine.prepareSlashTriggerDraft("Fix auth timeout"))

        val disabledDrive = PluginCatalogItem(
            id = "antigravity-plugins-official/plugin/gdrive",
            name = "Google Drive",
            summary = "Search, upload, download, and share files.",
            isInstalled = true,
            isEnabled = false,
            directoryName = "gdrive",
        )
        assertTrue(MentionContextEngine.isGoogleDrivePlugin(disabledDrive))
        assertFalse(MentionContextEngine.hasGoogleDrivePluginEnabled(listOf(disabledDrive)))

        val enabledDrive = disabledDrive.copy(isEnabled = true)
        assertTrue(MentionContextEngine.hasGoogleDrivePluginEnabled(listOf(enabledDrive)))

        val unrelated = PluginCatalogItem(
            id = "plugin-github",
            name = "GitHub",
            summary = "PRs and Issues",
            isInstalled = true,
            isEnabled = true,
        )
        assertFalse(MentionContextEngine.isGoogleDrivePlugin(unrelated))
        assertFalse(MentionContextEngine.hasGoogleDrivePluginEnabled(listOf(unrelated)))
    }
}
