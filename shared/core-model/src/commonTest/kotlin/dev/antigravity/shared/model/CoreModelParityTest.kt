package dev.antigravity.shared.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreModelParityTest {

    @Test
    fun testSemanticIconCoverageAndSlashCommands() {
        assertEquals(AgentPermissionPreset.entries.size, AgentPermissionPreset.entries.map { it.semanticIcon }.toSet().size)
        assertEquals(
            listOf(
                AgentPermissionPreset.REQUEST_REVIEW,
                AgentPermissionPreset.DEFAULT_POLICY,
                AgentPermissionPreset.TURBO,
            ),
            AgentPermissionPreset.availablePresets(isRemote = true),
        )
        assertEquals(
            listOf(
                AgentPermissionPreset.REQUEST_REVIEW,
                AgentPermissionPreset.DEFAULT_POLICY,
                AgentPermissionPreset.AUTO,
                AgentPermissionPreset.TURBO,
            ),
            AgentPermissionPreset.availablePresets(isRemote = false),
        )
        assertEquals(AgentPermissionPreset.TURBO, AgentPermissionPreset.defaultPreset(isRemote = true))
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, AgentPermissionPreset.defaultPreset(isRemote = false))
        assertEquals(AgentPermissionPreset.AUTO, AgentPermissionPreset.AUTO.resolveForRuntime(isRemote = false))
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, AgentPermissionPreset.AUTO.resolveForRuntime(isRemote = true))
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, AgentPermissionPreset.INHERIT_GLOBAL.resolveForRuntime(isRemote = false))
        assertEquals(AgentPermissionPreset.TURBO, AgentPermissionPreset.INHERIT_GLOBAL.resolveForRuntime(isRemote = true))

        assertTrue(SlashCommandItem.allCommands.isNotEmpty())
        assertEquals(SemanticIcon.COMMAND_PLAN, SlashCommandItem.allCommands.first { it.command == "/plan" }.icon)

        val cmds = SlashCommandItem.commands(
            isRemoteAgent = false,
            customSkills = listOf(SkillSummary(name = "kmp-sync", description = "Sync KMP core", isEnabled = true)),
        )
        assertEquals(SemanticIcon.COMMAND_CUSTOM_SKILL, cmds.first { it.command == "/kmp-sync" }.icon)
        // Core Antigravity 2.0 Web/App commands & built-in skills must all be registered
        val expectedBuiltIns = listOf(
            "/plan", "/grill-me", "/goal", "/compact", "/schedule", "/browser",
            "/boost", "/swarm", "/teamwork", "/run-workflow", "/learn", "/automation",
            "/plugin", "/new", "/model", "/permissions",
            "/generative_ui", "/agy-customizations", "/antigravity-guide",
            "/conversations", "/mcp-app-development", "/migrate-agent-settings", "/migrate-workflows",
        )
        for (expected in expectedBuiltIns) {
            assertTrue(cmds.any { it.command == expected }, "Missing official slash command $expected")
        }
        assertFalse(cmds.any { it.command == "/voice" }, "/voice must not be exposed as a fake local mock")

        // Remote agent filters local-only commands while keeping cloud-compatible commands
        val remoteCmds = SlashCommandItem.commands(isRemoteAgent = true)
        assertFalse(remoteCmds.any { it.command == "/browser" })
        assertFalse(remoteCmds.any { it.command == "/conversations" })
        assertFalse(remoteCmds.any { it.command == "/migrate-agent-settings" })
        assertTrue(remoteCmds.any { it.command == "/compact" })
        assertTrue(remoteCmds.any { it.command == "/plugin" })

        // New conversation (Home) filters thread-only commands (/compact, /new)
        val homeCmds = SlashCommandItem.commands(isRemoteAgent = false, isNewConversation = true)
        assertFalse(homeCmds.any { it.command == "/compact" })
        assertFalse(homeCmds.any { it.command == "/new" })
        assertTrue(homeCmds.any { it.command == "/plan" })
        assertTrue(homeCmds.any { it.command == "/plugin" })

        // Filtering: prefix ranking, alias matching, trailing-space dismissal & composable chaining
        val compactMatches = SlashCommandItem.filterForDraft("/co", isRemoteAgent = false)
        assertEquals("/compact", compactMatches.first().command)

        val clearAliasMatches = SlashCommandItem.filterForDraft("/clear", isRemoteAgent = false)
        assertEquals("/new", clearAliasMatches.first().command)
        assertEquals("/new", SlashCommandItem.matchImmediateClientAction("/clear")?.command)
        assertEquals("/model", SlashCommandItem.matchImmediateClientAction("/model")?.command)
        assertEquals("/permissions", SlashCommandItem.matchImmediateClientAction("/permissions")?.command)
        assertNull(SlashCommandItem.matchImmediateClientAction("/voice"))

        // Trailing space & prose suppress the autocomplete popup
        assertTrue(SlashCommandItem.filterForDraft("/plan ", isRemoteAgent = false).isEmpty())
        assertTrue(SlashCommandItem.filterForDraft("/plan refactor auth", isRemoteAgent = false).isEmpty())
        assertTrue(SlashCommandItem.filterForDraft("fix apps/ios/App", isRemoteAgent = false).isEmpty())

        // Composable chaining (`/plan /gr` -> `/plan /grill-me `)
        val chainedMatches = SlashCommandItem.filterForDraft("/plan /gr", isRemoteAgent = false)
        assertEquals("/grill-me", chainedMatches.first().command)
        assertFalse(chainedMatches.any { it.command == "/plan" })
        assertFalse(chainedMatches.any { it.executionKind == SlashCommandExecutionKind.CLIENT_ACTION })
        assertEquals(
            "/plan /grill-me ",
            SlashCommandItem.applySelection(chainedMatches.first(), "/plan /gr"),
        )
    }

    @Test
    fun testCloudDetectorUriNormalization() {
        assertTrue(AntigravityCloudDetector.isCloudWorkspaceUri("https://github.com/venciallee/iOSAntigravity"))
        assertTrue(AntigravityCloudDetector.isCloudWorkspaceUri("", cascadeId = "v1/jetski_remote_agents/123"))
        assertEquals(
            "cloud://venciallee/iOSAntigravity",
            AntigravityCloudDetector.normalizeWorkspaceUri("https://github.com/venciallee/iOSAntigravity.git", isCloud = true),
        )
        assertEquals(
            "cloud://venciallee/iOSAntigravity",
            AntigravityCloudDetector.normalizeWorkspaceUri("file:///home/antigravity/venciallee/iOSAntigravity", isCloud = true),
        )
        assertEquals("", AntigravityCloudDetector.normalizeWorkspaceUri("file:///home/antigravity", isCloud = true))
        assertTrue(AntigravityCloudDetector.isPlaygroundScratchUri("file:///Users/dev/.gemini/antigravity/playground/test"))

        assertFalse(AntigravityCloudDetector.isExplicitNoProjectSelection(""))
        assertFalse(AntigravityCloudDetector.isExplicitNoProjectSelection("   "))
        assertFalse(AntigravityCloudDetector.isExplicitNoProjectSelection("ledger-svc"))
        assertTrue(AntigravityCloudDetector.isExplicitNoProjectSelection(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME))
        assertTrue(AntigravityCloudDetector.isExplicitNoProjectSelection("No Project"))
        assertTrue(AntigravityCloudDetector.isExplicitNoProjectSelection("cloud:Recents"))
        assertTrue(AntigravityCloudDetector.isExplicitNoProjectSelection("outside-of-project"))
        assertTrue(AntigravityCloudDetector.isExplicitNoProjectSelection("无项目"))
    }

    @Test
    fun testRemoteControlTargetParserParity() {
        // Direct official QR URL with conversation query param
        val direct = RemoteHostInstance.parseRemoteControlTarget(
            "https://antigravity.google.com/r/mac09x8y7z-golden-star?p=c%2Fcas-123&authuser=2"
        )
        assertNotNull(direct)
        assertEquals("mac09x8y7z-golden-star", direct.instanceId)
        assertEquals("cas-123", direct.conversationId)
        assertEquals("2", direct.authUser)
        assertEquals("https://antigravity.google.com/r/mac09x8y7z-golden-star", direct.canonicalRelayUrlString)

        // Google AccountChooser redirect wrapper
        val wrapped = RemoteHostInstance.parseRemoteControlTarget(
            "https://accounts.google.com/AccountChooser?continue=https%3A%2F%2Fantigravity.google.com%2Fu%2F1%2Fr%2Fmac-mini-01"
        )
        assertNotNull(wrapped)
        assertEquals("mac-mini-01", wrapped.instanceId)
        assertEquals("1", wrapped.authUser)

        // Shortlink requires redirect resolution
        val shortlink = RemoteHostInstance.parseRemoteControlTarget("https://g.co/antigravity/xyz")
        assertNotNull(shortlink)
        assertTrue(shortlink.requiresRedirectResolution)

        // Bare slug
        val bare = RemoteHostInstance.parseRemoteControlTarget("mac09x8y7z-golden-star")
        assertNotNull(bare)
        assertEquals("mac09x8y7z-golden-star", bare.instanceId)

        // Direct LAN pairing URI must not be parsed as Cloud Relay target
        val pocketAgyLanUri = "pocketagy://pair?url=http://192.168.1.5:8787&csrf=secret-token"
        assertTrue(RemoteHostInstance.isDirectLanPairingUri(pocketAgyLanUri))
        assertNull(RemoteHostInstance.parseRemoteControlTarget(pocketAgyLanUri))
        assertNull(RemoteHostInstance.parseRemoteControlTarget("pocketagy://verify/agents-home"))

        val lanUri = "antigravity://pair?url=http://192.168.1.5:8787&csrf=secret-token"
        assertTrue(RemoteHostInstance.isDirectLanPairingUri(lanUri))
        assertNull(RemoteHostInstance.parseRemoteControlTarget(lanUri))

        // Vanity `antigravity.google` host MUST canonicalize to `antigravity.google.com` so cookies and SAPISIDHASH align
        assertEquals("antigravity.google.com", RemoteHostInstance.canonicalRelayHost("antigravity.google"))
        assertEquals("antigravity.google.com", RemoteHostInstance.canonicalRelayHost("ANTIGRAVITY.GOOGLE"))
        assertEquals("staging.antigravity.google.com", RemoteHostInstance.canonicalRelayHost("staging.antigravity.google"))
        val vanity = RemoteHostInstance.parseRemoteControlTarget("https://antigravity.google/r/mac09x8y7z-golden-star")
        assertNotNull(vanity)
        assertEquals("https://antigravity.google.com/r/mac09x8y7z-golden-star", vanity.canonicalRelayUrlString)
        assertEquals(
            "https://antigravity.google.com/r/mac09x8y7z-golden-star",
            RemoteHostInstance.resolveEffectiveRelayTarget("https://antigravity.google/r/mac09x8y7z-golden-star", null),
        )
    }

    @Test
    fun testCascadeDisplayItemsEvidenceGroupingAndDataUri() {
        val steps = listOf(
            CascadeStep("cas-1", 0, CortexStepType.CHECKPOINT, CortexStepStatus.DONE),
            CascadeStep("cas-1", 1, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Audit rate limiter"),
            CascadeStep("cas-1", 2, CortexStepType.VIEW_FILE, CortexStepStatus.DONE, viewFile = ViewFilePayload("file:///a.go")),
            CascadeStep("cas-1", 3, CortexStepType.SEARCH, CortexStepStatus.DONE, search = SearchPayload("Allow", "/src", 4)),
            CascadeStep("cas-1", 4, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.IN_PROGRESS, plannerResponse = PlannerResponsePayload("")),
        )
        val items = CascadeDisplayItem.buildDisplayItems(steps)
        assertEquals(2, items.size)
        assertTrue(items[0] is CascadeDisplayItem.Single)
        val group = items[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals(2, group.steps.size)
        assertEquals("cas-1-group-2", group.id)
        assertTrue(group.isRunningWork)

        // RUN_COMMAND grouping & duration formatting parity (Antigravity web parity)
        val stepsWithCmd = listOf(
            CascadeStep("cas-2", 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Run tests"),
            CascadeStep("cas-2", 1, CortexStepType.RUN_COMMAND, CortexStepStatus.DONE, runCommand = RunCommandPayload("cmd-1", "gh run view 123", cwd = "~", durationMs = 35000, exitCode = 0)),
            CascadeStep("cas-2", 2, CortexStepType.RUN_COMMAND, CortexStepStatus.DONE, runCommand = RunCommandPayload("cmd-2", "gh run watch 123", cwd = "~", durationMs = 60000, exitCode = 0)),
            CascadeStep("cas-2", 3, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload("CI passed")),
        )
        val cmdItems = CascadeDisplayItem.buildDisplayItems(stepsWithCmd)
        assertEquals(3, cmdItems.size)
        val cmdGroup = cmdItems[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals(2, cmdGroup.steps.size)
        assertEquals("1m 35s", cmdGroup.formatWorkedDuration())

        // Waiting RUN_COMMAND approval MUST remain standalone Single
        val waitingCmdStep = CascadeStep("cas-3", 1, CortexStepType.RUN_COMMAND, CortexStepStatus.WAITING, runCommand = RunCommandPayload("cmd-3", "git push", cwd = "~"))
        val waitingItems = CascadeDisplayItem.buildDisplayItems(listOf(waitingCmdStep))
        assertEquals(1, waitingItems.size)
        assertTrue(waitingItems[0] is CascadeDisplayItem.Single)

        // Status mapping parity
        assertEquals(CortexStepStatus.IN_PROGRESS, CortexStepStatus.fromJsonName("CORTEX_STEP_STATUS_GENERATING"))
        assertEquals(CortexStepStatus.CANCELLED, CortexStepStatus.fromJsonName("CORTEX_STEP_STATUS_INTERRUPTED"))

        // Data URI decoding parity
        val svgDataUri = "data:image/svg+xml;base64,PHN2Zz48Y2lyY2xlLz48L3N2Zz4="
        val resolved = ResolvedEmbedResource.decodeDataUri(svgDataUri)
        assertNotNull(resolved)
        assertTrue(resolved.isSvg)
        assertEquals("<svg><circle/></svg>", resolved.textContent)
    }

    @Test
    fun testAppAppearanceModeDefaultsAndJsonRoundTrip() {
        val defaultPrefs = AppAppearancePreferences()
        assertEquals(AppAppearanceMode.SYSTEM, defaultPrefs.appearanceMode)
        assertEquals("System", AppAppearanceMode.SYSTEM.displayTitle)
        assertEquals("Dark", AppAppearanceMode.DARK.displayTitle)
        assertEquals("Light", AppAppearanceMode.LIGHT.displayTitle)

        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        for (mode in listOf(AppAppearanceMode.SYSTEM, AppAppearanceMode.DARK, AppAppearanceMode.LIGHT)) {
            val prefs = AppAppearancePreferences(
                layoutMode = InterfaceLayoutMode.COMPACT,
                appearanceMode = mode,
            )
            val encoded = json.encodeToString(AppAppearancePreferences.serializer(), prefs)
            val decoded = json.decodeFromString(AppAppearancePreferences.serializer(), encoded)
            assertEquals(prefs, decoded)
            assertEquals(mode, decoded.appearanceMode)
        }

        // Decoding legacy payload without `appearanceMode` (and with removed `theme` key) defaults cleanly to SYSTEM
        val legacyDecoded = json.decodeFromString(
            AppAppearancePreferences.serializer(),
            """{"layoutMode":"COMFORTABLE","theme":"NORD"}""",
        )
        assertEquals(AppAppearanceMode.SYSTEM, legacyDecoded.appearanceMode)
    }

    @Test
    fun testUserGreetingFormatterNormalizationAndFallbacks() {
        // Full names collapse to given name; single-word / CJK / short initials stay clean
        assertEquals("Vencial", UserGreetingFormatter.formatGreetingName("Vencial Lee"))
        assertEquals("Venciallee", UserGreetingFormatter.formatGreetingName("Venciallee"))
        assertEquals("李明", UserGreetingFormatter.formatGreetingName("李明"))
        assertEquals("J. Smith", UserGreetingFormatter.formatGreetingName("J. Smith"))

        // Email fallback extracts readable handle and rejects numeric-only addresses
        assertEquals("Venciallee", UserGreetingFormatter.formatGreetingName(null, fallbackEmail = "venciallee@gmail.com"))
        assertEquals("Alex", UserGreetingFormatter.formatGreetingName("", fallbackEmail = "alex.chen+work@company.com"))
        assertEquals(null, UserGreetingFormatter.formatGreetingName(null, fallbackEmail = "12345678@qq.com"))

        // Rejects placeholders and raw UUIDs
        assertEquals(null, UserGreetingFormatter.formatGreetingName("unknown"))
        assertEquals(null, UserGreetingFormatter.formatGreetingName("Anonymous"))
        assertEquals(null, UserGreetingFormatter.formatGreetingName("a1b2c3d4-0001-4000-8000-000000000001"))

        // Greeting copy renders real name when available, and clean nameless fallback otherwise
        assertEquals(
            "Welcome back, Vencial.",
            UserGreetingFormatter.homeHeroGreeting("Vencial Lee"),
        )
        assertEquals(
            "Welcome back.",
            UserGreetingFormatter.homeHeroGreeting(null),
        )
        assertEquals("Your personal dev agent", UserGreetingFormatter.homeHeroSubtitle())
        assertEquals("你的个人开发智能体", UserGreetingFormatter.homeHeroSubtitle(AppLanguage.ZH_HANS))
        assertEquals("Welcome back, Vencial.", UserGreetingFormatter.compactBackdropGreeting("Vencial Lee"))
        assertEquals("Welcome back.", UserGreetingFormatter.compactBackdropGreeting(null))
    }

    @Test
    fun testInlineMediaBudgetScalesMultiPhotoBytesUnderGrpc4MbCeiling() {
        assertEquals(560 * 1024, InlineMediaBudget.perImageByteBudget(1))
        assertEquals(560 * 1024, InlineMediaBudget.perImageByteBudget(2))
        assertEquals(512 * 1024, InlineMediaBudget.perImageByteBudget(3))
        assertEquals(384 * 1024, InlineMediaBudget.perImageByteBudget(4))
        assertTrue(InlineMediaBudget.perImageByteBudget(5) * 5 <= InlineMediaBudget.MAX_TOTAL_TURN_IMAGE_BYTES)
        assertEquals(1440, InlineMediaBudget.maxDimensionPx(InlineMediaBudget.perImageByteBudget(3)))
        assertEquals(1280, InlineMediaBudget.maxDimensionPx(InlineMediaBudget.perImageByteBudget(4)))
        assertEquals(1080, InlineMediaBudget.maxDimensionPx(InlineMediaBudget.perImageByteBudget(6)))

        val threePhotos = (1..3).map { idx ->
            ComposerAttachmentChip(
                id = "p-$idx",
                kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
                label = "photo-$idx.jpg",
                targetUri = "attachment://photo/$idx",
                mimeType = "image/jpeg",
                inlinePayload = "A".repeat(680 * 1024), // ~510 KB raw each
            )
        }
        val rawTotal = InlineMediaBudget.totalInlineImageRawBytes(threePhotos)
        assertTrue(rawTotal <= InlineMediaBudget.MAX_TOTAL_TURN_IMAGE_BYTES)
        val doubleBase64Estimate = (rawTotal.toLong() * 16L) / 9L
        assertTrue(doubleBase64Estimate < 3_000_000L, "Double Base64 payload must stay well under gRPC 4 MB ceiling")
    }

    @Test
    fun testOfficialGoogleSubscriptionLinksUseGoogleAppOnly() {
        assertTrue(OfficialGoogleSubscriptionLinks.IOS_GOOGLE_APP_STORE_URL.contains("id284815942"))
        assertEquals("com.google.android.googlequicksearchbox", OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PACKAGE)
        assertTrue(
            OfficialGoogleSubscriptionLinks.ANDROID_GOOGLE_APP_PLAY_STORE_URL.contains(
                "com.google.android.googlequicksearchbox",
            ),
        )
        val enNotice = OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(AppLanguage.ENGLISH)
        val zhNotice = OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(AppLanguage.ZH_HANS)
        assertTrue(enNotice.lowercase().contains("third-party"))
        assertFalse(enNotice.contains("Google One"))
        assertTrue(zhNotice.contains("第三方"))
        assertFalse(zhNotice.contains("Google One"))
    }

    @Test
    fun testCanonicalizeStepsAndZombieActiveTrailingStepProtection() {
        val nowMs = 1_796_536_616_000L
        val ninetyFourMinAgoMs = nowMs - 5_653_000L
        val twoMinAgoMs = nowMs - 120_000L

        // Out-of-order + duplicate stepIndex (newer missing timestamp preserves earlier valid timestamp)
        val scrambled = listOf(
            CascadeStep("cas-ord", 2, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE, createdAtEpochMs = twoMinAgoMs, plannerResponse = PlannerResponsePayload("Final reply")),
            CascadeStep("cas-ord", 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, createdAtEpochMs = ninetyFourMinAgoMs, userInput = "Fix keyboard"),
            CascadeStep("cas-ord", 1, CortexStepType.GENERIC, CortexStepStatus.IN_PROGRESS, createdAtEpochMs = ninetyFourMinAgoMs, fallbackSummary = "Old tool"),
            CascadeStep("cas-ord", 1, CortexStepType.GENERIC, CortexStepStatus.IN_PROGRESS, createdAtEpochMs = 0L, fallbackSummary = "Old tool updated"),
        )
        val canonical = CascadeStep.canonicalizeSteps(scrambled)
        assertEquals(listOf(0, 1, 2), canonical.map { it.stepIndex })
        assertEquals("Old tool updated", canonical[1].fallbackSummary)
        assertEquals(ninetyFourMinAgoMs, canonical[1].createdAtEpochMs)

        // Buried mid-turn IN_PROGRESS step before a completed DONE reply must NOT block terminal DONE or appear active
        assertFalse(CascadeStep.hasActiveTrailingStep(canonical))
        assertEquals(CortexStepStatus.DONE, CascadeStep.latestTurnTerminalStatus(canonical))

        // 94-minute-old zombie thinking step at the tail is detected as stale for idle summaries
        val zombieTail = listOf(
            CascadeStep("cas-z", 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, createdAtEpochMs = ninetyFourMinAgoMs, userInput = "Start"),
            CascadeStep(
                "cas-z",
                1,
                CortexStepType.PLANNER_RESPONSE,
                CortexStepStatus.IN_PROGRESS,
                createdAtEpochMs = ninetyFourMinAgoMs,
                plannerResponse = PlannerResponsePayload(response = "", thinking = "Old thought"),
            ),
        )
        assertTrue(CascadeStep.hasActiveTrailingStep(zombieTail))
        assertFalse(CascadeStep.hasFreshActiveTrailingStep(zombieTail, nowEpochMs = nowMs))

        // Chronology regression (>5m jump backward between major turns) is flagged as suspicious
        val regressed = listOf(
            CascadeStep("cas-r", 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, createdAtEpochMs = twoMinAgoMs, userInput = "Recent turn"),
            CascadeStep("cas-r", 1, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE, createdAtEpochMs = ninetyFourMinAgoMs, plannerResponse = PlannerResponsePayload("Old reply from 94m ago")),
        )
        assertTrue(CascadeStep.hasSuspiciousStepOrdering(regressed))
        assertFalse(CascadeStep.hasSuspiciousStepOrdering(canonical))
    }

    @Test
    fun testSingleCodeActionCollapsesIntoEvidenceGroupAndFiltersPlaceholderPaths() {
        val thought1 = CascadeStep(
            cascadeId = "cas-ca-1",
            stepIndex = 0,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "", thinking = "Inspecting file"),
        )
        val singleEdit = CascadeStep(
            cascadeId = "cas-ca-1",
            stepIndex = 1,
            type = CortexStepType.CODE_ACTION,
            status = CortexStepStatus.DONE,
            codeAction = CodeActionPayload(
                targetFileUri = "file:///Users/dev/app/Router.kt",
                description = "Update route matching",
                additions = 3,
                deletions = 1,
            ),
        )
        val thought2 = CascadeStep(
            cascadeId = "cas-ca-1",
            stepIndex = 2,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "Done.", thinking = "Verifying"),
        )
        val items = CascadeDisplayItem.buildDisplayItems(listOf(thought1, singleEdit, thought2))
        assertEquals(2, items.size)
        val group = items[0] as? CascadeDisplayItem.EvidenceGroup
        assertNotNull(group, "Single non-waiting CODE_ACTION must collapse with preceding thought into ONE EvidenceGroup row")
        assertEquals(1, group.steps.size)
        assertEquals(1, group.steps[0].stepIndex)
        assertTrue(items[1] is CascadeDisplayItem.Single)

        // Legacy placeholder URI `"workspace/file"` or empty URI must not resolve a fake fileName or leak into diffs/revert previews
        val placeholderEdit = CascadeStep(
            cascadeId = "cas-ca-1",
            stepIndex = 3,
            type = CortexStepType.CODE_ACTION,
            status = CortexStepStatus.DONE,
            codeAction = CodeActionPayload(
                targetFileUri = "workspace/file",
                description = "Modified file",
                additions = 0,
                deletions = 0,
            ),
        )
        assertFalse(placeholderEdit.codeAction!!.hasResolvedFilePath)
        assertEquals("", placeholderEdit.codeAction!!.fileName)
        assertFalse(placeholderEdit.codeAction!!.hasMeaningfulDescription)

        val diffs = FilePatchDiff.synthesizeFromSteps(listOf(singleEdit, placeholderEdit))
        assertEquals(1, diffs.size)
        assertEquals("dev/app/Router.kt", diffs[0].filePath)

        val revertPreviews = deriveLocalRevertFilePreviews(listOf(thought1, singleEdit, placeholderEdit), targetStepIndex = 0)
        assertEquals(1, revertPreviews.size)
        assertEquals("file:///Users/dev/app/Router.kt", revertPreviews[0].fileUri)
    }

    @Test
    fun testEarliestNonTerminalStepAndSupersededActiveProgressHelpers() {
        val cid = "cas-working-parity"
        val user = CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Monitor CI")
        val bgCmdRunning = CascadeStep(
            cid,
            1,
            CortexStepType.RUN_COMMAND,
            CortexStepStatus.IN_PROGRESS,
            runCommand = RunCommandPayload("cmd-1", "gh run watch 101", cwd = "~", durationMs = 27_000),
        )
        val interimReply = CascadeStep(
            cid,
            2,
            CortexStepType.PLANNER_RESPONSE,
            CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "Waiting for CI run."),
        )
        val latestReply = CascadeStep(
            cid,
            3,
            CortexStepType.PLANNER_RESPONSE,
            CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "Still waiting for XCUITest."),
        )
        val queuedOutbox = CascadeStep(
            cid,
            4,
            CortexStepType.USER_INPUT,
            CortexStepStatus.PENDING,
            userInput = "Queued offline",
            isQueuedInOutbox = true,
        )

        val stepsWithSupersededBg = listOf(user, bgCmdRunning, interimReply, latestReply)
        assertEquals(1, CascadeStep.earliestNonTerminalStepIndex(stepsWithSupersededBg))
        assertFalse(
            CascadeStep.hasTrailingActiveStep(stepsWithSupersededBg),
            "Earlier IN_PROGRESS step superseded by a completed reply must not count as a trailing active step",
        )
        assertEquals(-1, CascadeStep.earliestNonTerminalStepIndex(listOf(user, interimReply, queuedOutbox)))

        // Parallel tool batch at the tail (even when last tool finished before an earlier sibling) stays active
        val parallelToolTail = listOf(
            user,
            interimReply,
            CascadeStep(cid, 3, CortexStepType.SEARCH, CortexStepStatus.IN_PROGRESS, search = SearchPayload("q", ".", 0)),
            CascadeStep(cid, 4, CortexStepType.VIEW_FILE, CortexStepStatus.DONE, viewFile = ViewFilePayload("file:///a.kt")),
        )
        assertTrue(CascadeStep.hasTrailingActiveStep(parallelToolTail))

        // Display item inline progress suppression: any trailing EvidenceGroup during streaming (including inter-step gaps)
        // or thinking-only reply suppresses the redundant bottom footer; historical groups never suppress.
        val historicalGroup = CascadeDisplayItem.EvidenceGroup("g-old", listOf(bgCmdRunning))
        assertFalse(historicalGroup.isActivelyShowingInlineProgress(isTrailingItem = false, isSessionStreaming = true))
        assertFalse(historicalGroup.isActivelyShowingInlineProgress(isTrailingItem = true, isSessionStreaming = false))
        assertTrue(historicalGroup.isActivelyShowingInlineProgress(isTrailingItem = true, isSessionStreaming = true))

        val completedToolGapGroup = CascadeDisplayItem.EvidenceGroup(
            "g-gap",
            listOf(
                CascadeStep(
                    cid,
                    5,
                    CortexStepType.VIEW_FILE,
                    CortexStepStatus.DONE,
                    viewFile = ViewFilePayload("file:///a.kt"),
                ),
            ),
            hasActiveWork = false,
        )
        assertTrue(completedToolGapGroup.isActivelyShowingInlineProgress(isTrailingItem = true, isSessionStreaming = true))
        assertFalse(completedToolGapGroup.isActivelyShowingInlineProgress(isTrailingItem = true, isSessionStreaming = false))
        assertFalse(completedToolGapGroup.isActivelyShowingInlineProgress(isTrailingItem = false, isSessionStreaming = true))

        val streamingThoughtOnly = CascadeDisplayItem.Single(
            CascadeStep(
                cid,
                5,
                CortexStepType.PLANNER_RESPONSE,
                CortexStepStatus.IN_PROGRESS,
                plannerResponse = PlannerResponsePayload(response = "", thinking = "Checking CI logs..."),
            )
        )
        assertTrue(streamingThoughtOnly.isActivelyShowingInlineProgress(isTrailingItem = true, isSessionStreaming = true))
        assertFalse(streamingThoughtOnly.isActivelyShowingInlineProgress(isTrailingItem = false, isSessionStreaming = true))

        val emptyStreamingPlaceholder = CascadeDisplayItem.Single(
            CascadeStep(
                cid,
                6,
                CortexStepType.PLANNER_RESPONSE,
                CortexStepStatus.IN_PROGRESS,
                plannerResponse = PlannerResponsePayload(response = ""),
            )
        )
        assertFalse(emptyStreamingPlaceholder.isActivelyShowingInlineProgress(isTrailingItem = true, isSessionStreaming = true))
    }

    @Test
    fun testHostVersionBadgeNormalizationAndLocalization() {
        assertEquals("2.38.0-2", RemoteHostInstance.normalizeHostVersionNumber("2.38.0-2"))
        assertEquals("2.38.0", RemoteHostInstance.normalizeHostVersionNumber("v2.38.0"))
        assertEquals("2.38.0-dev", RemoteHostInstance.normalizeHostVersionNumber("  V2.38.0-dev  "))
        assertNull(RemoteHostInstance.normalizeHostVersionNumber(null))
        assertNull(RemoteHostInstance.normalizeHostVersionNumber(""))
        assertNull(RemoteHostInstance.normalizeHostVersionNumber("   "))
        assertNull(RemoteHostInstance.normalizeHostVersionNumber("unknown"))
        assertNull(RemoteHostInstance.normalizeHostVersionNumber("N/A"))
        assertNull(RemoteHostInstance.normalizeHostVersionNumber("none"))
        assertNull(RemoteHostInstance.normalizeHostVersionNumber("v"))

        assertEquals(
            "Ver 2.38.0-2",
            RemoteHostInstance.formatHostVersionBadge("2.38.0-2", AppLanguage.ENGLISH),
        )
        assertEquals(
            "版本 2.38.0-2",
            RemoteHostInstance.formatHostVersionBadge("v2.38.0-2", AppLanguage.ZH_HANS),
        )
        assertEquals(
            "Ver 2.38.0-dev",
            RemoteHostInstance.formatHostVersionBadge("v2.38.0-dev", AppLanguage.ENGLISH),
        )
        assertNull(RemoteHostInstance.formatHostVersionBadge("", AppLanguage.ENGLISH))
        assertEquals(
            "Antigravity Desktop version 2.38.0-2",
            RemoteHostInstance.formatHostVersionAccessibilityLabel("2.38.0-2", AppLanguage.ENGLISH),
        )
        assertEquals(
            "Antigravity 桌面端版本 2.38.0-2",
            RemoteHostInstance.formatHostVersionAccessibilityLabel("v2.38.0-2", AppLanguage.ZH_HANS),
        )
    }

    @Test
    fun testEmbedPreviewTextDecodeRejectsBinaryPayloads() {
        assertEquals("héllo ✓", ResolvedEmbedResource.decodePreviewTextOrNull("héllo ✓".encodeToByteArray()))
        assertEquals("", ResolvedEmbedResource.decodePreviewTextOrNull(ByteArray(0)))
        // `.docx` / `.zip` local file header and invalid UTF-8 must never be shown as garbled text.
        val zipHeader = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00, 0x08, 0x00)
        assertNull(ResolvedEmbedResource.decodePreviewTextOrNull(zipHeader))
        assertNull(ResolvedEmbedResource.decodePreviewTextOrNull(byteArrayOf(0xC3.toByte(), 0x28)))
        val binaryDataUri = ResolvedEmbedResource.decodeDataUri("data:text/plain;base64,UEsDBBQABgAIAA==")
        assertNotNull(binaryDataUri)
        assertNull(binaryDataUri.textContent)
    }

    @Test
    fun testEmbedDisplayPathIsWorkspaceRelativeAndNeverAbsolute() {
        val ws = "file:///Users/dev/demo-agent"
        fun path(src: String, root: String? = ws) = ResolvedEmbedResource.displayPath(src, root)

        assertEquals("docs/specs/report.docx", path("file:///Users/dev/demo-agent/docs/specs/report.docx"))
        assertEquals("docs/specs/report.docx", path("/Users/dev/demo-agent/docs/specs/report.docx", "$ws/"))
        assertEquals("widget.html", path("/Users/dev/demo-agent/widget.html?v=2#top"))
        assertEquals("notes.md", path("file:///Users/dev/My%20Project/notes.md", "file:///Users/dev/My%20Project"))
        assertEquals("notes.md", path("file:///Users/dev/My%20Project/notes.md", "/Users/dev/My Project"))
        assertEquals("src/main.py", path("file:///C:/Users/dev/sample-svc/src/main.py", "file:///C:/Users/dev/sample-svc"))
        assertEquals("README.md", path("C:\\Users\\dev\\sample-svc\\README.md", "C:\\Users\\dev\\sample-svc"))

        // Outside the workspace, unknown or cloud roots, and sibling folders fall back to `parent/file`.
        assertEquals("demo-agent-2/a.txt", path("/Users/dev/demo-agent-2/a.txt"))
        assertEquals("docs/report.docx", path("/Users/dev/demo-agent/docs/report.docx", null))
        assertEquals("docs/report.docx", path("/Users/dev/demo-agent/docs/report.docx", "cloud://demo-repo"))
        assertEquals("demo-agent", path("/Users/dev/demo-agent/"))
        assertEquals("report.md", path("report.md", null))

        // Non-local sources keep the last segment, and data URIs show nothing.
        assertEquals("chart.png", path("https://example.com/assets/chart.png?w=2"))
        assertEquals("panel.png", path("sidecar://panel.png"))
        assertEquals("", path("data:image/png;base64,AAAA"))
        assertEquals("", path("  "))
    }

    @Test
    fun testEmbedFileTypeTableDrivesPreviewMimeAndLimits() {
        assertEquals(EmbedFileCategory.TEXT, ResolvedEmbedResource.fileCategory("file:///Users/dev/demo-agent/main.py"))
        assertEquals(EmbedFileCategory.TEXT, ResolvedEmbedResource.fileCategory("/Users/dev/sample-svc/build.log?line=4#L4"))
        assertEquals(EmbedFileCategory.AUDIO, ResolvedEmbedResource.fileCategory("/Users/dev/voice-note.M4A"))
        assertEquals(EmbedFileCategory.MERMAID, ResolvedEmbedResource.fileCategory("/Users/dev/flow.mmd"))
        assertNull(ResolvedEmbedResource.fileCategory("data:text/plain;base64,aGk="))
        assertNull(ResolvedEmbedResource.fileCategory("/Users/dev/Makefile"))
        assertTrue(ResolvedEmbedResource.isPreviewableArtifactPath("/Users/dev/sample-svc/config.yaml"))
        assertTrue(ResolvedEmbedResource.isPreviewableArtifactPath("/Users/dev/voice-note.mp3"))
        // Secret-bearing files must never become previewable.
        for (secret in listOf("/Users/dev/.env", "/Users/dev/server.key", "/Users/dev/cert.pem", "/Users/dev/id.p12")) {
            assertFalse(ResolvedEmbedResource.isPreviewableArtifactPath(secret), secret)
        }
        assertEquals("text/csv", ResolvedEmbedResource.inferredMimeType("/Users/dev/report.csv"))
        assertEquals("audio/mpeg", ResolvedEmbedResource.inferredMimeType("/Users/dev/voice-note.mp3"))
        assertEquals("text/plain", ResolvedEmbedResource.inferredMimeType("/Users/dev/unknown.bin"))
        assertEquals(16 * 1024 * 1024, ResolvedEmbedResource.maxPreviewBytes("/Users/dev/voice-note.mp3"))
        assertEquals(2 * 1024 * 1024, ResolvedEmbedResource.maxPreviewBytes("/Users/dev/main.py"))
        // UTF-8 trailing boundary trimming on truncated 2 MB chunks
        assertEquals(0, ResolvedEmbedResource.trimIncompleteTrailingUtf8Count("hello".encodeToByteArray()))
        assertEquals(0, ResolvedEmbedResource.trimIncompleteTrailingUtf8Count("你好世界".encodeToByteArray()))
        val cjkBytes = "你好".encodeToByteArray() // 6 bytes (3 + 3)
        assertEquals(1, ResolvedEmbedResource.trimIncompleteTrailingUtf8Count(cjkBytes.copyOf(4)))
        assertEquals(2, ResolvedEmbedResource.trimIncompleteTrailingUtf8Count(cjkBytes.copyOf(5)))
        val emojiBytes = "A🚀".encodeToByteArray() // 1 + 4 bytes
        assertEquals(3, ResolvedEmbedResource.trimIncompleteTrailingUtf8Count(emojiBytes.copyOf(4)))
        val audio = ResolvedEmbedResource(uri = "file:///Users/dev/voice-note.wav", mimeType = "text/plain", source = EmbedResourceSource.REMOTE_HOST)
        assertTrue(audio.isAudio)
        assertFalse(audio.isVideo)
        val icon = ResolvedEmbedResource(uri = "/Users/dev/favicon.ico", mimeType = "text/plain", source = EmbedResourceSource.REMOTE_HOST)
        assertTrue(icon.isImage)
        val diagram = ResolvedEmbedResource(uri = "file:///Users/dev/flow.mermaid", mimeType = "text/plain", source = EmbedResourceSource.REMOTE_HOST)
        assertTrue(diagram.isMermaid)
        assertFalse(icon.isMermaid)
        for (doc in listOf("report.docx", "budget.xlsx", "deck.pptx", "notes.rtf", "plan.pages", "sheet.numbers")) {
            assertEquals(EmbedFileCategory.DOCUMENT, ResolvedEmbedResource.fileCategory("/Users/dev/$doc"), doc)
            assertEquals(16 * 1024 * 1024, ResolvedEmbedResource.maxPreviewBytes("/Users/dev/$doc"), doc)
        }
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ResolvedEmbedResource.inferredMimeType("file:///Users/dev/report.docx"),
        )
        val doc = ResolvedEmbedResource(uri = "/Users/dev/report.docx", mimeType = "application/msword", source = EmbedResourceSource.REMOTE_HOST)
        assertTrue(doc.isDocument)
        assertFalse(doc.isImage)
    }

    @Test
    fun testApprovalDisplayFormatterFormatsBrowserAlignedTitlesAndPaths() {
        assertEquals(
            "~/.gemini/config/sidecars/daily-reminder/sidecar.json",
            ApprovalDisplayFormatter.abbreviateHomePath("/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json"),
        )
        assertEquals(
            "~/.gemini/config/sidecars/daily-reminder/sidecar.json",
            ApprovalDisplayFormatter.abbreviateHomePath("file:///home/dev/.gemini/config/sidecars/daily-reminder/sidecar.json"),
        )
        assertEquals(
            "Allow write access to this path?",
            ApprovalDisplayFormatter.permissionQuestionTitle(
                action = "write_file",
                fallbackDescription = "Writing sidecar.json",
                isZh = false,
            ),
        )
        assertEquals(
            "允许写入此路径？",
            ApprovalDisplayFormatter.permissionQuestionTitle(
                action = "write_file",
                fallbackDescription = "Writing sidecar.json",
                isZh = true,
            ),
        )
        assertEquals(
            "~/.gemini/config/sidecars/daily-reminder/sidecar.json",
            ApprovalDisplayFormatter.formattedPermissionTarget(
                action = "write_file",
                target = "/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json",
            ),
        )
        assertEquals(
            "git status",
            ApprovalDisplayFormatter.formattedPermissionTarget(
                action = "command",
                target = "git status",
            ),
        )
    }

    @Test
    fun testMultiThoughtTurnMergesIntoSingleWorkGroupWithFocusAndStepPlan() {
        val cid = "cas-slim-turn"
        val user = CascadeStep(
            cascadeId = cid,
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Fix swipe paging",
        )
        val planV1 = CascadeStep(
            cascadeId = cid,
            stepIndex = 1,
            type = CortexStepType.EPHEMERAL_MESSAGE,
            status = CortexStepStatus.DONE,
            stepPlan = StepPlanPayload(
                steps = listOf(
                    StepPlanItem("Diagnose conflict", StepPlanStatus.IN_PROGRESS),
                    StepPlanItem("Fix iOS & Android", StepPlanStatus.PENDING),
                )
            ),
        )
        val thoughtA = CascadeStep(
            cascadeId = cid,
            stepIndex = 2,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "", thinking = "Checking iOS", thinkingDurationSeconds = 9.0),
        )
        val read1 = CascadeStep(
            cascadeId = cid,
            stepIndex = 3,
            type = CortexStepType.VIEW_FILE,
            status = CortexStepStatus.DONE,
            viewFile = ViewFilePayload(fileUri = "file:///repo/Preview.swift", startLine = 1, endLine = 100),
        )
        val focus1 = CascadeStep(
            cascadeId = cid,
            stepIndex = 4,
            type = CortexStepType.EPHEMERAL_MESSAGE,
            status = CortexStepStatus.DONE,
            focusUpdate = "Running swipe-paging tests",
        )
        val thoughtB = CascadeStep(
            cascadeId = cid,
            stepIndex = 5,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "", thinking = "Running tests", thinkingDurationSeconds = 11.0),
        )
        val cmd1 = CascadeStep(
            cascadeId = cid,
            stepIndex = 6,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.DONE,
            runCommand = RunCommandPayload(commandId = "c1", commandLine = "swift test", cwd = ".", exitCode = 0, durationMs = 15_000),
        )
        val planV2 = CascadeStep(
            cascadeId = cid,
            stepIndex = 7,
            type = CortexStepType.EPHEMERAL_MESSAGE,
            status = CortexStepStatus.DONE,
            stepPlan = StepPlanPayload(
                steps = listOf(
                    StepPlanItem("Diagnose conflict", StepPlanStatus.DONE),
                    StepPlanItem("Fix iOS & Android", StepPlanStatus.DONE),
                )
            ),
        )
        val finalReply = CascadeStep(
            cascadeId = cid,
            stepIndex = 8,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "All fixed.", thinking = "Summarizing", thinkingDurationSeconds = 4.0),
        )

        val items = CascadeDisplayItem.buildDisplayItems(
            listOf(user, planV1, thoughtA, read1, focus1, thoughtB, cmd1, planV2, finalReply)
        )
        // Only 3 items: UserBubble, ONE merged EvidenceGroup (no Thought rows!), FinalReply
        assertEquals(3, items.size)
        val group = items[1] as? CascadeDisplayItem.EvidenceGroup
        assertNotNull(group)
        assertEquals(2, group.steps.size, "Expanded work group should only list concrete actions (read1, cmd1), zero thoughts")
        assertEquals(listOf(3, 6), group.steps.map { it.stepIndex })
        assertEquals(39, group.resolveWorkedDurationSeconds(), "Expected 9s + 11s + 15s + 4s = 39s")
        assertEquals("39s", group.formatWorkedDuration())
        assertEquals("Running swipe-paging tests", group.latestFocus)
        assertEquals(2, group.stepPlan?.completedCount)
        assertEquals(2, group.stepPlan?.totalCount)

        // Pure Q&A turn (thinking + prose, 0 tools, 0 stepPlan) emits no empty EvidenceGroup
        val qaItems = CascadeDisplayItem.buildDisplayItems(
            listOf(
                user,
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Sure!", thinking = "Quick answer", thinkingDurationSeconds = 3.0),
                ),
            )
        )
        assertEquals(2, qaItems.size)
        assertTrue(qaItems.all { it is CascadeDisplayItem.Single })
    }

    @Test
    fun testEvidenceGroupStableIdAcrossStreamingAndFlattenedVirtualization() {
        val cid = "cas-stream-virtualized"
        val user = CascadeStep(cid, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Audit repo")
        val initialThinking = CascadeStep(
            cid,
            1,
            CortexStepType.PLANNER_RESPONSE,
            CortexStepStatus.IN_PROGRESS,
            plannerResponse = PlannerResponsePayload(response = "", thinking = "Scanning files", thinkingDurationSeconds = 5.0),
        )
        val firstRead = CascadeStep(
            cid,
            2,
            CortexStepType.VIEW_FILE,
            CortexStepStatus.DONE,
            viewFile = ViewFilePayload("file:///Users/dev/demo/A.kt", startLine = 1, endLine = 40),
        )
        val secondCmd = CascadeStep(
            cid,
            3,
            CortexStepType.RUN_COMMAND,
            CortexStepStatus.DONE,
            runCommand = RunCommandPayload("cmd-1", "git status", cwd = ".", exitCode = 0, durationMs = 12_000),
        )

        val stage1 = CascadeDisplayItem.buildDisplayItems(listOf(user, initialThinking))
        val stage2 = CascadeDisplayItem.buildDisplayItems(listOf(user, initialThinking, firstRead))
        val stage3 = CascadeDisplayItem.buildDisplayItems(listOf(user, initialThinking, firstRead, secondCmd))

        val g1 = stage1[1] as CascadeDisplayItem.EvidenceGroup
        val g2 = stage2[1] as CascadeDisplayItem.EvidenceGroup
        val g3 = stage3[1] as CascadeDisplayItem.EvidenceGroup

        // Group ID must stay strictly invariant from initial thinking through every streamed tool append
        assertEquals("$cid-group-1", g1.id)
        assertEquals(g1.id, g2.id)
        assertEquals(g1.id, g3.id)
        assertEquals(17, g3.cachedWorkedDurationSeconds)
        assertEquals(17, g3.resolveWorkedDurationSeconds())

        // Collapsed flatten emits only SingleStep + EvidenceGroupHeader
        val collapsedRows = CascadeTimelineRow.flatten(stage3, expandedEvidenceGroupIds = emptySet())
        assertEquals(2, collapsedRows.size)
        assertTrue(collapsedRows[1] is CascadeTimelineRow.EvidenceGroupHeader)

        // Expanded single-step group emits ONLY position
        val expandedSingle = CascadeTimelineRow.flatten(stage2, expandedEvidenceGroupIds = setOf(g2.id))
        assertEquals(3, expandedSingle.size)
        val onlyRow = expandedSingle[2] as CascadeTimelineRow.EvidenceStepRow
        assertEquals(EvidenceRowPosition.ONLY, onlyRow.position)
        assertEquals("${g2.id}-step-${firstRead.id}", onlyRow.id)

        // Expanded 120-step group emits 1 header + 120 virtualized rows with FIRST/MIDDLE/LAST positions
        val manySteps = mutableListOf(user, initialThinking)
        for (i in 2..121) {
            manySteps.add(
                CascadeStep(
                    cid,
                    i,
                    CortexStepType.VIEW_FILE,
                    CortexStepStatus.DONE,
                    viewFile = ViewFilePayload("file:///Users/dev/demo/File$i.kt", startLine = 1, endLine = 20),
                )
            )
        }
        val manyDisplayItems = CascadeDisplayItem.buildDisplayItems(manySteps)
        val bigGroup = manyDisplayItems[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals("$cid-group-1", bigGroup.id)
        val flattenedMany = CascadeTimelineRow.flatten(manyDisplayItems, expandedEvidenceGroupIds = setOf(bigGroup.id))
        assertEquals(1 + 1 + 120, flattenedMany.size)
        val firstEvRow = flattenedMany[2] as CascadeTimelineRow.EvidenceStepRow
        val midEvRow = flattenedMany[60] as CascadeTimelineRow.EvidenceStepRow
        val lastEvRow = flattenedMany[121] as CascadeTimelineRow.EvidenceStepRow
        assertEquals(EvidenceRowPosition.FIRST, firstEvRow.position)
        assertEquals(EvidenceRowPosition.MIDDLE, midEvRow.position)
        assertEquals(EvidenceRowPosition.LAST, lastEvRow.position)
    }
}
