package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppAppearanceMode
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppLocalizationFormatter
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DiffCompareMode
import dev.antigravity.shared.model.DiffLine
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.NewProjectDraft
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.PrimaryTab
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectSourceKind
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.UserGreetingFormatter
import dev.antigravity.shared.model.localizedTitle
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExtendedDomainStoresTest {

    @Test
    fun esddVerificationCoordinatorPopulatesAll13CanonicalStates() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        assertTrue(coordinator.isVerificationMode)
        assertTrue(coordinator.syncState.value.summaries.size >= 7)
        assertEquals(2, coordinator.workspaceStore.state.value.projects.size)
        assertEquals(4, coordinator.workspaceStore.state.value.automations.size)
        assertEquals(6, coordinator.workspaceStore.state.value.contextCandidates.size)
        assertTrue(coordinator.reviewStore.state.value.artifacts.isNotEmpty())
        assertTrue(coordinator.reviewStore.state.value.diffs.isNotEmpty())
        assertEquals(3, coordinator.chatStore.state.value.structuredQuestions.size)

        // Verify live progress snapshot matches UE13 running/waiting semantics
        val live = assertNotNull(coordinator.liveProgressSnapshot())
        assertEquals("cas-rate-limiter", live.cascadeId)
        assertEquals(4, live.currentStepIndex)
        assertEquals(7, live.totalSteps)
        assertEquals(128, live.additions)
        assertEquals(14, live.deletions)
    }

    @Test
    fun workspaceAndAutomationStoreHandlesDisplayOptionsProjectsAndAutomations() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val store = coordinator.workspaceStore

        // Display options + Mark all read + Reset
        store.updateDisplayOptions { it.copy(sortBy = ConversationSortField.TITLE, autoPinOnMessage = true) }
        assertEquals(ConversationSortField.TITLE, store.state.value.displayOptions.sortBy)
        assertTrue(store.state.value.displayOptions.autoPinOnMessage)
        coordinator.markAllConversationsRead()
        assertEquals(0, coordinator.syncState.value.summaries.count { it.isUnread })
        store.resetDisplayOptions()
        assertEquals(ConversationSortField.LAST_UPDATED, store.state.value.displayOptions.sortBy)
        assertFalse(store.state.value.displayOptions.autoPinOnMessage)

        // Create Project
        val beforeCount = store.state.value.projects.size
        store.createProject(
            client = null,
            draft = NewProjectDraft(
                runsOn = ProjectRuntimeTarget.CLOUD,
                source = ProjectSourceKind.GITHUB_REPO,
                projectName = "ledger-svc-cloud",
            )
        )
        assertEquals(beforeCount + 1, store.state.value.projects.size)
        assertTrue(store.state.value.projects.any { it.name == "ledger-svc-cloud" })

        // Automations: NL create, Run Now, Resume paused
        store.createAutomationFromPrompt(client = null, prompt = "Every weekday at 9, summarize open PRs")
        assertTrue(store.state.value.automations.any { it.title.contains("summarize open PRs", ignoreCase = true) })
        store.runAutomationNow(client = null, automationId = "auto-nightly-audit")
        assertTrue(store.state.value.automations.first { it.id == "auto-nightly-audit" }.isRunningNow)
        store.resumeAutomation(client = null, automationId = "auto-bundle-size")
        assertEquals(
            AutomationSectionKind.SCHEDULED,
            store.state.value.automations.first { it.id == "auto-bundle-size" }.section
        )
    }

    @Test
    fun reviewAndVcsStoreHandlesPlanCommentsDiffReviewAndGitStage() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val review = coordinator.reviewStore

        val initialComments = review.state.value.planComments.size
        review.addPlanComment(
            targetFilePath = "settlement/settlement_test.go",
            quotedSpan = "remove the package-level clk variable",
            body = "Ensure parallel subtests create isolated fake clocks."
        )
        assertEquals(initialComments + 1, review.state.value.planComments.size)
        review.sendPlanComments(client = null, cascadeId = "cas-flaky-settlement")
        assertTrue(review.state.value.planCommentsSentCount > 0)

        // Turn Diff review + line comment + stage/viewed
        review.selectDiffMode(DiffCompareMode.WORKING_TREE)
        assertEquals(DiffCompareMode.WORKING_TREE, review.state.value.compareMode)
        review.addDiffLineComment(
            filePath = "middleware/ratelimit.go",
            lineNumber = 29,
            body = "Use l.clock.Now() so tests remain deterministic."
        )
        assertTrue(review.state.value.diffLineComments.any { it.lineNumber == 29 })
        review.toggleFileReviewed("middleware/ratelimit.go")
        assertTrue(review.state.value.diffs.first { it.filePath == "middleware/ratelimit.go" }.isReviewed)
        review.stageFile(client = null, cascadeId = "cas-rate-limiter", filePath = "middleware/ratelimit.go")
        assertTrue(review.state.value.diffs.first { it.filePath == "middleware/ratelimit.go" }.isStaged)
    }

    @Test
    fun orchestrationAndSettingsStoresHandleV233FlowsAndOrchestratorEffortLock() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val orch = coordinator.orchestrationStore
        val settings = coordinator.settingsStore

        // /btw side question multi-turn + insert into main
        orch.openSideQuestion("cas-rate-limiter")
        orch.sendSideQuestion(client = null, prompt = "Does sync.Mutex block across tenants?")
        assertTrue(orch.state.value.sideQuestionThread.messages.size >= 2)

        // Queued follow-up messages
        orch.enqueueFollowUp("After load test, add p99 latency alert.")
        assertEquals(1, orch.state.value.queuedMessages.size)
        val qId = orch.state.value.queuedMessages.first().id
        orch.updateQueuedMessage(qId, "After load test, add p99 & p999 latency alerts.")
        assertTrue(orch.state.value.queuedMessages.first().text.contains("p999"))
        orch.removeQueuedMessage(qId)
        assertTrue(orch.state.value.queuedMessages.isEmpty())

        // Voice mode lifecycle -> generates persisted Call Summary
        orch.startVoiceMode()
        assertTrue(orch.state.value.voiceState.isActive)
        orch.appendVoiceTurn(isUser = true, text = "Approve the vegeta test and watch latency.")
        val summary = orch.endVoiceMode()
        assertFalse(orch.state.value.voiceState.isActive)
        assertNotNull(summary)
        assertTrue(summary.turns.isNotEmpty())

        // Settings: Model/Mode/Effort + Orchestrator effort lock + Dynamic Color
        settings.selectMode(CascadeExecutionMode.FAST)
        assertEquals(CascadeExecutionMode.FAST, settings.state.value.selectedMode)
        settings.selectThinkingEffort(ThinkingEffortLevel.EXTRA)
        assertEquals(ThinkingEffortLevel.EXTRA, settings.state.value.selectedEffort)
        settings.selectModel("MODEL_ORCHESTRATOR_NEON")
        assertTrue(settings.state.value.isEffortLockedForOrchestrator)
        settings.setPermissionPreset(client = null, cascadeId = "cas-rate-limiter", preset = AgentPermissionPreset.TURBO)
        assertEquals(AgentPermissionPreset.TURBO, settings.state.value.activePermissionPreset)
        settings.updateAppearance {
            it.copy(
                appearanceMode = AppAppearanceMode.DARK,
                useDynamicColor = true
            )
        }
        assertTrue(settings.state.value.appearance.useDynamicColor)

        // Configure scene helper routes cleanly across all 19 ESDD scenes
        assertEquals(19, EsddVerifySceneCase.entries.size)
        for (scene in EsddVerifySceneCase.entries) {
            EsddVerificationFixtures.configureCoordinatorForVerifyScene(coordinator, scene)
        }
    }

    @Test
    fun ueV21AutomationDetailEditRetryDeleteAndLanguageDefaultsWork() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val ws = coordinator.workspaceStore
        val settings = coordinator.settingsStore

        assertEquals("MODEL_GOOGLE_GEMINI_4_NEON", settings.state.value.selectedModelId)
        assertEquals(ThinkingEffortLevel.EXTRA, settings.state.value.selectedEffort)
        assertEquals("6.2k tokens", settings.state.value.customizations.loadedTokensLabel)
        assertEquals(5, settings.state.value.customizations.skills.size)
        assertEquals(4, settings.state.value.customizations.rules.size)

        // Language toggle
        assertEquals(dev.antigravity.shared.model.AppLanguage.ENGLISH, settings.state.value.appearance.language)
        settings.setAppLanguage(dev.antigravity.shared.model.AppLanguage.ZH_HANS)
        assertEquals(dev.antigravity.shared.model.AppLanguage.ZH_HANS, settings.state.value.appearance.language)

        // Automation Detail / Edit / Retry / Delete
        ws.selectAutomation("auto-nightly-audit")
        assertEquals("auto-nightly-audit", ws.state.value.selectedAutomationId)
        val nightly = ws.state.value.automations.first { it.id == "auto-nightly-audit" }
        assertTrue(nightly.recentRuns.size >= 3)
        ws.retryAutomationRun(client = null, automationId = "auto-nightly-audit", runId = "run-3")
        assertTrue(ws.state.value.automations.first { it.id == "auto-nightly-audit" }.isRunningNow)
        ws.updateAutomation(
            client = null,
            automationId = "auto-nightly-audit",
            title = "Nightly security & dependency audit",
            prompt = "Run govulncheck and open a PR for high CVEs.",
            projectSlug = "ledger-svc",
            section = dev.antigravity.shared.model.AutomationSectionKind.SCHEDULED,
            repeatsLabel = "Weekdays",
            timeLabel = "03:00",
            modelLabel = "Gemini 4 Neon",
        )
        val updated = ws.state.value.automations.first { it.id == "auto-nightly-audit" }
        assertEquals("Nightly security & dependency audit", updated.title)
        assertEquals("Weekdays · 03:00", updated.repeatsLabel)
        ws.deleteAutomation(client = null, automationId = "auto-bundle-size")
        assertFalse(ws.state.value.automations.any { it.id == "auto-bundle-size" })
    }

    @Test
    fun modelFirstThenEffortSelectionResolvesVariantsAndClampsUnsupportedEfforts() {
        val settings = SettingsAndCustomizationStore()
        val neon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_PLACEHOLDER_M41",
            displayName = "Gemini 4 Neon",
            subtitle = "Frontier reasoning",
            thinkingEffort = ThinkingEffortLevel.HIGH,
            supportedEfforts = listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
                ThinkingEffortLevel.EXTRA,
            ),
            isNewBadge = true,
            effortVariantModelIds = mapOf(
                "low" to "MODEL_PLACEHOLDER_M39",
                "medium" to "MODEL_PLACEHOLDER_M40",
                "high" to "MODEL_PLACEHOLDER_M41",
                "xhigh" to "MODEL_PLACEHOLDER_M42",
            ),
        )
        val carbon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_PLACEHOLDER_M44",
            displayName = "Gemini 4 Carbon",
            subtitle = "Balanced SWE reasoning",
            thinkingEffort = ThinkingEffortLevel.MEDIUM,
            supportedEfforts = listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
            ),
            effortVariantModelIds = mapOf(
                "low" to "MODEL_PLACEHOLDER_M43",
                "medium" to "MODEL_PLACEHOLDER_M44",
                "high" to "MODEL_PLACEHOLDER_M45",
            ),
        )
        val orchCarbon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "ORCHESTRATOR_CARBON",
            displayName = "Orchestrator (Carbon)",
            subtitle = "Carbon plans · Hydrogen executes",
            isOrchestrator = true,
            supportedEfforts = emptyList(),
            isModelAlias = true,
        )

        settings.applyModelCatalog(
            dev.antigravity.shared.model.LiveModelCatalogResult(
                models = listOf(neon, carbon, orchCarbon),
                defaultModelId = "MODEL_PLACEHOLDER_M41",
            ),
        )
        assertEquals("MODEL_PLACEHOLDER_M41", settings.state.value.selectedModelId)
        assertEquals(ThinkingEffortLevel.HIGH, settings.state.value.selectedEffort)

        // Step 2: change effort on Gemini 4 Neon -> updates BOTH selectedEffort AND upstream variant modelId
        settings.selectThinkingEffort(ThinkingEffortLevel.EXTRA)
        assertEquals(ThinkingEffortLevel.EXTRA, settings.state.value.selectedEffort)
        assertEquals("MODEL_PLACEHOLDER_M42", settings.state.value.selectedModelId)
        assertEquals("Gemini 4 Neon", settings.state.value.selectedModel?.displayName)

        // Step 1: switch to Gemini 4 Carbon -> clamps EXTRA down to Carbon's default MEDIUM & variant ID
        settings.selectModel("MODEL_PLACEHOLDER_M44")
        assertEquals("Gemini 4 Carbon", settings.state.value.selectedModel?.displayName)
        assertEquals(ThinkingEffortLevel.MEDIUM, settings.state.value.selectedEffort)
        assertEquals("MODEL_PLACEHOLDER_M44", settings.state.value.selectedModelId)

        // Unsupported EXTRA on Carbon is ignored
        settings.selectThinkingEffort(ThinkingEffortLevel.EXTRA)
        assertEquals(ThinkingEffortLevel.MEDIUM, settings.state.value.selectedEffort)
        assertEquals("MODEL_PLACEHOLDER_M44", settings.state.value.selectedModelId)

        // Supported HIGH on Carbon resolves to M45
        settings.selectThinkingEffort(ThinkingEffortLevel.HIGH)
        assertEquals(ThinkingEffortLevel.HIGH, settings.state.value.selectedEffort)
        assertEquals("MODEL_PLACEHOLDER_M45", settings.state.value.selectedModelId)

        // Re-tapping Carbon family preserves chosen HIGH effort
        settings.selectModel("MODEL_PLACEHOLDER_M44")
        assertEquals(ThinkingEffortLevel.HIGH, settings.state.value.selectedEffort)
        assertEquals("MODEL_PLACEHOLDER_M45", settings.state.value.selectedModelId)

        // Selecting Orchestrator locks effort & preserves alias flag
        settings.selectModel("ORCHESTRATOR_CARBON")
        assertTrue(settings.state.value.isEffortLockedForOrchestrator)
        assertTrue(settings.state.value.resolvedSelectedIsModelAlias)
    }

    @Test
    fun bilingualLocalizationHelpersAndPersistenceHydrateSynchronously() {
        // 1. AppLanguage tag parsing & bilingual text selector
        assertEquals(dev.antigravity.shared.model.AppLanguage.ENGLISH, dev.antigravity.shared.model.AppLanguage.fromTag(null))
        assertEquals(dev.antigravity.shared.model.AppLanguage.ENGLISH, dev.antigravity.shared.model.AppLanguage.fromTag("en"))
        assertEquals(dev.antigravity.shared.model.AppLanguage.ZH_HANS, dev.antigravity.shared.model.AppLanguage.fromTag("zh-Hans"))
        assertEquals(dev.antigravity.shared.model.AppLanguage.ZH_HANS, dev.antigravity.shared.model.AppLanguage.fromTag("zh_CN"))
        assertEquals("Settings", dev.antigravity.shared.model.AppLanguage.ENGLISH.t("Settings", "设置"))
        assertEquals("设置", dev.antigravity.shared.model.AppLanguage.ZH_HANS.t("Settings", "设置"))

        // 2. Shared model localization helpers & dynamic status formatters
        assertEquals("设置", dev.antigravity.shared.model.PrimaryTab.SETTINGS.localizedTitle(dev.antigravity.shared.model.AppLanguage.ZH_HANS))
        assertEquals("跟随系统", AppAppearanceMode.SYSTEM.localizedTitle(dev.antigravity.shared.model.AppLanguage.ZH_HANS))
        assertEquals("工作区", DiffCompareMode.WORKING_TREE.localizedTitle(AppLanguage.ZH_HANS))
        assertEquals("极速", AgentPermissionPreset.TURBO.localizedTitle(AppLanguage.ZH_HANS))
        assertEquals("运行中", dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS.localizedTitle(AppLanguage.ZH_HANS))
        assertEquals("WAITING", dev.antigravity.shared.model.CortexStepStatus.WAITING.localizedTitle(AppLanguage.ENGLISH))
        assertEquals("Local / Cloud", dev.antigravity.shared.model.DisplayGroupBy.HOST.localizedTitle(AppLanguage.ENGLISH))
        assertEquals("本地 / 云端", dev.antigravity.shared.model.DisplayGroupBy.HOST.localizedTitle(AppLanguage.ZH_HANS))
        assertEquals(
            "离线 · MacBook Pro",
            dev.antigravity.shared.model.AppLocalizationFormatter.localizeConnectionStatus(
                "Offline · MacBook Pro",
                dev.antigravity.shared.model.AppLanguage.ZH_HANS,
            ),
        )
        assertEquals(
            "3分钟前",
            dev.antigravity.shared.model.AppLocalizationFormatter.localizeRelativeTime(
                "3m ago",
                dev.antigravity.shared.model.AppLanguage.ZH_HANS,
            ),
        )
        assertEquals(
            "默认",
            dev.antigravity.shared.model.AppLocalizationFormatter.localizeAgentPersona(
                "Default",
                dev.antigravity.shared.model.AppLanguage.ZH_HANS,
            ),
        )

        // 3. Bilingual hero & backdrop greetings
        assertEquals(
            "欢迎回来，Vencial。",
            dev.antigravity.shared.model.UserGreetingFormatter.homeHeroGreeting(
                "Vencial Lee",
                dev.antigravity.shared.model.AppLanguage.ZH_HANS,
            ),
        )
        assertEquals(
            "欢迎回来。",
            dev.antigravity.shared.model.UserGreetingFormatter.homeHeroGreeting(
                null,
                dev.antigravity.shared.model.AppLanguage.ZH_HANS,
            ),
        )
        assertEquals(
            "你的个人开发智能体",
            dev.antigravity.shared.model.UserGreetingFormatter.homeHeroSubtitle(
                dev.antigravity.shared.model.AppLanguage.ZH_HANS,
            ),
        )

        // 4. Synchronous cold-start persistence across SettingsAndCustomizationStore & AntigravityCoreCoordinator
        val sharedPrefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val live1 = AntigravityCoreCoordinator(preferencesStore = sharedPrefs)
        assertEquals(dev.antigravity.shared.model.AppLanguage.ENGLISH, live1.settingsStore.state.value.appearance.language)

        live1.settingsStore.setAppLanguage(dev.antigravity.shared.model.AppLanguage.ZH_HANS)
        assertEquals(dev.antigravity.shared.model.AppLanguage.ZH_HANS, live1.settingsStore.state.value.appearance.language)
        assertEquals("zh-Hans", sharedPrefs.getString(SettingsAndCustomizationStore.KEY_APP_LANGUAGE))

        val live2 = AntigravityCoreCoordinator(preferencesStore = sharedPrefs)
        assertEquals(dev.antigravity.shared.model.AppLanguage.ZH_HANS, live2.settingsStore.state.value.appearance.language)

        // 5. Verification mode (persistPreferences = false) does not overwrite shared preferences
        val verifyStore = SettingsAndCustomizationStore(preferencesStore = sharedPrefs).apply {
            persistPreferences = false
        }
        verifyStore.setAppLanguage(dev.antigravity.shared.model.AppLanguage.ENGLISH)
        assertEquals(dev.antigravity.shared.model.AppLanguage.ENGLISH, verifyStore.state.value.appearance.language)
        assertEquals("zh-Hans", sharedPrefs.getString(SettingsAndCustomizationStore.KEY_APP_LANGUAGE))
    }

    @Test
    fun localAutoPermissionPresetIsolatesFromRemoteAndPersistsAcrossRestarts() {
        val sharedPrefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val store1 = SettingsAndCustomizationStore(preferencesStore = sharedPrefs)
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, store1.state.value.localPermissionPreset)
        assertEquals(AgentPermissionPreset.TURBO, store1.state.value.remotePermissionPreset)

        // Selecting Auto on local persists cleanly while leaving remote Turbo untouched
        store1.selectPermissionPreset(AgentPermissionPreset.AUTO, isRemote = false)
        assertEquals(AgentPermissionPreset.AUTO, store1.state.value.localPermissionPreset)
        assertEquals(AgentPermissionPreset.AUTO, store1.state.value.activePermissionPreset)
        assertEquals(AgentPermissionPreset.AUTO, store1.state.value.permissionPresetFor(isRemote = false))
        assertEquals(AgentPermissionPreset.AUTO, store1.state.value.appearance.globalPermissionPreset)
        assertEquals(AgentPermissionPreset.TURBO, store1.state.value.remotePermissionPreset)
        assertEquals(AgentPermissionPreset.TURBO, store1.state.value.permissionPresetFor(isRemote = true))

        // Attempting Auto on remote resolves safely to Default without mutating local Auto
        store1.selectPermissionPreset(AgentPermissionPreset.AUTO, isRemote = true)
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, store1.state.value.remotePermissionPreset)
        assertEquals(AgentPermissionPreset.AUTO, store1.state.value.localPermissionPreset)

        // Fresh store hydrates both presets from PreferencesStore
        val store2 = SettingsAndCustomizationStore(preferencesStore = sharedPrefs)
        assertEquals(AgentPermissionPreset.AUTO, store2.state.value.localPermissionPreset)
        assertEquals(AgentPermissionPreset.AUTO, store2.state.value.activePermissionPreset)
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, store2.state.value.remotePermissionPreset)

        // Coordinator runtime disambiguation: concrete local file:// summary is never hijacked by same-name Cloud project
        val coordinator = AntigravityCoreCoordinator(preferencesStore = sharedPrefs)
        val cloudProj = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:PocketAntigravity",
            name = "PocketAntigravity",
            pathDisplay = "Cloud · PocketAntigravity",
            workspaceUri = "cloud://venciallee/PocketAntigravity",
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
        )
        val localProj = dev.antigravity.shared.model.ProjectWorkspace(
            id = "local:PocketAntigravity",
            name = "PocketAntigravity",
            pathDisplay = "~/code/PocketAntigravity",
            workspaceUri = "file:///Users/dev/code/PocketAntigravity",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook Pro",
        )
        coordinator.workspaceStore.seedFixture(
            projects = listOf(cloudProj, localProj),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = localProj.id,
        )
        val localSummary = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-local-1",
            title = "Local Auto check",
            projectSlug = "PocketAntigravity",
            workspaceUri = "file:///Users/dev/code/PocketAntigravity",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 2,
            isCloud = false,
        )
        val cloudSummary = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "v1/default/jetski_remote_agents/cloud-1",
            title = "Cloud build",
            projectSlug = "PocketAntigravity",
            workspaceUri = "cloud://venciallee/PocketAntigravity",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 2,
            isCloud = true,
        )
        assertFalse(coordinator.isSummaryCloudRuntime(localSummary.cascadeId, localSummary))
        assertTrue(coordinator.isSummaryCloudRuntime(cloudSummary.cascadeId, cloudSummary))
    }

    @Test
    fun liveProgressSnapshotTracksTaskPortfolioCountsAndAcknowledgesOnForeground() {
        val coordinator = AntigravityCoreCoordinator()
        val runningA = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-open-53",
            title = "Refactor relay streaming",
            projectSlug = "PocketAntigravity",
            workspaceUri = "file:///Users/dev/code/PocketAntigravity",
            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
            stepCount = 53,
            currentStepIndex = 53,
            totalSteps = 53,
        )
        val runningB = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-open-b",
            title = "Update live widget",
            projectSlug = "PocketAntigravity",
            workspaceUri = "file:///Users/dev/code/PocketAntigravity",
            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
            stepCount = 8,
            currentStepIndex = 8,
            totalSteps = 8,
        )
        val idleFinished = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-idle-done",
            title = "Finished idle session",
            projectSlug = "PocketAntigravity",
            workspaceUri = "file:///Users/dev/code/PocketAntigravity",
            status = dev.antigravity.shared.model.CortexStepStatus.UNSPECIFIED,
            stepCount = 12,
            currentStepIndex = 12,
            totalSteps = 12,
        )
        coordinator.conversationSyncStore.updateSummaries { listOf(runningA, runningB, idleFinished) }

        val firstSnapshot = assertNotNull(coordinator.liveProgressSnapshot())
        assertEquals("cas-open-53", firstSnapshot.cascadeId)
        assertEquals(dev.antigravity.shared.model.LiveProgressPhase.RUNNING, firstSnapshot.phase)
        assertEquals(0, firstSnapshot.totalSteps)
        assertEquals(2, firstSnapshot.runningTaskCount)
        assertEquals(0, firstSnapshot.waitingTaskCount)
        assertEquals(0, firstSnapshot.completedTaskCount)

        val runningRow = assertNotNull(firstSnapshot.multiAgentItems.firstOrNull { it.id == "cas-open-53" })
        assertEquals("Running", runningRow.trailingLabel)

        val idleRow = assertNotNull(firstSnapshot.multiAgentItems.firstOrNull { it.id == "cas-idle-done" })
        assertEquals(dev.antigravity.shared.model.LiveProgressPhase.COMPLETED, idleRow.phase)
        assertEquals("Done", idleRow.trailingLabel)

        // When one tracked running task finishes while away, completedTaskCount increments to 1 alongside 1 running.
        coordinator.conversationSyncStore.updateSummaries {
            listOf(
                runningA,
                runningB.copy(status = dev.antigravity.shared.model.CortexStepStatus.UNSPECIFIED),
                idleFinished,
            )
        }
        val midBatchSnapshot = assertNotNull(coordinator.liveProgressSnapshot())
        assertEquals(1, midBatchSnapshot.runningTaskCount)
        assertEquals(1, midBatchSnapshot.completedTaskCount)

        // Returning to foreground acknowledges completed tasks so counts reset cleanly.
        coordinator.markLiveTasksAcknowledged()
        val afterAckSnapshot = assertNotNull(coordinator.liveProgressSnapshot())
        assertEquals(1, afterAckSnapshot.runningTaskCount)
        assertEquals(0, afterAckSnapshot.completedTaskCount)
        assertTrue(afterAckSnapshot.lastUpdatedAtEpochMs > 0L)
        assertFalse(afterAckSnapshot.isStaleAt(afterAckSnapshot.lastUpdatedAtEpochMs + 60_000L))
        assertTrue(
            afterAckSnapshot.isStaleAt(
                afterAckSnapshot.lastUpdatedAtEpochMs + dev.antigravity.shared.model.LiveProgressSnapshot.DEFAULT_STALE_TIMEOUT_MS
            )
        )
        val completedSnapshot = afterAckSnapshot.copy(phase = dev.antigravity.shared.model.LiveProgressPhase.COMPLETED)
        assertFalse(
            completedSnapshot.isStaleAt(
                completedSnapshot.lastUpdatedAtEpochMs + dev.antigravity.shared.model.LiveProgressSnapshot.DEFAULT_STALE_TIMEOUT_MS * 10
            )
        )
    }

    @Test
    fun hydrateFromCacheDemotesStaleRunningAndLiveProgressExcludesOfflineHosts() = runTest {
        // 1. Disk cache hydration must demote persisted transient IN_PROGRESS / PENDING statuses to UNSPECIFIED
        val storage = InMemoryProjectionStorage()
        storage.saveHostShards(
            listOf(
                HostProjectionShard(
                    hostKey = "host:mac-offline-old",
                    instanceId = "mac-offline-old",
                    hostname = "Offline-Studio",
                    isCloud = false,
                    summaries = listOf(
                        dev.antigravity.shared.model.CascadeSummary(
                            cascadeId = "cas-cached-running",
                            title = "Cached stale run",
                            projectSlug = "sample-svc",
                            workspaceUri = "file:///Users/dev/code/sample-svc",
                            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
                            stepCount = 4,
                            originInstanceUuid = "mac-offline-old",
                            originHostName = "Offline-Studio",
                        ),
                        dev.antigravity.shared.model.CascadeSummary(
                            cascadeId = "cas-cached-pending",
                            title = "Cached stale pending",
                            projectSlug = "sample-svc",
                            workspaceUri = "file:///Users/dev/code/sample-svc",
                            status = dev.antigravity.shared.model.CortexStepStatus.PENDING,
                            stepCount = 1,
                            originInstanceUuid = "mac-offline-old",
                            originHostName = "Offline-Studio",
                        ),
                        dev.antigravity.shared.model.CascadeSummary(
                            cascadeId = "cas-cached-done",
                            title = "Cached done",
                            projectSlug = "sample-svc",
                            workspaceUri = "file:///Users/dev/code/sample-svc",
                            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                            stepCount = 6,
                            originInstanceUuid = "mac-offline-old",
                            originHostName = "Offline-Studio",
                        ),
                    ),
                ),
            ),
        )
        val syncStore = ConversationSyncStore(scope = this, projectionStorage = storage)
        syncStore.hydrateFromCache()
        assertEquals(
            dev.antigravity.shared.model.CortexStepStatus.UNSPECIFIED,
            syncStore.state.value.summaries.first { it.cascadeId == "cas-cached-running" }.status,
        )
        assertEquals(
            dev.antigravity.shared.model.CortexStepStatus.UNSPECIFIED,
            syncStore.state.value.summaries.first { it.cascadeId == "cas-cached-pending" }.status,
        )
        assertEquals(
            dev.antigravity.shared.model.CortexStepStatus.DONE,
            syncStore.state.value.summaries.first { it.cascadeId == "cas-cached-done" }.status,
        )

        // 2. Live progress snapshot & active task check must exclude offline hosts and legacy unread chats
        val coordinator = AntigravityCoreCoordinator()
        val onlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "mac-online-1",
            hostname = "Dev-MacBook",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/mac-online-1",
            isOnline = true,
        )
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "mac-offline-2",
            hostname = "Sleeping-Mini",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/mac-offline-2",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(onlineHost, offlineHost),
            statusText = "Connected · Dev-MacBook",
            isCloudOnline = false,
        )
        coordinator.isVerificationMode = false
        coordinator.connectionStore.syncRelayInstances(
            instances = listOf(
                dev.antigravity.shared.protocol.RelayInstanceInfo(
                    uuid = onlineHost.instanceId,
                    name = onlineHost.hostname,
                    version = "2.36.0",
                    supportsChunking = true,
                    status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                ),
                dev.antigravity.shared.protocol.RelayInstanceInfo(
                    uuid = offlineHost.instanceId,
                    name = offlineHost.hostname,
                    version = "2.36.0",
                    supportsChunking = true,
                    status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                ),
            ),
            latencyMs = 20,
        )

        val onlineRunning = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-live-online",
            title = "Active online task",
            projectSlug = "sample-svc",
            workspaceUri = "file:///Users/dev/code/sample-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
            stepCount = 3,
            originInstanceUuid = onlineHost.instanceId,
            originHostName = onlineHost.hostname,
        )
        val offlinePhantomRuns = (1..4).map { idx ->
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "cas-offline-phantom-$idx",
                title = "Offline phantom $idx",
                projectSlug = "sample-svc",
                workspaceUri = "file:///Users/dev/code/sample-svc",
                status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
                stepCount = 5,
                originInstanceUuid = offlineHost.instanceId,
                originHostName = offlineHost.hostname,
            )
        }
        val offlineCloudPhantom = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "v1/default/jetski/cloud-offline-run",
            title = "Offline cloud task",
            projectSlug = "cloud-repo",
            workspaceUri = "cloud://cloud-repo",
            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
            stepCount = 2,
            isCloud = true,
            originHostName = "Antigravity",
        )
        val oldUnreadDone = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-old-unread-done",
            title = "Old unread conversation",
            projectSlug = "sample-svc",
            workspaceUri = "file:///Users/dev/code/sample-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 4,
            isUnread = true,
            originInstanceUuid = onlineHost.instanceId,
            originHostName = onlineHost.hostname,
        )

        coordinator.conversationSyncStore.updateSummaries {
            listOf(onlineRunning, oldUnreadDone) + offlinePhantomRuns
        }

        assertTrue(coordinator.hasActiveLiveTasks())
        val liveSnap = assertNotNull(coordinator.liveProgressSnapshot())
        assertEquals(1, liveSnap.runningTaskCount)
        assertEquals(0, liveSnap.waitingTaskCount)
        assertEquals(0, liveSnap.completedTaskCount)
        assertEquals("cas-live-online", liveSnap.cascadeId)
        assertTrue(liveSnap.multiAgentItems.none { it.id.startsWith("cas-offline-phantom-") })

        // Once the single online task completes, running drops to 0 (never counts the 4 offline phantoms)
        coordinator.conversationSyncStore.updateSummaries {
            listOf(
                onlineRunning.copy(status = dev.antigravity.shared.model.CortexStepStatus.DONE),
                oldUnreadDone,
            ) + offlinePhantomRuns
        }
        assertFalse(coordinator.hasActiveLiveTasks())
        val settledSnap = assertNotNull(coordinator.liveProgressSnapshot())
        assertEquals(0, settledSnap.runningTaskCount)
        assertEquals(1, settledSnap.completedTaskCount)

        // When Cloud auth expires / all channels go offline, even Cloud IN_PROGRESS summaries are excluded
        coordinator.conversationSyncStore.updateSummaries {
            listOf(offlineCloudPhantom) + offlinePhantomRuns
        }
        coordinator.connectionStore.markAllChannelHostsOffline(
            error = dev.antigravity.shared.protocol.AntigravityRpcError.Unauthorized("session expired"),
            preserveCloudOnline = false,
        )
        coordinator.markLiveTasksAcknowledged()
        assertFalse(coordinator.hasActiveLiveTasks())
        assertNull(coordinator.liveProgressSnapshot())

        // Active live sync cadence accelerates when tasks are running vs idle full sync
        assertEquals(
            10.0,
            dev.antigravity.shared.protocol.ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                isLowPowerMode = false,
            ),
        )
        assertEquals(
            20.0,
            dev.antigravity.shared.protocol.ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                isLowPowerMode = true,
            ),
        )
        assertEquals(
            5.0,
            dev.antigravity.shared.protocol.ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
                isLowPowerMode = false,
            ),
        )
    }

    @Test
    fun workspaceStoreCloudAutomationRunAndDeleteRouteDirectlyToOnePlatform() = runTest {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val triggerId = "trg-cloud-nightly-99"
            val aicodeMethods = mutableListOf<String>()
            var relayCalls = 0
            val engine = io.ktor.client.engine.mock.MockEngine { request ->
                val path = request.url.encodedPath
                if (request.url.host == "aicode.clients6.google.com") {
                    aicodeMethods.add(path.substringAfterLast('/'))
                    respond(
                        content = ByteArray(0),
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                } else {
                    relayCalls += 1
                    respond("Mac mini offline", io.ktor.http.HttpStatusCode.ServiceUnavailable)
                }
            }
            val client = dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
                host = dev.antigravity.shared.model.RemoteHostInstance(
                    instanceId = "offline-mac-mini",
                    hostname = "Mac Mini",
                    channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/offline-mac-mini",
                    isOnline = false,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = io.ktor.client.HttpClient(engine),
            )
            val ws = WorkspaceAndAutomationStore()
            ws.seedFixture(
                projects = emptyList(),
                automations = listOf(
                    dev.antigravity.shared.model.AutomationItem(
                        id = triggerId,
                        title = "Cloud Nightly Triage",
                        projectSlug = "PocketAntigravity",
                        scheduleSummary = "Daily at 09:00",
                        section = AutomationSectionKind.SCHEDULED,
                        nextRunText = "Active (Cloud)",
                        lastRunText = "Never run",
                        originInstanceUuid = "cloud:aicode",
                    ),
                ),
                availableRepos = emptyList(),
                contextCandidates = emptyList(),
            )

            ws.runAutomationNow(client = client, automationId = triggerId)
            ws.deleteAutomation(client = client, automationId = triggerId)

            assertEquals(listOf("RunTrigger", "DeleteTrigger"), aicodeMethods)
            assertEquals(0, relayCalls, "Cloud Automation run/delete must bypass offline Mac mini Relay completely")
            assertTrue(ws.state.value.automations.none { it.id == triggerId }, "Deleted Cloud trigger must stay removed without rollback")
        }
    }

    @Test
    fun alwaysOnAutomationPauseResumeAndRestartPreserveSectionAndSendSidecarAction() = runTest {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val actions = mutableListOf<String>()
            val engine = io.ktor.client.engine.mock.MockEngine { req ->
                val bodyText = when (val b = req.body) {
                    is io.ktor.http.content.ByteArrayContent -> b.bytes().decodeToString()
                    is io.ktor.http.content.TextContent -> b.text
                    else -> ""
                }
                actions.add("${req.url.encodedPath}:$bodyText")
                respond(
                    content = """{}""",
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                )
            }
            val client = dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
                host = dev.antigravity.shared.model.RemoteHostInstance(
                    instanceId = "host-local-sidecar",
                    hostname = "demo-mac",
                    endpointUrl = "http://127.0.0.1:42100",
                    channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
                    isOnline = true,
                ),
                httpClientOverride = io.ktor.client.HttpClient(engine),
            )
            val ws = WorkspaceAndAutomationStore()
            ws.seedFixture(
                projects = emptyList(),
                automations = listOf(
                    dev.antigravity.shared.model.AutomationItem(
                        id = "auto-pr-listener",
                        title = "PR Listener",
                        projectSlug = "sample-svc",
                        scheduleSummary = "sample-svc · Always On · listener",
                        section = AutomationSectionKind.ALWAYS_ON,
                        nextRunText = "Listening",
                        lastRunText = "Active",
                        isEnabled = true,
                        isScheduleBuiltin = false,
                        originInstanceUuid = "11111111-2222-3333-4444-555555555555",
                    ),
                ),
                availableRepos = emptyList(),
                contextCandidates = emptyList(),
            )

            ws.pauseAutomation(client = client, automationId = "auto-pr-listener")
            assertEquals(AutomationSectionKind.PAUSED, ws.state.value.automations.single().section)

            ws.resumeAutomation(client = client, automationId = "auto-pr-listener")
            assertEquals(AutomationSectionKind.ALWAYS_ON, ws.state.value.automations.single().section)
            assertEquals("Listening", ws.state.value.automations.single().nextRunText)

            ws.restartAutomation(client = client, automationId = "auto-pr-listener")
            assertEquals("Restarting...", ws.state.value.automations.single().lastRunText)
            assertTrue(actions.any { it.contains("ManageSidecar") && it.contains("SIDECAR_ACTION_RESTART") })
        }
    }

    @Test
    fun liveGitHubPrResolutionUpdatesOnForegroundAndSkipsVerificationMode() = runTest {
        var mergedOnGitHub = false
        var apiCalls = 0
        val mockEngine = io.ktor.client.engine.mock.MockEngine {
            apiCalls += 1
            val payload = if (mergedOnGitHub) {
                """{"state":"closed","merged":true,"merged_at":"2026-11-30T16:06:11Z","title":"fix(voice): remove bar"}"""
            } else {
                """{"state":"open","merged":false,"draft":false,"title":"fix(voice): remove bar"}"""
            }
            respond(
                content = payload,
                status = io.ktor.http.HttpStatusCode.OK,
                headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
            )
        }
        val prClient = dev.antigravity.shared.protocol.GitHubPullRequestStatusClient(
            httpClientOverride = io.ktor.client.HttpClient(mockEngine),
        )
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.githubPrStatusClientOverride = prClient

        val extracted = dev.antigravity.shared.markdown.AntigravityMarkdownParser.extractGitHubPRLinks(
            "See https://github.com/venciallee/PocketAntigravity/pull/111",
        )
        assertEquals(1, extracted.size)
        assertEquals("UNKNOWN", extracted[0].normalizedState)

        val firstResolved = coordinator.resolveGitHubPullRequests(extracted)
        assertEquals("OPEN", firstResolved[0].normalizedState)
        assertEquals("OPEN", coordinator.orchestrationStore.state.value.resolvedPullRequest(extracted[0]).normalizedState)
        assertEquals(1, apiCalls)

        // Simulate user opening PR in Safari/Chrome, merging it, and returning to app foreground
        coordinator.markPullRequestOpenedExternally(extracted[0])
        mergedOnGitHub = true
        coordinator.refreshTrackedPullRequestStatuses(forceRefresh = true)
        assertEquals("MERGED", coordinator.orchestrationStore.state.value.resolvedPullRequest(extracted[0]).normalizedState)
        assertEquals(2, apiCalls)

        // Verification mode must never fire outbound GitHub API requests
        val verifyCoordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        verifyCoordinator.githubPrStatusClientOverride = prClient
        val verifyRes = verifyCoordinator.resolveGitHubPullRequests(extracted, forceRefresh = true)
        assertEquals("UNKNOWN", verifyRes[0].normalizedState)
        assertEquals(2, apiCalls, "ESDD verification mode must not call live GitHub API")
    }

    @Test
    fun displayOptionsPersistsAcrossStoreInstancesAndAutoPinSyncsToBackendWithRemoteUnpin() = runTest {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val prefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
            val store1 = WorkspaceAndAutomationStore(preferencesStore = prefs)
            assertFalse(store1.state.value.displayOptions.autoPinOnMessage)

            store1.updateDisplayOptions {
                it.copy(
                    sortBy = ConversationSortField.TITLE,
                    filterScopeLabel = "Active only",
                    autoPinOnMessage = true,
                )
            }

            val store2 = WorkspaceAndAutomationStore(preferencesStore = prefs)
            assertTrue(store2.state.value.displayOptions.autoPinOnMessage)
            assertEquals(ConversationSortField.TITLE, store2.state.value.displayOptions.sortBy)
            assertEquals("Active only", store2.state.value.filterScopeLabelOrDefault())

            store2.resetDisplayOptions()
            val store3 = WorkspaceAndAutomationStore(preferencesStore = prefs)
            assertFalse(store3.state.value.displayOptions.autoPinOnMessage)

            // End-to-end Auto-Pin remote writeback + stream delta safety + remote unpin reconciliation
            val pinWritePayloads = mutableListOf<String>()
            var serverPinned = false
            val serverCascadeId = "8f24d168-272c-4af9-9691-f5b2e84832fb"
            val mockEngine = io.ktor.client.engine.mock.MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                val payload = when {
                    path.endsWith("/GetWorkspaceInfos") -> """{"workspaceInfos":[{"workspaceUri":"file:///Users/test/repo","displayName":"repo","activeBranch":"main"}]}"""
                    path.endsWith("/GetAllCascadeTrajectories") -> {
                        val pinnedJson = if (serverPinned) "true" else "false"
                        """{"trajectorySummaries":{"$serverCascadeId":{"summary":"Auto-pinned task","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/test/repo"}],"annotations":{"pinned":$pinnedJson}}}}"""
                    }
                    path.endsWith("/StartCascade") -> """{"cascadeId":"$serverCascadeId"}"""
                    path.endsWith("/SendUserCascadeMessage") -> """{}"""
                    path.endsWith("/PinCascade") || path.endsWith("/UpdateConversationAnnotations") -> {
                        pinWritePayloads.add("$path:$bodyText")
                        serverPinned = bodyText.contains("true")
                        """{}"""
                    }
                    else -> """{}"""
                }
                respond(
                    content = payload,
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                )
            }
            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = io.ktor.client.HttpClient(mockEngine),
                    )
                },
            )
            try {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42100",
                    csrfToken = "csrf-test",
                    hostName = "Test Mac",
                    startSummaryStream = false,
                )
                coordinator.setAutoPinOnMessage(true)
                assertTrue(coordinator.workspaceStore.state.value.displayOptions.autoPinOnMessage)

                val draftId = coordinator.createLocalDraftConversation(
                    workspaceUri = "file:///Users/test/repo",
                    projectSlug = "repo",
                    title = "Auto-pinned task",
                    isCloud = false,
                )
                assertTrue(
                    coordinator.syncState.value.summaries.first { it.cascadeId == draftId }.isPinned,
                    "New draft created while autoPinOnMessage=true must immediately be pinned locally",
                )

                val sendOutcome = coordinator.sendMessage(
                    cascadeId = draftId,
                    message = "Ship auto-pin remote sync",
                    workspaceUri = "file:///Users/test/repo",
                    isCloud = false,
                    isOptimisticDraft = true,
                )
                assertEquals(serverCascadeId, sendOutcome.resolvedCascadeId)

                for (i in 0 until 60) {
                    if (pinWritePayloads.isNotEmpty()) break
                    kotlinx.coroutines.delay(25)
                }

                assertTrue(
                    pinWritePayloads.any { it.contains("true") },
                    "Auto-pin must dispatch PinCascade / UpdateConversationAnnotations(true) to backend: $pinWritePayloads",
                )
                assertTrue(serverPinned)
                assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == serverCascadeId }.isPinned)

                // Refresh once while serverPinned == true (clears short in-flight override now that server caught up)
                coordinator.refreshWorkspacesAndSummaries()
                assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == serverCascadeId }.isPinned)

                // Status-only JetboxSubscribeToSummaries frame WITHOUT annotations must NOT wipe isPinned
                val statusOnlyEvent = dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        """{"updates":{"$serverCascadeId":{"summary":"Auto-pinned task","stepCount":3,"status":"CASCADE_RUN_STATUS_RUNNING"}}}""",
                    ) as kotlinx.serialization.json.JsonObject,
                )
                coordinator.conversationSyncStore.applyStreamEvent(statusOnlyEvent)
                assertTrue(
                    coordinator.syncState.value.summaries.first { it.cascadeId == serverCascadeId }.isPinned,
                    "Status-only stream ticks without annotations must preserve isPinned=true",
                )

                // Simulate user unpinning the conversation on Desktop/Web -> next refresh must unpin locally!
                serverPinned = false
                coordinator.refreshWorkspacesAndSummaries()
                assertFalse(
                    coordinator.syncState.value.summaries.first { it.cascadeId == serverCascadeId }.isPinned,
                    "Remote unpin in authoritative server snapshot must reconcile back to false on mobile",
                )
            } finally {
                coordinator.stopLiveChatStream()
            }
        }
    }

    @Test
    fun codeActionDiffDecodingTrajectorySynthesisAndReviewStoreHydration() = runTest {
        val unifiedStepJson = kotlinx.serialization.json.Json.parseToJsonElement(
            """
            {
              "stepIndex": 1,
              "type": "CORTEX_STEP_TYPE_CODE_ACTION",
              "status": "CORTEX_STEP_STATUS_DONE",
              "codeAction": {
                "targetFileUri": "file:///Users/dev/workspace/PocketAntigravity/apps/android/Foo.kt",
                "description": "Inject clock dependency",
                "actionResult": {
                  "edit": {
                    "diff": {
                      "unifiedDiff": {
                        "lines": [
                          {"text": "@@ -42,3 +42,4 @@ fun run()", "type": "UNIFIED_DIFF_LINE_TYPE_HUNK_HEADER"},
                          {"text": "    val old = now()", "type": "UNIFIED_DIFF_LINE_TYPE_DELETE"},
                          {"text": "    val now = clock.now()", "type": "UNIFIED_DIFF_LINE_TYPE_INSERT"},
                          {"text": "    log(now)", "type": "UNIFIED_DIFF_LINE_TYPE_INSERT"},
                          {"text": "    return now", "type": "UNIFIED_DIFF_LINE_TYPE_UNCHANGED"}
                        ]
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject

        val step1 = dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.decodeJsonStep(
            element = unifiedStepJson,
            cascadeId = "cas-live-kmp",
            fallbackIndex = 1,
        )
        assertNotNull(step1)
        val ca1 = assertNotNull(step1.codeAction)
        assertEquals(2, ca1.additions)
        assertEquals(1, ca1.deletions)
        assertEquals(5, ca1.diffPreviewLines.size)

        val parsed = FilePatchDiff.parseUnifiedDiffLines(ca1.diffPreviewLines)
        assertEquals(DiffLine.Kind.HUNK_HEADER, parsed[0].kind)
        assertEquals(42, parsed[1].oldLineNumber)
        assertEquals(42, parsed[2].newLineNumber)
        assertEquals(43, parsed[3].newLineNumber)
        assertEquals(44, parsed[4].newLineNumber)

        val chunkStepJson = kotlinx.serialization.json.Json.parseToJsonElement(
            """
            {
              "stepIndex": 3,
              "type": "CORTEX_STEP_TYPE_CODE_ACTION",
              "status": "CORTEX_STEP_STATUS_DONE",
              "replaceFileContent": {
                "targetFileUri": "file:///Users/dev/workspace/PocketAntigravity/apps/android/Bar.kt",
                "description": "Increase retries",
                "replacementChunks": [
                  {
                    "startLine": 10,
                    "targetContent": "val retries = 1",
                    "replacementContent": "val retries = 3\nval delayMs = 200"
                  }
                ]
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject
        val step2 = dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.decodeJsonStep(
            element = chunkStepJson,
            cascadeId = "cas-live-kmp",
            fallbackIndex = 3,
        )
        assertNotNull(step2)

        val turn1User = CascadeStep(
            cascadeId = "cas-live-kmp",
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Fix Foo",
        )
        val turn2User = CascadeStep(
            cascadeId = "cas-live-kmp",
            stepIndex = 2,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Fix Bar",
        )
        val artifactStep = CascadeStep(
            cascadeId = "cas-live-kmp",
            stepIndex = 4,
            type = CortexStepType.CODE_ACTION,
            status = CortexStepStatus.DONE,
            codeAction = CodeActionPayload(
                targetFileUri = "file:///Users/dev/.gemini/antigravity/brain/cas-live-kmp/plan.md",
                description = "Write plan",
                additions = 8,
                deletions = 0,
                isArtifactFile = true,
            ),
        )

        val reviewStore = ReviewAndVcsStore()
        reviewStore.hydrateFromStepsIfEmpty(listOf(turn1User, step1, turn2User, step2, artifactStep))
        assertEquals(2, reviewStore.state.value.diffs.size)
        assertEquals("apps/android/Foo.kt", reviewStore.state.value.diffs[0].filePath)
        assertEquals(1, reviewStore.state.value.diffs[0].turnNumber)
        assertEquals("apps/android/Bar.kt", reviewStore.state.value.diffs[1].filePath)
        assertEquals(2, reviewStore.state.value.diffs[1].turnNumber)

        reviewStore.selectDiffFileByPath("Bar.kt")
        assertEquals(1, reviewStore.state.value.selectedDiffFileIndex)

        val synthesizedArtifacts = dev.antigravity.shared.model.ArtifactSnapshot.mergeUserVisible(
            remote = emptyList(),
            steps = listOf(turn1User, step1, turn2User, step2, artifactStep),
        )
        assertEquals(1, synthesizedArtifacts.size)
        assertEquals("plan.md", synthesizedArtifacts[0].title)
        assertEquals(dev.antigravity.shared.model.ArtifactKind.IMPLEMENTATION_PLAN, synthesizedArtifacts[0].kind)

        reviewStore.refreshArtifacts(
            client = null,
            cascadeId = "cas-live-kmp",
            fallbackSteps = listOf(artifactStep),
        )
        assertEquals(1, reviewStore.state.value.artifacts.size)
        reviewStore.addPlanComment("plan.md", "Plan", "Check scope")
        assertEquals(1, reviewStore.state.value.planComments.size)

        reviewStore.resetForConversation()
        assertTrue(reviewStore.state.value.diffs.isEmpty())
        assertTrue(reviewStore.state.value.artifacts.isEmpty())
        assertTrue(reviewStore.state.value.planComments.isEmpty())
        assertEquals("", reviewStore.state.value.selectedArtifactPath)
        assertEquals(0, reviewStore.state.value.selectedDiffTurn)

        val orchStore = OrchestrationAndSideChannelStore()
        orchStore.updateLiveOverview(
            dev.antigravity.shared.model.ConversationOverviewSnapshot(
                modifiedFiles = listOf("apps/android/Foo.kt"),
                changedFilesCount = 1,
                totalAdditions = 10,
            ),
        )
        assertEquals(1, orchStore.state.value.overview.modifiedFiles.size)
        orchStore.resetForConversation()
        assertTrue(orchStore.state.value.overview.modifiedFiles.isEmpty())
        assertEquals(0, orchStore.state.value.overview.totalAdditions)
    }

    @Test
    fun liveSettingsStoreDefaultsToEmptyCustomizationsAndReportsDisconnectedStates() = runTest {
        val freshSettings = SettingsAndCustomizationStore()
        assertTrue(freshSettings.state.value.customizations.isEmpty)
        assertEquals(
            dev.antigravity.shared.model.CustomizationsLoadPhase.IDLE,
            freshSettings.state.value.customizationsLoadPhase,
        )
        assertEquals("", freshSettings.state.value.customizations.loadedTokensLabel)
        assertFalse(freshSettings.state.value.customizations.plugins.any { it.name == "Firebase" || it.name == "Datadog" })

        val coordinator = AntigravityCoreCoordinator()
        // Unpaired live global customizations must report DISCONNECTED with empty catalog (never fake demo data)
        val globalCatalog = coordinator.refreshCustomizations(workspaceUri = null)
        assertTrue(globalCatalog.isEmpty)
        assertEquals(
            dev.antigravity.shared.model.CustomizationsLoadPhase.DISCONNECTED,
            coordinator.settingsStore.state.value.customizationsLoadPhase,
        )
        assertTrue(
            coordinator.settingsStore.state.value.customizationsErrorMessage?.contains("Connect to Antigravity Desktop") == true,
        )

        // Cloud workspace must report DISCONNECTED explaining local Desktop inventory is unavailable
        val cloudCatalog = coordinator.refreshCustomizations(
            workspaceUri = "cloud://acme/web-console",
            isCloudProject = true,
        )
        assertTrue(cloudCatalog.isEmpty)
        assertEquals(
            dev.antigravity.shared.model.CustomizationsLoadPhase.DISCONNECTED,
            coordinator.settingsStore.state.value.customizationsLoadPhase,
        )
        assertEquals("Cloud", coordinator.settingsStore.state.value.customizationsHostName)
        assertTrue(
            coordinator.settingsStore.state.value.customizationsErrorMessage?.contains("Cloud workspaces") == true,
        )
        coordinator.close()
    }

    @Test
    fun interactiveDemoModeEntersPopulatesFixturesPreservesLanguageAndExitsCleanly() = runTest {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        assertFalse(coordinator.isInteractiveDemoMode)
        assertFalse(coordinator.isVerificationMode)
        assertFalse(coordinator.connectionState.value.hasPairedBackend)

        // Preserve user's chosen language when entering Interactive Demo Mode
        coordinator.settingsStore.setAppLanguage(AppLanguage.ZH_HANS)
        coordinator.enterInteractiveDemoMode()

        assertTrue(coordinator.isInteractiveDemoMode)
        assertTrue(coordinator.isVerificationMode)
        assertTrue(coordinator.connectionState.value.isDemoMode)
        assertTrue(coordinator.connectionState.value.hasPairedBackend)
        assertEquals(AppLanguage.ZH_HANS, coordinator.settingsStore.state.value.appearance.language)
        assertTrue(coordinator.syncState.value.summaries.isNotEmpty())
        assertTrue(coordinator.workspaceStore.state.value.projects.isNotEmpty())
        assertEquals("", coordinator.chatState.value.draftInputText)

        // Exiting Interactive Demo Mode clears sample fixtures and re-enables live pairing
        coordinator.exitInteractiveDemoMode()

        assertFalse(coordinator.isInteractiveDemoMode)
        assertFalse(coordinator.isVerificationMode)
        assertFalse(coordinator.connectionState.value.isDemoMode)
        assertFalse(coordinator.connectionState.value.hasPairedBackend)
        assertTrue(coordinator.syncState.value.summaries.isEmpty())
        assertTrue(coordinator.chatState.value.stepsByCascadeId.isEmpty())
        coordinator.close()
    }

    @Test
    fun starterModelCatalogPersistsBlocksDisabledSelectionAndProtectsAgainstOfflineOverwrite() {
        val prefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val store1 = SettingsAndCustomizationStore(preferencesStore = prefs)
        assertFalse(store1.state.value.hasLiveModelCatalog)

        val hydrogen = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_HYDROGEN_HIGH",
            displayName = "Gemini 4 Hydrogen",
            subtitle = "Fast execution",
            thinkingEffort = ThinkingEffortLevel.HIGH,
            supportedEfforts = listOf(ThinkingEffortLevel.MEDIUM, ThinkingEffortLevel.HIGH),
            isNewBadge = true,
            effortVariantModelIds = mapOf(
                "medium" to "MODEL_HYDROGEN_MED",
                "high" to "MODEL_HYDROGEN_HIGH",
            ),
        )
        val carbonDisabled = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_CARBON_PRO",
            displayName = "Gemini 4 Carbon",
            subtitle = "Balanced SWE reasoning",
            supportedEfforts = emptyList(),
            badgeTag = "Paid Pro",
            isDisabled = true,
            disabledReason = "Paid Pro",
            requiresPaidPlan = true,
        )
        val neonDisabled = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_NEON_PRO",
            displayName = "Gemini 4 Neon",
            subtitle = "Frontier reasoning",
            supportedEfforts = emptyList(),
            badgeTag = "Paid Pro",
            isDisabled = true,
            disabledReason = "Paid Pro",
            requiresPaidPlan = true,
        )

        val starterCatalog = dev.antigravity.shared.model.LiveModelCatalogResult(
            models = listOf(hydrogen, carbonDisabled, neonDisabled),
            quota = dev.antigravity.shared.model.ModelUsageQuota(
                planTierLabel = "Antigravity Starter",
                geminiFiveHourRemaining = 0.85,
            ),
            defaultModelId = "MODEL_NEON_PRO",
            isFromLiveServer = true,
            accountPlanDisplayName = "Antigravity Starter",
            isStarterOrFreeTier = true,
        )

        store1.applyModelCatalog(starterCatalog)
        assertTrue(store1.state.value.hasLiveModelCatalog)
        assertEquals("Antigravity Starter", store1.state.value.accountPlanDisplayName)
        assertTrue(store1.state.value.isStarterOrFreeTier)
        assertEquals("MODEL_HYDROGEN_HIGH", store1.state.value.selectedModelId)
        assertEquals(2, dev.antigravity.shared.model.CascadeModelConfig.disabledModels(store1.state.value.models).size)

        // Selecting a disabled Paid Pro model must be rejected without mutating selection
        store1.selectModel("MODEL_CARBON_PRO")
        assertEquals("MODEL_HYDROGEN_HIGH", store1.state.value.selectedModelId)

        // Offline fallback catalog must NEVER overwrite a previously synced live account catalog
        store1.applyModelCatalog(
            dev.antigravity.shared.model.LiveModelCatalogResult(
                models = dev.antigravity.shared.model.CascadeModelConfig.liveDefaultCatalog,
                isFromLiveServer = false,
            ),
        )
        assertTrue(store1.state.value.hasLiveModelCatalog)
        assertEquals(
            listOf("Gemini 4 Hydrogen", "Gemini 4 Carbon", "Gemini 4 Neon"),
            store1.state.value.models.map { it.displayName },
        )

        // Cold-start instance immediately hydrates persisted live Starter catalog
        val store2 = SettingsAndCustomizationStore(preferencesStore = prefs)
        assertTrue(store2.state.value.hasLiveModelCatalog)
        assertEquals("Antigravity Starter", store2.state.value.accountPlanDisplayName)
        assertEquals("MODEL_HYDROGEN_HIGH", store2.state.value.selectedModelId)
        assertEquals(2, dev.antigravity.shared.model.CascadeModelConfig.disabledModels(store2.state.value.models).size)

        // Sign-out clears persisted catalog and resets live flag
        store2.resetModelCatalogForSignOut()
        assertFalse(store2.state.value.hasLiveModelCatalog)
        assertEquals(null, prefs.getString(SettingsAndCustomizationStore.KEY_CACHED_MODEL_CATALOG))
    }

    @Test
    fun sidebarContextMenuMutationsPinProjectUnreadRenameArchiveStopAndRollback() = runTest {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            // 1. Persisted pinnedProjectIds survives cold-start reload via KeyValuePreferencesStore
            val prefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
            val ws1 = WorkspaceAndAutomationStore(preferencesStore = prefs)
            assertFalse(ws1.isProjectPinned("sample-svc"))
            ws1.toggleProjectPinned("sample-svc")
            assertTrue(ws1.isProjectPinned("sample-svc"))
            assertTrue("sample-svc" in ws1.state.value.pinnedProjectIds)

            val ws2 = WorkspaceAndAutomationStore(preferencesStore = prefs)
            assertTrue(ws2.isProjectPinned("sample-svc"))
            ws2.toggleProjectPinned("sample-svc")
            assertFalse(ws2.isProjectPinned("sample-svc"))

            // 2. ISO-8601 UTC formatter & markedAsUnread JSON decoding
            assertEquals(
                "2026-01-15T12:30:45.123Z",
                dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.formatIso8601Utc(1_768_480_245_123L),
            )
            val unreadSummaryJson = kotlinx.serialization.json.Json.parseToJsonElement(
                """{"summary":"Unread Sync Task","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","annotations":{"markedAsUnread":true}}""",
            ) as kotlinx.serialization.json.JsonObject
            val decodedUnread = assertNotNull(
                dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.decodeTrajectorySummaryEntry(
                    cascadeId = "11111111-2222-3333-4444-555555555555",
                    value = unreadSummaryJson,
                ),
            )
            assertTrue(decodedUnread.isUnread, "annotations.markedAsUnread=true must decode as unread")

            // 3. Live backend sync for Rename, Mark Unread (incl. 400 fallback), Unarchive, and Stop
            val serverId = "22222222-3333-4444-5555-666666666666"
            val rpcLog = MutableStateFlow<List<Pair<String, String>>>(emptyList())
            val rejectMarkedAsUnreadOnce = MutableStateFlow(true)
            val failNextRename = MutableStateFlow(false)

            val mockEngine = io.ktor.client.engine.mock.MockEngine { request ->
                val path = request.url.encodedPath
                val body = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
                val method = path.substringAfterLast('/')
                rpcLog.update { it + (method to body) }
                val jsonHeaders = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json")
                when {
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"$serverId":{"summary":"Initial Task","stepCount":2,"status":"CASCADE_RUN_STATUS_RUNNING","lastModifiedTime":"2026-06-01T10:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}],"annotations":{"pinned":false,"archived":false,"lastUserViewTime":"2026-06-01T10:05:00Z"}}}}""",
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc","activeBranch":"main"}]}""",
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                    path.endsWith("/RenameCascade") -> {
                        if (failNextRename.value) {
                            respond(
                                content = """{"code":"internal","message":"Simulated rename failure"}""",
                                status = io.ktor.http.HttpStatusCode.InternalServerError,
                                headers = jsonHeaders,
                            )
                        } else {
                            respond(
                                content = "{}",
                                status = io.ktor.http.HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        }
                    }
                    path.endsWith("/UpdateConversationAnnotations") -> {
                        if (body.contains("markedAsUnread") && rejectMarkedAsUnreadOnce.compareAndSet(true, false)) {
                            respond(
                                content = """{"code":"invalid_argument","message":"unknown field markedAsUnread"}""",
                                status = io.ktor.http.HttpStatusCode.BadRequest,
                                headers = jsonHeaders,
                            )
                        } else {
                            respond(
                                content = "{}",
                                status = io.ktor.http.HttpStatusCode.OK,
                                headers = jsonHeaders,
                            )
                        }
                    }
                    else -> respond(
                        content = "{}",
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = jsonHeaders,
                    )
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = io.ktor.client.HttpClient(mockEngine),
                    )
                },
            )
            try {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:18499",
                    csrfToken = "test-csrf",
                    hostName = "Dev Mac",
                    startSummaryStream = false,
                )
                assertEquals(1, coordinator.syncState.value.summaries.size)

                // Rename succeeds and persists remotely
                coordinator.renameConversation(serverId, "Refactored Sync Loop")
                for (i in 0 until 60) {
                    if (rpcLog.value.any { it.first == "RenameCascade" }) break
                    kotlinx.coroutines.delay(25)
                }
                assertEquals(
                    "Refactored Sync Loop",
                    coordinator.syncState.value.summaries.first { it.cascadeId == serverId }.title,
                )

                // Rename failure rolls back to previous title
                failNextRename.value = true
                coordinator.renameConversation(serverId, "Broken Title")
                for (i in 0 until 60) {
                    if (coordinator.syncState.value.summaries.first { it.cascadeId == serverId }.title == "Refactored Sync Loop") break
                    kotlinx.coroutines.delay(25)
                }
                assertEquals(
                    "Refactored Sync Loop",
                    coordinator.syncState.value.summaries.first { it.cascadeId == serverId }.title,
                )
                failNextRename.value = false

                // Stop running conversation dispatches CancelCascadeInvocation and marks CANCELLED
                coordinator.stopConversation(serverId)
                for (i in 0 until 60) {
                    if (rpcLog.value.any { it.first == "CancelCascadeInvocation" }) break
                    kotlinx.coroutines.delay(25)
                }
                assertEquals(
                    CortexStepStatus.CANCELLED,
                    coordinator.syncState.value.summaries.first { it.cascadeId == serverId }.status,
                )
                assertTrue(rpcLog.value.any { it.first == "CancelCascadeInvocation" && it.second.contains(serverId) })

                // Mark Unread sends UpdateConversationAnnotations(markedAsUnread=true) and falls back cleanly on HTTP 400
                coordinator.toggleConversationUnread(serverId)
                for (i in 0 until 60) {
                    if (rpcLog.value.count { it.first == "UpdateConversationAnnotations" } >= 2) break
                    kotlinx.coroutines.delay(25)
                }
                assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == serverId }.isUnread)
                val annotBodies = rpcLog.value.filter { it.first == "UpdateConversationAnnotations" }.map { it.second }
                assertTrue(annotBodies.any { it.contains("markedAsUnread") })
                assertTrue(annotBodies.any { it.contains("lastUserViewTime") })

                // Archive then wait before Unarchive (deterministic ordering, zero concurrent races)
                coordinator.setConversationArchived(serverId, isArchived = true)
                assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == serverId }.isArchived)
                for (i in 0 until 60) {
                    if (rpcLog.value.count { it.first == "ArchiveCascade" } >= 1) break
                    kotlinx.coroutines.delay(25)
                }
                coordinator.setConversationArchived(serverId, isArchived = false)
                assertFalse(coordinator.syncState.value.summaries.first { it.cascadeId == serverId }.isArchived)
                for (i in 0 until 60) {
                    if (rpcLog.value.count { it.first == "ArchiveCascade" } >= 2) break
                    kotlinx.coroutines.delay(25)
                }
                assertTrue(rpcLog.value.any { it.first == "ArchiveCascade" && it.second.contains("\"isArchived\":false") })
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun newProjectTargetResolverFollowsZeroOneMultiOnlineDeviceRulesAndPathResolution() {
        // 0 online devices + Cloud online -> defaults to Cloud, never a fake "MacBook Pro"
        val offlineStateCloudOnline = ConnectionState(
            hasPairedBackend = true,
            isConnected = false,
            isDeviceNetworkReachable = true,
            isCloudOnline = true,
            activeHost = dev.antigravity.shared.model.RemoteHostInstance(
                instanceId = "win-pc-1",
                hostname = "Windows-Workstation",
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/win-pc-1",
                isOnline = false,
            ),
            availableRelayInstances = listOf(
                dev.antigravity.shared.protocol.RelayInstanceInfo(
                    uuid = "win-pc-1",
                    name = "Windows-Workstation",
                    status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                ),
            ),
        )
        val res0 = offlineStateCloudOnline.resolveNewProjectTargets(isVerificationMode = false)
        assertTrue(res0.onlineHosts.isEmpty())
        assertTrue(res0.isCloudAvailable)
        assertTrue(res0.hasAnyAvailableTarget)
        assertEquals(ProjectRuntimeTarget.CLOUD, res0.defaultRuntime)
        assertEquals(null, res0.defaultHost)

        // 0 online devices + Cloud offline -> no targets available
        val allOffline = offlineStateCloudOnline.copy(isCloudOnline = false)
        val resNone = allOffline.resolveNewProjectTargets(isVerificationMode = false)
        assertFalse(resNone.hasAnyAvailableTarget)
        assertEquals(null, resNone.defaultRuntime)

        // 1 online Windows device + 1 offline device -> selects the single online Windows device by default
        val singleOnlineState = offlineStateCloudOnline.copy(
            availableRelayInstances = listOf(
                dev.antigravity.shared.protocol.RelayInstanceInfo(
                    uuid = "win-pc-1",
                    name = "Windows-Workstation",
                    status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                ),
                dev.antigravity.shared.protocol.RelayInstanceInfo(
                    uuid = "old-laptop",
                    name = "Old-Laptop",
                    status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                ),
            ),
            selectedHostScope = dev.antigravity.shared.model.AgentsHostFilterScope.AllHosts,
        )
        val res1 = singleOnlineState.resolveNewProjectTargets(isVerificationMode = false)
        assertEquals(1, res1.onlineHosts.size)
        assertEquals("Windows-Workstation", res1.onlineHosts.first().displayName)
        assertEquals(ProjectRuntimeTarget.MAC_BOOK_PRO, res1.defaultRuntime)
        assertEquals("win-pc-1", res1.defaultHost?.instanceId)
        assertFalse(res1.canSwitchLocalHosts)

        // Scoped to Cloud with 1 online device -> honors Cloud default while keeping online device switchable
        val res1CloudScope = singleOnlineState.copy(
            selectedHostScope = dev.antigravity.shared.model.AgentsHostFilterScope.AntigravityCloud,
        ).resolveNewProjectTargets(isVerificationMode = false)
        assertEquals(ProjectRuntimeTarget.CLOUD, res1CloudScope.defaultRuntime)
        assertEquals("Windows-Workstation", res1CloudScope.defaultHost?.displayName)

        // Multiple online devices -> defaults to scoped online device (or first), switchable among online hosts only
        val multiOnlineState = singleOnlineState.copy(
            availableRelayInstances = listOf(
                dev.antigravity.shared.protocol.RelayInstanceInfo(
                    uuid = "win-pc-1",
                    name = "Windows-Workstation",
                    status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                ),
                dev.antigravity.shared.protocol.RelayInstanceInfo(
                    uuid = "linux-box-2",
                    name = "Linux-DevBox",
                    status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                ),
                dev.antigravity.shared.protocol.RelayInstanceInfo(
                    uuid = "offline-3",
                    name = "Offline-Desktop",
                    status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                ),
            ),
            selectedHostScope = dev.antigravity.shared.model.AgentsHostFilterScope.LocalHost(
                id = "linux-box-2",
                name = "Linux-DevBox",
            ),
        )
        val resMulti = multiOnlineState.resolveNewProjectTargets(isVerificationMode = false)
        assertEquals(listOf("Windows-Workstation", "Linux-DevBox"), resMulti.onlineHosts.map { it.displayName })
        assertTrue(resMulti.canSwitchLocalHosts)
        assertEquals(ProjectRuntimeTarget.MAC_BOOK_PRO, resMulti.defaultRuntime)
        assertEquals("linux-box-2", resMulti.defaultHost?.instanceId)

        // Draft path & name resolution for Windows and Unix folder paths
        val winDraft = NewProjectDraft(
            runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO,
            projectName = "",
            localFolderPath = """C:\Users\dev\repos\sample-svc""",
            targetHostId = "win-pc-1",
            targetHostName = "Windows-Workstation",
        )
        assertEquals("sample-svc", winDraft.resolvedProjectName())
        assertEquals("file:///C:/Users/dev/repos/sample-svc", winDraft.resolvedLocalWorkspaceUri())

        val unixDraft = NewProjectDraft(
            runsOn = ProjectRuntimeTarget.MAC_BOOK_PRO,
            projectName = "",
            localFolderPath = "/Users/dev/code/demo-agent/",
        )
        assertEquals("demo-agent", unixDraft.resolvedProjectName())
        assertEquals("file:///Users/dev/code/demo-agent/", unixDraft.resolvedLocalWorkspaceUri())
    }

    @Test
    fun desktopAndRemotePermissionSettingsBidirectionalSyncAndConversationAnnotations() = runTest {
        var serverUserSettings = mutableMapOf<String, Any>(
            "enableTerminalSandbox" to true,
            "autoExecutionPolicy" to 2, // AUTO
            "nonWorkspaceFileAccessPolicy" to 2, // ASK
            "permissionPreset" to 6, // AUTO
        )
        var serverRemotePreset = 1 // DEFAULT
        var failNextWrite = false
        val jetboxWriteBodies = mutableListOf<String>()
        val remoteWriteBodies = mutableListOf<String>()
        val annotationBodies = mutableListOf<String>()

        val mockEngine = io.ktor.client.engine.mock.MockEngine { request ->
            val path = request.url.encodedPath
            val bodyText = runCatching { request.body.toByteArray().decodeToString() }.getOrDefault("")
            when {
                path.endsWith("/JetboxReadUserConfig") -> {
                    val json = """{"userConfig":{"userSettings":{"enableTerminalSandbox":${serverUserSettings["enableTerminalSandbox"]},"autoExecutionPolicy":${serverUserSettings["autoExecutionPolicy"]},"nonWorkspaceFileAccessPolicy":${serverUserSettings["nonWorkspaceFileAccessPolicy"]},"permissionPreset":${serverUserSettings["permissionPreset"]}}}}"""
                    respond(
                        content = json,
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                    )
                }
                path.endsWith("/GetPermissionSettings") -> {
                    respond(
                        content = """{"globalPreset":$serverRemotePreset}""",
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                    )
                }
                path.endsWith("/JetboxWriteState") -> {
                    if (failNextWrite) {
                        respond(
                            content = """{"code":"internal","message":"desktop config locked"}""",
                            status = io.ktor.http.HttpStatusCode.InternalServerError,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                        )
                    } else {
                        jetboxWriteBodies.add(bodyText)
                        val obj = kotlinx.serialization.json.Json.parseToJsonElement(bodyText) as kotlinx.serialization.json.JsonObject
                        val us = (obj["userConfig"] as? kotlinx.serialization.json.JsonObject)
                            ?.get("userSettings") as? kotlinx.serialization.json.JsonObject
                        us?.forEach { (k, v) ->
                            val prim = v as? kotlinx.serialization.json.JsonPrimitive
                            if (prim != null) {
                                serverUserSettings[k] = when {
                                    prim.content == "true" -> true
                                    prim.content == "false" -> false
                                    else -> prim.content.toIntOrNull() ?: prim.content
                                }
                            }
                        }
                        respond(
                            content = """{}""",
                            status = io.ktor.http.HttpStatusCode.OK,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                path.endsWith("/UpdatePermissionSettings") -> {
                    if (failNextWrite) {
                        respond(
                            content = """{"code":"internal","message":"remote settings unavailable"}""",
                            status = io.ktor.http.HttpStatusCode.InternalServerError,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                        )
                    } else {
                        remoteWriteBodies.add(bodyText)
                        val obj = kotlinx.serialization.json.Json.parseToJsonElement(bodyText) as kotlinx.serialization.json.JsonObject
                        val presetVal = (obj["preset"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                        if (presetVal != null) serverRemotePreset = presetVal
                        respond(
                            content = """{}""",
                            status = io.ktor.http.HttpStatusCode.OK,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                path.endsWith("/UpdateConversationAnnotations") -> {
                    if (failNextWrite) {
                        respond(
                            content = """{"code":"internal","message":"annotation write rejected"}""",
                            status = io.ktor.http.HttpStatusCode.InternalServerError,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                        )
                    } else {
                        annotationBodies.add(bodyText)
                        respond(
                            content = """{}""",
                            status = io.ktor.http.HttpStatusCode.OK,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                else -> respond(
                    content = """{}""",
                    status = io.ktor.http.HttpStatusCode.OK,
                    headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json"),
                )
            }
        }

        val host = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "demo-host-1",
            hostname = "demo-mac",
            version = "2.37.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:42100",
            isOnline = true,
        )
        val client = dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
            host = host,
            csrfToken = "demo-csrf",
            httpClientOverride = io.ktor.client.HttpClient(mockEngine),
        )
        val prefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val store = SettingsAndCustomizationStore(preferencesStore = prefs)

        // 1. Pull synced settings from PC (local = AUTO, remote = DEFAULT)
        val snapshot = store.refreshPermissionSettingsFromHost(client = client, originHostName = "demo-mac")
        assertNotNull(snapshot)
        assertTrue(snapshot.localSyncedFromHost)
        assertTrue(snapshot.remoteSyncedFromHost)
        assertEquals(AgentPermissionPreset.AUTO, store.state.value.localPermissionPreset)
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, store.state.value.remotePermissionPreset)
        assertTrue(store.state.value.localPermissionSyncedFromHost)
        assertTrue(store.state.value.remotePermissionSyncedFromHost)
        assertEquals("demo-mac", store.state.value.syncedPermissionHostName)

        // 2. Write Local (This Computer) -> Turbo fires 4 sequential JetboxWriteState calls
        val localOk = store.updateGlobalPermissionPreset(
            client = client,
            preset = AgentPermissionPreset.TURBO,
            isRemote = false,
            isHostOnline = true,
            isLiveMode = true,
        )
        assertTrue(localOk.succeeded)
        assertEquals(4, jetboxWriteBodies.size)
        assertEquals(AgentPermissionPreset.TURBO, store.state.value.localPermissionPreset)
        assertEquals(3, serverUserSettings["permissionPreset"])
        assertEquals(3, serverUserSettings["autoExecutionPolicy"])
        assertEquals(false, serverUserSettings["enableTerminalSandbox"])

        // 3. Write Remote -> Request Review fires UpdatePermissionSettings({"preset":2})
        val remoteOk = store.updateGlobalPermissionPreset(
            client = client,
            preset = AgentPermissionPreset.REQUEST_REVIEW,
            isRemote = true,
            isHostOnline = true,
            isLiveMode = true,
        )
        assertTrue(remoteOk.succeeded)
        assertEquals(1, remoteWriteBodies.size)
        assertTrue(remoteWriteBodies.single().contains(""""preset":2"""))
        assertEquals(AgentPermissionPreset.REQUEST_REVIEW, store.state.value.remotePermissionPreset)

        // 4. Write failure rolls back optimistic state and surfaces error
        failNextWrite = true
        val failedLocal = store.updateGlobalPermissionPreset(
            client = client,
            preset = AgentPermissionPreset.REQUEST_REVIEW,
            isRemote = false,
            isHostOnline = true,
            isLiveMode = true,
        )
        assertFalse(failedLocal.succeeded)
        assertEquals(AgentPermissionPreset.TURBO, store.state.value.localPermissionPreset)
        assertTrue(!store.state.value.permissionSyncError.isNullOrBlank())

        // 5. Offline PC rejects global Settings write without silently pretending it synced
        failNextWrite = false
        val offlineRes = store.updateGlobalPermissionPreset(
            client = client,
            preset = AgentPermissionPreset.AUTO,
            isRemote = false,
            isHostOnline = false,
            isLiveMode = true,
        )
        assertFalse(offlineRes.succeeded)
        assertEquals(AgentPermissionPreset.TURBO, store.state.value.localPermissionPreset)

        // 6. Per-conversation draft override does NOT mutate global Settings
        val draftRes = store.updateConversationPermissionPreset(
            client = client,
            cascadeId = null,
            preset = AgentPermissionPreset.AUTO,
            isRemote = false,
            isLiveMode = true,
        )
        assertTrue(draftRes.succeeded)
        assertEquals(AgentPermissionPreset.TURBO, store.state.value.localPermissionPreset)
        assertEquals(AgentPermissionPreset.AUTO, store.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = false))
        assertEquals(0, annotationBodies.size)

        // 7. Existing conversation writes UpdateConversationAnnotations without mutating global Settings, and reverts to 0
        val convRes = store.updateConversationPermissionPreset(
            client = client,
            cascadeId = "conv-sync-42",
            preset = AgentPermissionPreset.REQUEST_REVIEW,
            isRemote = false,
            isLiveMode = true,
        )
        assertTrue(convRes.succeeded)
        assertEquals(AgentPermissionPreset.TURBO, store.state.value.localPermissionPreset)
        assertEquals(AgentPermissionPreset.REQUEST_REVIEW, store.state.value.effectivePermissionPresetFor(cascadeId = "conv-sync-42", isRemote = false))
        assertEquals(1, annotationBodies.size)
        assertTrue(annotationBodies[0].contains(""""cascadeIds":["conv-sync-42"]"""))
        assertTrue(annotationBodies[0].contains(""""permissionPreset":2"""))

        val clearRes = store.updateConversationPermissionPreset(
            client = client,
            cascadeId = "conv-sync-42",
            preset = AgentPermissionPreset.TURBO, // matches global default -> clear override to 0
            isRemote = false,
            isLiveMode = true,
        )
        assertTrue(clearRes.succeeded)
        assertFalse(store.state.value.hasConversationPermissionOverride(cascadeId = "conv-sync-42", isRemote = false))
        assertEquals(2, annotationBodies.size)
        assertTrue(annotationBodies[1].contains(""""permissionPreset":0"""))

        // 8. Live annotation failure rolls back per-conversation override
        failNextWrite = true
        val convFail = store.updateConversationPermissionPreset(
            client = client,
            cascadeId = "conv-sync-42",
            preset = AgentPermissionPreset.AUTO,
            isRemote = false,
            isLiveMode = true,
        )
        assertFalse(convFail.succeeded)
        assertEquals(AgentPermissionPreset.TURBO, store.state.value.effectivePermissionPresetFor(cascadeId = "conv-sync-42", isRemote = false))
    }

    @Test
    fun coordinatorEmitsApprovalNotificationEventsAcrossStreamBatchAndBackgroundStates() = runTest {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val emitted = mutableListOf<dev.antigravity.shared.model.ConversationNotificationEvent>()
        val collectJob = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            coordinator.notificationEvents.collect { emitted.add(it) }
        }

        val runningA = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-notif-a",
            title = "Deploy Staging",
            projectSlug = "sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
            stepCount = 3,
        )
        val runningB = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-notif-b",
            title = "Run Migration",
            projectSlug = "sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
            stepCount = 5,
        )
        coordinator.conversationSyncStore.updateSummaries { listOf(runningA, runningB) }

        // 1. Two conversations transitioning IN_PROGRESS -> WAITING in the same stream batch must BOTH emit
        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    runningA.copy(
                        status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                        stepCount = 4,
                        pendingInteractionTitle = "git push origin main",
                    ),
                    runningB.copy(
                        status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                        stepCount = 6,
                        pendingInteractionTitle = "sqlx migrate run",
                    ),
                ),
            ),
        )
        assertEquals(2, emitted.size)
        assertEquals(setOf("cas-notif-a", "cas-notif-b"), emitted.map { it.cascadeId }.toSet())
        assertTrue(emitted.all { it.isApproval })
        assertEquals("git push origin main", emitted.first { it.cascadeId == "cas-notif-a" }.pendingActionPreview)

        // 2. Duplicate stream snapshot for the exact same waiting step must NOT re-emit
        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    runningA.copy(
                        status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                        stepCount = 4,
                        pendingInteractionTitle = "git push origin main",
                    ),
                ),
            ),
        )
        assertEquals(2, emitted.size)

        // 3. Open conversation in FOREGROUND suppresses alert; same conversation in BACKGROUND MUST emit
        val runningC = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-notif-c",
            title = "Active Foreground Chat",
            projectSlug = "sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
            stepCount = 2,
        )
        coordinator.conversationSyncStore.upsertSummary(runningC)
        coordinator.chatStore.setActiveCascade("cas-notif-c")
        coordinator.setAppForeground(true)

        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    runningC.copy(
                        status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                        stepCount = 3,
                        pendingInteractionTitle = "npm publish",
                    ),
                ),
            ),
        )
        assertEquals(2, emitted.size, "Actively viewed foreground chat should not fire a redundant alert")

        // Return to IN_PROGRESS, move app to background, then transition to WAITING -> must alert!
        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    runningC.copy(
                        status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
                        stepCount = 4,
                    ),
                ),
            ),
        )
        coordinator.setAppForeground(false)
        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    runningC.copy(
                        status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                        stepCount = 5,
                        pendingInteractionTitle = "npm publish",
                    ),
                ),
            ),
        )
        assertEquals(3, emitted.size, "Backgrounded app must still emit approval alert for active chat")
        assertEquals("cas-notif-c", emitted.last().cascadeId)
        assertTrue(emitted.last().isApproval)

        // 4. Brand-new Desktop conversation arriving already in WAITING must alert
        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = "cas-desktop-new-wait",
                        title = "Desktop PR Merge",
                        projectSlug = "sample-svc",
                        workspaceUri = "file:///Users/dev/sample-svc",
                        status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                        stepCount = 7,
                        pendingInteractionTitle = "gh pr merge 42 --squash",
                    ),
                ),
            ),
        )
        assertEquals(4, emitted.size)
        assertEquals("cas-desktop-new-wait", emitted.last().cascadeId)

        // 5. Manual cancel suppresses completion alert when suppressManualStopNotification is enabled
        val runningD = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-manual-stop-d",
            title = "Manual Stop Run",
            projectSlug = "sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
            stepCount = 2,
        )
        coordinator.conversationSyncStore.upsertSummary(runningD)
        coordinator.cancelActiveTurn("cas-manual-stop-d")
        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    runningD.copy(status = dev.antigravity.shared.model.CortexStepStatus.DONE, stepCount = 3),
                ),
            ),
        )
        assertEquals(4, emitted.size, "Manually cancelled turn must not emit a completion alert")

        collectJob.cancel()
    }

    @Test
    fun customizationsHostResolutionSyncsWithConnectingRotatedUuidAndRetryProbe() = runTest {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val oldUuid = "uuid-dark-ray-old"
            val rotatedUuid = "uuid-bright-sky-new"
            var serverHasOnlineHost = false
            var listInstancesCalls = 0
            val pluginRequestUuids = mutableListOf<String>()

            val engine = io.ktor.client.engine.mock.MockEngine { request ->
                val url = request.url.toString()
                val body = request.body.toByteArray().decodeToString()
                when {
                    url.contains("aicode.clients6.google.com") -> respond(
                        content = ByteArray(0),
                        status = io.ktor.http.HttpStatusCode.OK,
                        headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    url.contains("ApiService/ListInstances") -> {
                        listInstancesCalls += 1
                        val listPayload = if (serverHasOnlineHost) {
                            """[[["$oldUuid",["mbp01a2b3c-dark-ray","2.36.0",true],2,[1740000000,0]],["$rotatedUuid",["mbp01a2b3c-bright-sky","2.36.0",true],1,[1740000010,0]]],5]"""
                        } else {
                            """[[["$oldUuid",["mbp01a2b3c-dark-ray","2.36.0",true],2,[1740000000,0]]],5]"""
                        }
                        respond(
                            content = listPayload,
                            status = io.ktor.http.HttpStatusCode.OK,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    url.contains("ApiService/ProxyCommand") -> {
                        val payload = when {
                            body.contains("GetAllPlugins") -> {
                                if (body.contains(rotatedUuid)) pluginRequestUuids.add(rotatedUuid)
                                if (body.contains(oldUuid)) pluginRequestUuids.add(oldUuid)
                                """{"plugins":[{"name":"github-sync","displayName":"GitHub","description":"Repo tools","path":"/Users/dev/.antigravity/plugins/github-sync","isGlobal":true,"disabled":false}]}"""
                            }
                            body.contains("GetAllCustomAgentConfigs") -> """{"configs":[]}"""
                            body.contains("GetWorkspaceInfos") -> """{"workspaceInfos":[]}"""
                            body.contains("GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                            else -> "{}"
                        }
                        val b64 = okio.ByteString.of(*payload.encodeToByteArray()).base64()
                        respond(
                            content = """["$b64",[["content-type","application/json"]]]""",
                            status = io.ktor.http.HttpStatusCode.OK,
                            headers = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", io.ktor.http.HttpStatusCode.NotFound)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = io.ktor.client.HttpClient(engine),
                    )
                },
            )

            // 1. Initial connect while local Desktop host is offline -> caches DISCONNECTED instance
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$oldUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                resolvedInstanceUuid = oldUuid,
                relayApiKey = "AI" + "zaSyPLUGINSYNC000000000000000000000",
                hostName = "mbp01a2b3c-dark-ray",
                startSummaryStream = false,
            )
            coordinator.connectionStore.selectHostScope(
                dev.antigravity.shared.model.AgentsHostFilterScope.LocalHost(oldUuid, "mbp01a2b3c-dark-ray"),
            )

            val offlineKey = coordinator.connectionState.value.customizationsConnectivityKey("global")
            assertTrue(offlineKey.contains("offline:"), "Offline host key must report offline: $offlineKey")

            // 2. Non-probing refresh while offline reports DISCONNECTED without probing ListInstances
            val callsBeforeNonProbe = listInstancesCalls
            val offlineCatalog = coordinator.refreshCustomizations(workspaceUri = null, probeIfOffline = false)
            assertTrue(offlineCatalog.isEmpty)
            assertEquals(dev.antigravity.shared.model.CustomizationsLoadPhase.DISCONNECTED, coordinator.settingsStore.state.value.customizationsLoadPhase)
            assertEquals(callsBeforeNonProbe, listInstancesCalls)

            // 3. Desktop restarts and comes back online with rotated UUID+suffix (`mbp01a2b3c-bright-sky`):
            //    tapping Retry (`probeIfOffline = true`) probes live ListInstances, resolves rotated same-host-family
            //    instance (matching `isLocalHostOnline`), and loads plugins!
            serverHasOnlineHost = true
            val recoveredCatalog = coordinator.refreshCustomizations(workspaceUri = null, probeIfOffline = true)
            assertTrue(listInstancesCalls > callsBeforeNonProbe, "Retry must probe live ListInstances when cached state is offline")
            assertTrue(coordinator.connectionState.value.isLocalHostOnline(oldUuid, "mbp01a2b3c-dark-ray"))
            assertEquals(dev.antigravity.shared.model.CustomizationsLoadPhase.LOADED, coordinator.settingsStore.state.value.customizationsLoadPhase)
            assertEquals(listOf("GitHub"), recoveredCatalog.plugins.map { it.name })
            assertEquals(listOf(rotatedUuid), pluginRequestUuids)

            val onlineKey = coordinator.connectionState.value.customizationsConnectivityKey("global")
            assertEquals("global|online:$rotatedUuid", onlineKey)
            assertTrue(offlineKey != onlineKey)

            // 4. Connecting state keeps Plugins in LOADING instead of prematurely flashing DISCONNECTED
            val connectingState = coordinator.connectionState.value.copy(
                isConnected = false,
                isConnecting = true,
                availableRelayInstances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = oldUuid,
                        name = "mbp01a2b3c-dark-ray",
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    ),
                ),
            )
            assertTrue(
                connectingState.customizationsConnectivityKey("global").contains("connecting:"),
                "Connecting host must produce a connecting connectivity key",
            )
            coordinator.close()
        }
    }

    @Test
    fun coordinatorEmitsUserTaskDispatchEventsOnSendAndQueueNotOnInit() = runTest {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        var dispatchCount = 0
        val collectJob = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            coordinator.userTaskDispatchEvents.collect { dispatchCount += 1 }
        }

        // 1. Initialization / idle state must not trigger contextual notification prompt
        assertEquals(0, dispatchCount)

        // 2. Blank follow-up enqueue must not trigger prompt
        coordinator.enqueueFollowUpMessage(cascadeId = "cas-1", text = "   ")
        assertEquals(0, dispatchCount)

        // 3. Real queued follow-up triggers contextual prompt
        coordinator.enqueueFollowUpMessage(cascadeId = "cas-1", text = "Run integration checks")
        assertEquals(1, dispatchCount)

        // 4. Explicit sendMessage triggers contextual prompt
        coordinator.sendMessage(
            cascadeId = "cas-1",
            message = "Inspect failing test",
            workspaceUri = "file:///Users/dev/sample-svc",
        )
        assertEquals(2, dispatchCount)

        // 5. Explicit notifyUserTaskDispatched (e.g. automation run / plan review submit) triggers prompt
        coordinator.notifyUserTaskDispatched()
        assertEquals(3, dispatchCount)

        collectJob.cancel()
        coordinator.close()
    }

    @Test
    fun backgroundStepHydrationPromotesWaitingStatusAndProtectsAgainstStaleIdleMerge() = runTest {
        val syncStore = ConversationSyncStore(
            scope = this,
            projectionStorage = InMemoryProjectionStorage(),
        )
        val host = RemoteHostInstance(
            instanceId = "host-local-1",
            hostname = "dev-mac",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/host-local-1",
            isOnline = true,
        )
        val initialSummary = CascadeSummary(
            cascadeId = "cas-auto-reminder",
            title = "Daily water reminder",
            projectSlug = "Recents",
            workspaceUri = "",
            status = CortexStepStatus.UNSPECIFIED,
            stepCount = 4,
            updatedAtEpochMs = 1_700_000_000_000L,
            isCloud = false,
            originInstanceUuid = "host-local-1",
            originHostName = "dev-mac",
            hasResolvedTitle = true,
        )
        syncStore.upsertSummary(initialSummary)

        val preloadedSteps = listOf(
            CascadeStep(
                cascadeId = "cas-auto-reminder",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "/automation remind me at 9pm",
            ),
            CascadeStep(
                cascadeId = "cas-auto-reminder",
                stepIndex = 1,
                type = CortexStepType.GENERIC,
                status = CortexStepStatus.WAITING,
                requestedInteraction = RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.PERMISSION,
                    permission = PermissionInteractionSpec(
                        action = "write_file",
                        target = "/Users/dev/.gemini/config/sidecars/daily-reminder/sidecar.json",
                        actionDescription = "Writing sidecar.json",
                    ),
                ),
            ),
        )

        val changed = syncStore.applyHydratedStepsMetadata(
            host = host,
            cascadeId = "cas-auto-reminder",
            steps = preloadedSteps,
            persist = false,
        )
        assertTrue(changed, "Hydrating preloaded steps with a waiting step must update summary status")
        val afterHydrate = syncStore.state.value.summaries.first { it.cascadeId == "cas-auto-reminder" }
        assertEquals(CortexStepStatus.WAITING, afterHydrate.status)
        assertEquals("Writing sidecar.json", afterHydrate.pendingInteractionTitle)
        assertTrue(afterHydrate.isUnread)

        // A stale remote IDLE summary at equal stepCount & timestamp must NOT clobber the step-confirmed WAITING status.
        syncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    initialSummary.copy(status = CortexStepStatus.UNSPECIFIED, stepCount = 4),
                ),
            ),
        )
        val afterStaleIdle = syncStore.state.value.summaries.first { it.cascadeId == "cas-auto-reminder" }
        assertEquals(CortexStepStatus.WAITING, afterStaleIdle.status)

        // Once the server advances stepCount / transitions to DONE, WAITING clears cleanly.
        syncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    initialSummary.copy(
                        status = CortexStepStatus.DONE,
                        stepCount = 5,
                        updatedAtEpochMs = 1_700_000_005_000L,
                    ),
                ),
            ),
        )
        val afterAdvance = syncStore.state.value.summaries.first { it.cascadeId == "cas-auto-reminder" }
        assertEquals(CortexStepStatus.DONE, afterAdvance.status)
        assertNull(afterAdvance.pendingInteractionTitle)
    }

    private fun WorkspaceAndAutomationState.filterScopeLabelOrDefault(): String =
        displayOptions.filterScopeLabel
}
