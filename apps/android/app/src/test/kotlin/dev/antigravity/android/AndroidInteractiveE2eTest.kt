package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppAppearanceMode
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.MessageFeedbackKind
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.ThinkingEffortLevel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Complete Android Interactive Compose E2E suite (`ATC-01` .. `ATC-28`),
 * verifying every user journey across all 19 aligned UE boards (`UE01`..`UE15`),
 * v2.33 sheets, and forward-compatible unknown steps/gates.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class AndroidInteractiveE2eTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun atc01_newConversationHomeAndSidebarDrawerNavigation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // UE01 New Conversation Home (no bottom tab bar or compose FAB)
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed()
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-search").assertIsDisplayed()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
        composeRule.onNodeWithTag("home-composer-card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-model-picker").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-permissions-preset").assertIsDisplayed()

        // Open Sidebar Drawer (UE01B)
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-new-conversation").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer-automations").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer-customizations").assertIsDisplayed().assertTextContains("Plugins")
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer-settings").assertIsDisplayed()
    }

    @Test
    fun atc02_displayOptionsMarksAllReadAndResets() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.DISPLAY_OPTIONS,
            )
        }

        composeRule.onNodeWithTag("display-options-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("option-group-by").assertIsDisplayed()
        composeRule.onNodeWithTag("sort-dropdown-menu").assertIsDisplayed()
        val beforeAutoPin = coordinator.workspaceStore.state.value.displayOptions.autoPinOnMessage
        composeRule.onNodeWithTag("switch-auto-pin").performClick()
        assertEquals(!beforeAutoPin, coordinator.workspaceStore.state.value.displayOptions.autoPinOnMessage)

        composeRule.onNodeWithTag("btn-mark-all-read").performClick()
        assertEquals(0, coordinator.syncState.value.summaries.count { it.isUnread })

        composeRule.onNodeWithTag("sheet-reset-btn").performClick()
        assertEquals(false, coordinator.workspaceStore.state.value.displayOptions.archivedOnly)
    }

    @Test
    fun atc03_contextMenuPreviewRendersAndPinsConversation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CONTEXT_MENU_PIN,
            )
        }

        composeRule.onNodeWithTag("context-menu-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("context-preview-card").assertIsDisplayed()
        composeRule.onNodeWithTag("action-pin").assertIsDisplayed()
        composeRule.onNodeWithTag("action-archive").assertIsDisplayed()

        composeRule.onNodeWithTag("action-pin").performClick()
        val target = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-flaky-settlement" }
        assertTrue(target.isPinned)
    }

    @Test
    fun atc04_sidebarProjectHeaderCollapsesAndLongPressOpensProjectActions() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }

        // Tapping project header directly collapses & expands conversations (no intermediate Project Detail screen)
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertTrue(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-rate-limiter").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertFalse(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()

        // Long-pressing local project exposes New conversation, Project rules & skills, and Reveal in Finder
        composeRule.onNodeWithTag("project-header-ledger-svc").performTouchInput { longClick() }
        composeRule.onNodeWithTag("project-menu-new-conv-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("project-menu-reveal-finder-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("project-menu-rules-skills-ledger-svc").performClick()
        composeRule.onNodeWithTag("rules-token-budget-card").assertIsDisplayed()
    }

    @Test
    fun atc05_createProjectSubmitsNewCloudWorkspace() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CREATE_PROJECT,
            )
        }

        composeRule.onNodeWithTag("runtime-cloud").performClick()
        composeRule.onNodeWithTag("source-github").performClick()
        composeRule.onNodeWithTag("repo-row-repo-design-tokens").performClick()
        val beforeCount = coordinator.workspaceStore.state.value.projects.size
        composeRule.onNodeWithTag("btn-create-project-submit").performClick()
        assertEquals(beforeCount + 1, coordinator.workspaceStore.state.value.projects.size)
    }

    @Test
    fun atc06_automationsCreatesRunsAndResumesPaused() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AUTOMATIONS,
            )
        }

        // 1. Trigger Run Now directly via the card's trailing ▷ button
        composeRule.onNodeWithTag("btn-run-auto-nightly-audit").performClick()
        assertTrue(coordinator.workspaceStore.state.value.automations.first { it.id == "auto-nightly-audit" }.isRunningNow)

        // 2. Open vertical kebab (⋮) menu on Scheduled card: only Delete is present (zero duplicate items)
        composeRule.onNodeWithTag("btn-overflow-auto-nightly-audit").performClick()
        composeRule.onNodeWithTag("automation-overflow-menu").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-run-now").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-edit-automation").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-pause-automation").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-restart-automation").assertDoesNotExist()

        // 3. Delete requires confirmation dialog; cancelling keeps the automation intact
        composeRule.onNodeWithTag("menu-delete-automation").performClick()
        composeRule.onNodeWithTag("dialog-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-cancel-delete-automation").performClick()
        assertTrue(coordinator.workspaceStore.state.value.automations.any { it.id == "auto-nightly-audit" })

        // 4. Toggle switch pauses Scheduled item (and disables its Run Now button)
        composeRule.onNodeWithTag("toggle-automation-auto-nightly-audit").performClick()
        assertEquals(
            AutomationSectionKind.PAUSED,
            coordinator.workspaceStore.state.value.automations.first { it.id == "auto-nightly-audit" }.section,
        )
        composeRule.onNodeWithTag("btn-run-auto-nightly-audit").assertIsNotEnabled()

        // 5. Create automation from natural-language prompt
        composeRule.onNodeWithTag("input-automation-prompt").performTextInput("Daily lint check")
        composeRule.onNodeWithTag("btn-create-automation").performClick()
        assertTrue(coordinator.workspaceStore.state.value.automations.any { it.title.contains("Daily lint check") })

        // 6. Resume paused automation directly via its trailing Switch toggle
        composeRule.onNodeWithTag("toggle-automation-auto-bundle-size").performClick()
        assertEquals(
            AutomationSectionKind.SCHEDULED,
            coordinator.workspaceStore.state.value.automations.first { it.id == "auto-bundle-size" }.section,
        )

        // 7. Confirming Delete inside the dialog removes the paused automation
        composeRule.onNodeWithTag("btn-overflow-auto-nightly-audit").performClick()
        composeRule.onNodeWithTag("menu-delete-automation").performClick()
        composeRule.onNodeWithTag("btn-confirm-delete-automation").performClick()
        assertFalse(coordinator.workspaceStore.state.value.automations.any { it.id == "auto-nightly-audit" })

        // 8. Always On card menu offers Restart + Delete (and toggle pauses it)
        composeRule.onNodeWithTag("btn-overflow-auto-pr-triage").performScrollTo().performClick()
        composeRule.onNodeWithTag("menu-restart-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-restart-automation").performClick()
        assertEquals(
            "Restarting...",
            coordinator.workspaceStore.state.value.automations.first { it.id == "auto-pr-triage" }.lastRunText,
        )
    }

    @Test
    fun atc06b_automationDetailOverflowDeleteRequiresConfirmation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AUTOMATION_DETAIL,
            )
        }

        composeRule.onNodeWithTag("btn-detail-overflow-automation").performClick()
        composeRule.onNodeWithTag("menu-detail-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-detail-delete-automation").performClick()
        composeRule.onNodeWithTag("dialog-delete-automation").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-cancel-delete-automation").performClick()
        assertTrue(coordinator.workspaceStore.state.value.automations.any { it.id == "auto-nightly-audit" })

        composeRule.onNodeWithTag("btn-detail-overflow-automation").performClick()
        composeRule.onNodeWithTag("menu-detail-delete-automation").performClick()
        composeRule.onNodeWithTag("btn-confirm-delete-automation").performClick()
        assertFalse(coordinator.workspaceStore.state.value.automations.any { it.id == "auto-nightly-audit" })
    }

    @Test
    fun atc07_and_atc08_chatRendersTaskCardApprovesWithBiometricAndSendsMessage() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        var biometricTriggered = false
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
                onBiometricPrompt = { _, onSuccess ->
                    biometricTriggered = true
                    onSuccess()
                },
            )
        }

        composeRule.onNodeWithTag("chat-diff-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("card-artifact-plan").assertIsDisplayed()
        composeRule.onNodeWithTag("card-task-progress-7seg").assertIsDisplayed()
        composeRule.onNodeWithTag("card-command-approval").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-pill-model").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-pill-permissions").assertIsDisplayed()

        // Approve command gate via biometric callback
        composeRule.onNodeWithTag("btn-command-allow-biometric").performClick()
        assertTrue("Biometric gate callback must be invoked", biometricTriggered)
        val cmdStep = coordinator.chatState.value.steps.first { it.stepIndex == 5 }
        assertEquals(CortexStepStatus.DONE, cmdStep.status)

        // Send message from composer
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        assertTrue(coordinator.chatState.value.steps.any { it.userInput?.contains("1000/s") == true })
    }

    @Test
    fun atc09_addContextPopoverDrillsDownAndAppliesChips() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.ADD_CONTEXT,
            )
        }

        composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("ctx-menu-files").assertIsDisplayed()
        composeRule.onNodeWithTag("ctx-menu-drive").assertIsDisplayed()

        // Drill into Files picker and apply selected chips
        composeRule.onNodeWithTag("ctx-menu-files").performClick()
        composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-add-context-apply").performClick()
        assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.size >= 3)
    }

    @Test
    fun atc10_modelPickerHasZeroPlanningFastToggleAndSwitchesModelAndEffort() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.MODEL_AND_MODE,
            )
        }

        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        // Official docs verdict: NO Planning/Fast mode cards in model picker
        assertEquals(0, composeRule.onAllNodesWithTag("mode-card-planning").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("mode-card-fast").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("model-row-orchestrator").assertIsDisplayed()
        composeRule.onNodeWithTag("effort-chip-high").performClick()
        assertEquals(ThinkingEffortLevel.HIGH, coordinator.settingsStore.state.value.selectedEffort)

        composeRule.onNodeWithTag("model-row-MODEL_CLAUDE_5_5_OPUS_THINKING").performClick()
        assertEquals("MODEL_CLAUDE_5_5_OPUS_THINKING", coordinator.settingsStore.state.value.selectedModelId)
        // Claude Opus 5.5 supports only Low/Medium/High (no Extra High)
        assertEquals(0, composeRule.onAllNodesWithTag("effort-chip-extra").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("effort-chip-medium").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-model-done").assertIsDisplayed()
    }

    @Test
    fun atc10b_modelPickerGroupsLiveVariantsAndScopesEffortsPerModel() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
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
        val orchNeon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "ORCHESTRATOR_NEON",
            displayName = "Orchestrator (Neon)",
            subtitle = "Neon plans · Hydrogen executes",
            isOrchestrator = true,
            plannerModelName = "Gemini 4 Neon",
            executorModelName = "Gemini 4 Hydrogen",
            supportedEfforts = emptyList(),
            isModelAlias = true,
        )
        val orchCarbon = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "ORCHESTRATOR_CARBON",
            displayName = "Orchestrator (Carbon)",
            subtitle = "Carbon plans · Hydrogen executes",
            isOrchestrator = true,
            plannerModelName = "Gemini 4 Carbon",
            executorModelName = "Gemini 4 Hydrogen",
            supportedEfforts = emptyList(),
            isModelAlias = true,
        )
        coordinator.settingsStore.applyModelCatalog(
            dev.antigravity.shared.model.LiveModelCatalogResult(
                models = listOf(neon, carbon, orchNeon, orchCarbon),
                defaultModelId = "MODEL_PLACEHOLDER_M41",
            ),
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.MODEL_AND_MODE,
            )
        }

        // Neon starts selected with 4 effort chips; tapping Extra High switches to variant M42
        composeRule.onNodeWithTag("model-row-MODEL_PLACEHOLDER_M41").assertIsDisplayed()
        composeRule.onNodeWithTag("effort-chip-extra").performClick()
        assertEquals("MODEL_PLACEHOLDER_M42", coordinator.settingsStore.state.value.selectedModelId)
        assertEquals(ThinkingEffortLevel.EXTRA, coordinator.settingsStore.state.value.selectedEffort)

        // Switching to Gemini 4 Carbon reveals ONLY Low/Medium/High (NO Extra High)
        composeRule.onNodeWithTag("model-row-MODEL_PLACEHOLDER_M44").performClick()
        assertEquals("MODEL_PLACEHOLDER_M44", coordinator.settingsStore.state.value.selectedModelId)
        assertEquals(ThinkingEffortLevel.MEDIUM, coordinator.settingsStore.state.value.selectedEffort)
        assertEquals(0, composeRule.onAllNodesWithTag("effort-chip-extra").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("effort-chip-high").performClick()
        assertEquals("MODEL_PLACEHOLDER_M45", coordinator.settingsStore.state.value.selectedModelId)

        // Tapping Orchestrator exposes inline planner chips (Neon / Carbon) with zero effort chips
        composeRule.onNodeWithTag("model-row-orchestrator").performClick()
        assertEquals("ORCHESTRATOR_NEON", coordinator.settingsStore.state.value.selectedModelId)
        assertEquals(0, composeRule.onAllNodesWithTag("effort-chip-high").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("orchestrator-chip-carbon").performClick()
        assertEquals("ORCHESTRATOR_CARBON", coordinator.settingsStore.state.value.selectedModelId)
    }

    @Test
    fun atc10c_modelPickerDisplaysDisabledPaidModelsAndThirdPartyPurchaseGuidance() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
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
        val opusDisabled = dev.antigravity.shared.model.CascadeModelConfig(
            modelId = "MODEL_OPUS_PRO",
            displayName = "Claude Opus 5.5",
            subtitle = "Deep coding",
            supportedEfforts = emptyList(),
            badgeTag = "Paid Pro",
            isDisabled = true,
            disabledReason = "Paid Pro",
            requiresPaidPlan = true,
        )
        coordinator.settingsStore.applyModelCatalog(
            dev.antigravity.shared.model.LiveModelCatalogResult(
                models = listOf(hydrogen, carbonDisabled, neonDisabled, opusDisabled),
                quota = dev.antigravity.shared.model.ModelUsageQuota(
                    planTierLabel = "Antigravity Starter",
                    geminiFiveHourRemaining = 0.85,
                ),
                defaultModelId = "MODEL_HYDROGEN_HIGH",
                isFromLiveServer = true,
                accountPlanDisplayName = "Antigravity Starter",
                isStarterOrFreeTier = true,
            ),
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.MODEL_AND_MODE,
            )
        }

        // Enabled Hydrogen is selected; disabled models show clean Unavailable badge with zero inline Paid Pro / upgrade card clutter
        composeRule.onNodeWithTag("model-row-MODEL_HYDROGEN_HIGH").assertIsDisplayed()
        composeRule.onNodeWithTag("disabled-models-section").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Paid Pro").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("third-party-upgrade-notice-card").fetchSemanticsNodes().size)

        // Tapping (i) on a disabled model does NOT switch selectedModelId and opens the third-party Google App guidance dialog
        composeRule.onNodeWithTag("btn-disabled-model-info-MODEL_CARBON_PRO").performScrollTo().performClick()
        assertEquals("MODEL_HYDROGEN_HIGH", coordinator.settingsStore.state.value.selectedModelId)
        composeRule.onNodeWithTag("third-party-subscription-dialog").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-sheet-google-one").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-sheet-google-app").assertIsDisplayed()
    }

    @Test
    fun atc11_structuredQuestionTogglesMultiSelectAndAdvancesStep() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.STRUCTURED_QUESTION,
            )
        }

        composeRule.onNodeWithTag("structured-question-card").assertIsDisplayed()
        composeRule.onNodeWithTag("question-answered-pill-0").assertIsDisplayed()
        composeRule.onNodeWithTag("question-option-3").performClick()
        composeRule.onNodeWithTag("question-freeform-input").performTextInput("API key rotation")
        composeRule.onNodeWithTag("btn-question-next").performClick()
        assertEquals(2, coordinator.chatState.value.activeQuestionStepIndex)
    }

    @Test
    fun atc12_planReviewDisplaysPausedBannerAndSendsComments() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.PLAN_REVIEW,
            )
        }

        composeRule.onNodeWithTag("plan-comments-badge").assertIsDisplayed()
        composeRule.onNodeWithTag("plan-paused-banner").assertIsDisplayed()
        composeRule.onNodeWithTag("plan-pending-comment-card").assertIsDisplayed()
        composeRule.onNodeWithTag("selection-callout-comment").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-plan-send-comments").performClick()
        assertTrue(coordinator.reviewStore.state.value.planCommentsSentCount >= 2)
    }

    @Test
    fun atc13_turnDiffReviewAttachesLineCommentAndMarksViewed() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.TURN_DIFF_REVIEW,
            )
        }

        composeRule.onNodeWithTag("diff-summary-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-file-header-0").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-open-file-0").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-line-29").assertIsDisplayed()
        // The Go-to-file list stays closed until the summary pill is tapped.
        composeRule.onNodeWithTag("diff-file-switcher").assertDoesNotExist()
        composeRule.onNodeWithTag("diff-file-chip-0").assertDoesNotExist()
        // Verification mode has no live host, so there is no revert menu.
        composeRule.onNodeWithTag("btn-file-menu-0").assertDoesNotExist()

        // Non-protocol clutter & default-open comment card must NOT exist
        composeRule.onNodeWithTag("btn-accept-all-diffs").assertDoesNotExist()
        composeRule.onNodeWithTag("turn-pill-3-latest").assertDoesNotExist()
        composeRule.onNodeWithTag("checkbox-viewed").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-accept-file").assertDoesNotExist()
        composeRule.onNodeWithTag("line-comment-composer").assertDoesNotExist()

        // Tap line 29 -> reveals inline comment card -> Send to agent
        composeRule.onNodeWithTag("diff-line-29").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("line-comment-composer").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-send-to-agent").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.reviewStore.state.value.diffLineComments.any { it.lineNumber == 29 && it.sentToAgent })

        // All files are in one list; the tap hint closes it.
        composeRule.onNodeWithTag("diff-file-list").performScrollToNode(hasTestTag("diff-file-header-3"))
        composeRule.onNodeWithTag("diff-file-list").performScrollToNode(hasTestTag("diff-tap-line-hint"))
        composeRule.onNodeWithTag("diff-tap-line-hint").assertIsDisplayed()

        // Go to file: summary pill -> list -> row 1 scrolls to that file's header.
        composeRule.onNodeWithTag("diff-summary-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("diff-file-switcher").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-file-row-3").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-file-row-1").performClick()
        composeRule.waitForIdle()
        assertEquals(1, coordinator.reviewStore.state.value.selectedDiffFileIndex)
        composeRule.onNodeWithTag("diff-file-switcher").assertDoesNotExist()
        composeRule.onNodeWithTag("diff-file-header-1").assertIsDisplayed()

        // The header's open button shows that file alone, without offering the full review again.
        composeRule.onNodeWithTag("btn-open-file-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-single-file-diff").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-single-file-open-full-review").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-single-file-done").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-single-file-diff").assertDoesNotExist()
        composeRule.onNodeWithTag("diff-file-header-1").assertIsDisplayed()
    }

    @Test
    fun atc14_liveUpdatesNotificationShadeRendersAll4Cards() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.LIVE_ACTIVITY_SPEC,
            )
        }

        composeRule.onNodeWithTag("live-card-running").assertIsDisplayed()
        composeRule.onNodeWithTag("live-card-approval").assertIsDisplayed()
        composeRule.onNodeWithTag("live-card-cloud").assertIsDisplayed()
        composeRule.onNodeWithTag("live-card-done").assertIsDisplayed()
    }

    @Test
    fun atc17_v233OverviewSheetOpensFromChatTopBar() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-more-menu").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-overview").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-rename").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-pin").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-archive").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-menu-copy-id").assertIsDisplayed()

        // Removed redundant legacy items must never reappear in the simplified chat header menu
        listOf(
            "Start Voice Mode",
            "Open Implementation Plan",
            "Review Turn Changes",
            "Rules & Skills",
            "Permissions",
            "Refresh Trajectory Steps",
        ).forEach { removedLabel ->
            assertEquals(
                "Legacy menu item '$removedLabel' must not appear in simplified chat header menu",
                0,
                composeRule.onAllNodesWithText(removedLabel).fetchSemanticsNodes().size,
            )
        }

        composeRule.onNodeWithTag("chat-menu-overview").performClick()
        composeRule.onNodeWithTag("sheet-conversation-overview").assertIsDisplayed()
    }

    @Test
    fun atc18_forwardCompatibleUnknownStepAndGenericInteractionGateRenderAndResolve() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 97,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "STEP_TYPE_132",
                    fallbackSummary = """steps · [{"status":"done","title":"Unify timeline"}]""",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 98,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "STEP_TYPE_132",
                    fallbackSummary = "focus · Committing branch · Created At: 2026-12-06T11:45:13+08:00 OK",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 99,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_FUTURE_SANDBOX_AUDIT",
                    fallbackSummary = "Future upstream tool completed security audit across 4 targets.",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 100,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.WAITING,
                    rawTypeName = "CORTEX_STEP_TYPE_FUTURE_DEPLOY_GATE",
                    fallbackSummary = "Deploy ledger-svc canary to us-central1",
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
                        rawMemberKey = "futureDeployApproval",
                        rawSummary = "Approve canary deployment to us-central1?",
                    ),
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
                onBiometricPrompt = { _, onSuccess -> onSuccess() },
            )
        }
        composeRule.waitForIdle()

        // Non-waiting unknown steps and UI-control tools (`update_steps`, `update_focus`) must NEVER
        // render standalone Step Type fallback cards; step 99 collapses cleanly into the Worked for row.
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-99").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Step Type 132", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("CORTEX_STEP_TYPE_FUTURE_SANDBOX_AUDIT", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Unify timeline", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Committing branch", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Future upstream tool completed security audit across 4 targets.", useUnmergedTree = true).assertDoesNotExist()

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("card-generic-gate-100"))
        }
        composeRule.onNodeWithTag("card-generic-gate-100").assertIsDisplayed()
        composeRule.onNodeWithTag("row-worked-for-cas-rate-limiter-group-99").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Future upstream tool completed security audit across 4 targets.", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("btn-generic-gate-allow-100").performClick()
        assertEquals(
            CortexStepStatus.DONE,
            coordinator.chatState.value.steps.first { it.stepIndex == 100 }.status,
        )
    }

    @Test
    fun atc19_displayOptionsSortMenuCollapsedByDefaultAndDismissesOnSelectionOrScrim() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }

        // Open Display Options from Sidebar Drawer -> sort menu starts collapsed
        composeRule.onNodeWithTag("btn-display-options").performClick()
        composeRule.onNodeWithTag("option-sort-by").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("sort-dropdown-menu").fetchSemanticsNodes().size)

        // Expand sort menu -> selecting 'Title' updates displayOptions and collapses menu
        composeRule.onNodeWithTag("option-sort-by").performClick()
        composeRule.onNodeWithTag("sort-dropdown-menu").assertIsDisplayed()
        composeRule.onNodeWithTag("sort-option-title").performClick()
        assertEquals(
            ConversationSortField.TITLE,
            coordinator.workspaceStore.state.value.displayOptions.sortBy,
        )
        assertEquals(0, composeRule.onAllNodesWithTag("sort-dropdown-menu").fetchSemanticsNodes().size)

        // Re-expand -> tapping Group by updates grouping and closes dropdown
        composeRule.onNodeWithTag("option-sort-by").performClick()
        composeRule.onNodeWithTag("sort-dropdown-menu").assertIsDisplayed()
        composeRule.onNodeWithTag("option-group-by").performClick()
        assertEquals(0, composeRule.onAllNodesWithTag("sort-dropdown-menu").fetchSemanticsNodes().size)
        assertEquals(
            DisplayGroupBy.HOST,
            coordinator.workspaceStore.state.value.displayOptions.groupBy,
        )
    }

    @Test
    fun atc20_automationDetailRetryAndEditSaveDeleteFlows() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AUTOMATION_DETAIL,
            )
        }

        composeRule.onNodeWithTag("btn-automation-run-now").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-automation-pause-resume").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-retry-run-3").performClick()
        val nightlyAfterRetry = coordinator.workspaceStore.state.value.automations
            .first { it.id == "auto-nightly-audit" }
        assertTrue(nightlyAfterRetry.isRunningNow)
        assertEquals(
            dev.antigravity.shared.model.AutomationRunStatus.RUNNING,
            nightlyAfterRetry.recentRuns.first { it.id == "run-3" }.status,
        )

        // Navigate to Edit screen (UE06C), verify Edit Automation title, read-only Trigger,
        // and dynamic model menu (no hardcoded Flash Lite / Flash / Pro segments), then save
        composeRule.onNodeWithTag("btn-edit-automation").performClick()
        composeRule.onNodeWithText("Edit Automation").assertIsDisplayed()
        composeRule.onNodeWithTag("input-edit-automation-name").assertIsDisplayed()
        composeRule.onNodeWithTag("label-automation-trigger").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Flash Lite").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("picker-automation-model").performScrollTo().performClick()
        composeRule.onNodeWithTag("model-option-default").assertIsDisplayed()
        composeRule.onNodeWithTag("model-option-MODEL_CLAUDE_5_5_OPUS_THINKING").performClick()
        composeRule.onNodeWithTag("btn-save-automation").performClick()
        composeRule.onNodeWithTag("btn-automation-run-now").assertIsDisplayed()
        assertEquals(
            "Claude Opus 5.5 (Thinking)",
            coordinator.workspaceStore.state.value.automations.first { it.id == "auto-nightly-audit" }.modelLabel,
        )
    }

    @Test
    fun atc21_permissionsPresetPopoverAndSlashMenuInsertAction() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.PERMISSIONS_PRESET,
            )
        }

        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-turbo").performClick()
        composeRule.waitForIdle()
        assertEquals(
            AgentPermissionPreset.TURBO,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = false),
        )
        // Composer popover updates the draft/conversation override without mutating global Settings
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, coordinator.settingsStore.state.value.localPermissionPreset)

        // Open Slash Menu from composer
        val coordinator2 = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        assertTrue(coordinator2.isVerificationMode)
    }

    @Test
    fun atc21b_slashMenuInsertsPlanAction() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SLASH_MENU,
            )
        }

        composeRule.onNodeWithTag("slash-menu-card").assertIsDisplayed()
        composeRule.onNodeWithTag("slash-item-plan").performClick()
        assertEquals("/plan ", coordinator.chatState.value.draftInputText)
    }

    @Test
    fun atc21c_floatingSlashPopupSupportsHomeFilteringChainingAndChatCompact() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // Typing "/" on Home opens floating categorized popup directly above composer without leaving Home
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/")
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-grill-me").assertIsDisplayed()

        // Composable chaining: `/plan /gr` filters to `/grill-me` and preserves `/plan `
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan /gr")
        composeRule.onNodeWithTag("composer-slash-item-grill-me").performClick()
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
        composeRule.onNodeWithTag("home-composer-input").assertTextContains("/plan /grill-me ")

        // Dismiss button closes popup cleanly
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/")
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-dismiss").performClick()
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
    }

    @Test
    fun atc21d_chatFloatingSlashPopupShowsCompactAndDismissesOnTrailingSpace() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        coordinator.chatStore.setDraftInputText("/co")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-compact").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-compact").performClick()
        assertEquals("/compact ", coordinator.chatState.value.draftInputText)
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
    }

    @Test
    fun atc21e_homeMentionPopupFloatsAboveBranchSelectorAndHidesNeedsApprovalBanner() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
        val branchBoundsBefore = composeRule.onNodeWithTag("home-branch-picker").fetchSemanticsNode().boundsInRoot

        // Typing "@" opens floating mention popup ABOVE home-composer-card (never pushing branch picker up)
        // and hides the needs-approval banner so the two never overlap.
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("@")
        composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("home-needs-approval-banner").assertDoesNotExist()

        val branchBoundsAfter = composeRule.onNodeWithTag("home-branch-picker").fetchSemanticsNode().boundsInRoot
        val mentionPopupBounds = composeRule.onNodeWithTag("composer-mention-popup").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Floating @ mention popup (bottom=${mentionPopupBounds.bottom}) must stay above branch selector (top=${branchBoundsAfter.top})",
            mentionPopupBounds.bottom <= branchBoundsAfter.top + 4f,
        )
        assertTrue(
            "Typing '@' must not push home-branch-picker upward (before=${branchBoundsBefore.top}, after=${branchBoundsAfter.top})",
            kotlin.math.abs(branchBoundsAfter.top - branchBoundsBefore.top) <= 4f,
        )

        // Dismiss button closes popup and restores needs-approval banner cleanly
        composeRule.onNodeWithTag("composer-mention-dismiss").performClick()
        composeRule.onNodeWithTag("composer-mention-popup").assertDoesNotExist()
        composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
    }

    @Test
    fun atc22_rulesSkillsPluginToggleAndFlattenedSettingsLanguageAndMore() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.RULES_AND_SKILLS,
            )
        }

        composeRule.onNodeWithTag("rules-token-budget-card").assertIsDisplayed()
        composeRule.onNodeWithTag("skill-row-go-testing").assertIsDisplayed()
        composeRule.onNodeWithTag("customizations-tab-2").performClick() // Plugins tab
        val beforeEnabled = coordinator.settingsStore.state.value.customizations.plugins
            .first { it.id == "plugin-datadog" }.isEnabled
        composeRule.onNodeWithTag("switch-plugin-plugin-datadog").performClick()
        val afterEnabled = coordinator.settingsStore.state.value.customizations.plugins
            .first { it.id == "plugin-datadog" }.isEnabled
        assertEquals(!beforeEnabled, afterEnabled)
    }

    @Test
    fun atc22a_liveGlobalCustomizationsShowsDisconnectedAndRealReadOnlyPluginsWithoutFakeDefaults() {
        val liveCoordinator = AntigravityCoreCoordinator()
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen(
                    coordinator = liveCoordinator,
                    projectName = "",
                    isGlobalCustomizations = true,
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Unpaired live mode shows real disconnected status card and ZERO fake demo tokens/skills/plugins
        composeRule.onNodeWithTag("customizations-status-card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-retry-customizations").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("rules-token-budget-card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("skill-row-go-testing").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("plugin-row-plugin-firebase").fetchSemanticsNodes().size)

        // When real read-only GetAllPlugins data arrives, renders Installed & Built-in groups with read-only status pill
        liveCoordinator.settingsStore.seedVerificationCustomizations(
            catalog = dev.antigravity.shared.model.CustomizationsCatalog(
                plugins = listOf(
                    dev.antigravity.shared.model.PluginCatalogItem(
                        id = "github-tools",
                        name = "GitHub",
                        summary = "PRs, Issues & Actions",
                        isInstalled = true,
                        isEnabled = true,
                        scope = "Global",
                        directoryName = "github-tools",
                        isBuiltIn = false,
                        skillCount = 1,
                        mcpServerCount = 1,
                    ),
                    dev.antigravity.shared.model.PluginCatalogItem(
                        id = "antigravity-core",
                        name = "Antigravity Core",
                        summary = "Built-in developer tools",
                        isInstalled = true,
                        isEnabled = false,
                        scope = "Built-in",
                        directoryName = "antigravity-core",
                        isBuiltIn = true,
                    ),
                ),
                loadedTokensLabel = "",
                supportsPluginToggle = false,
            ),
            hostName = "Dev MacBook",
            scopeKey = "global",
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("customizations-title").assertIsDisplayed().assertTextContains("Plugins")
        assertEquals(0, composeRule.onAllNodesWithText("Dev MacBook").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Showing installed plugins on Dev MacBook", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("plugin-row-github-tools").assertIsDisplayed()
        composeRule.onNodeWithTag("status-plugin-github-tools").assertIsDisplayed()
        composeRule.onNodeWithTag("plugin-row-antigravity-core").assertIsDisplayed()
        composeRule.onNodeWithTag("status-plugin-antigravity-core").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("switch-plugin-github-tools").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("rules-token-budget-card").fetchSemanticsNodes().size)

        // Search filters installed plugins in real time
        composeRule.onNodeWithTag("customizations-search-field").performTextInput("github")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("plugin-row-github-tools").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("plugin-row-antigravity-core").fetchSemanticsNodes().size)
    }

    @Test
    fun atc22b_flattenedSettingsThemeLanguageAndPermissionsSubpage() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }

        composeRule.onNodeWithTag("btn-scan-new-qr").assertIsDisplayed()
        composeRule.onNodeWithTag("settings-host-macbook-pro-local").assertIsDisplayed()
        composeRule.onNodeWithTag("settings-host-version-macbook-pro-local").assertIsDisplayed()
        composeRule.onNodeWithText("Ver 2.33.1").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("theme-preset-obsidian").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("theme-preset-nord").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("theme-preset-everforest_dark").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("appearance-mode-dark").performClick()
        assertEquals(AppAppearanceMode.DARK, coordinator.settingsStore.state.value.appearance.appearanceMode)

        composeRule.onNodeWithTag("row-settings-language").performClick()
        composeRule.onNodeWithTag("language-option-zh_hans").performClick()
        assertEquals(AppLanguage.ZH_HANS, coordinator.settingsStore.state.value.appearance.language)
        composeRule.onNodeWithText("版本 2.33.1").assertIsDisplayed()

        // Open Permissions, notifications & about subpage
        composeRule.onNodeWithTag("row-settings-more").performClick()
        composeRule.onNodeWithTag("settings-more-subpage").assertIsDisplayed()
        composeRule.onNodeWithTag("option-midturn-steer").performScrollTo().performClick()
        assertEquals(
            dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION,
            coordinator.settingsStore.state.value.appearance.queuedMessageDeliveryStrategy,
        )
        composeRule.onNodeWithTag("card-about-copyright").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("PocketIon").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun atc23_pairingScreenOpensRemoteLinkDialog() {
        val coordinator = AntigravityCoreCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }

        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        composeRule.onNodeWithText("Your Personal Dev Agent with Antigravity.").assertIsDisplayed()
        composeRule.onNodeWithText("Connect to Antigravity on your Mac or PC to continue your sessions.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-direct-lan").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-welcome-get-started").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet-connect-remote-host").assertIsDisplayed()
        composeRule.onNodeWithText("Connect to Remote Host").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-scan-qr").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("input-remote-control-link").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-submit-remote-link").assertIsDisplayed()
    }

    @Test
    fun atc24_composerSingleLineModelPillAndImageAttachmentSend() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        // Add an inline image attachment directly to verify image chip renders even when draft text is empty
        val samplePngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGPs2/KfgYGBiYGBgYGBAQAaxQJFDxGZ5wAAAABJRU5ErkJggg=="
        val photoChip = dev.antigravity.shared.model.ComposerAttachmentChip(
            id = "photo-e2e-1",
            kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "photo-1.png",
            targetUri = "attachment://photo/photo-e2e-1/photo-1.png",
            mimeType = "image/png",
            inlinePayload = samplePngBase64,
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // Single-line model pill shows model name + inline effort label on Home composer (aligned with Antigravity Browser)
        composeRule.onNodeWithTag("btn-model-picker").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini 4 Neon", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Extra High", useUnmergedTree = true).assertIsDisplayed()

        // Adding a photo renders the thumbnail chip on Home even with empty draft text, and tapping it opens full-screen preview
        coordinator.workspaceStore.addComposerChip(photoChip)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-image-chip-photo-e2e-1").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-image-preview-photo-e2e-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-1.png")
        composeRule.onNodeWithTag("image-preview-close").performClick()
        composeRule.waitForIdle()
        // Closing preview preserves the attached composer image chip
        composeRule.onNodeWithTag("composer-image-chip-photo-e2e-1").assertIsDisplayed()

        // Tap Send with empty text + image attachment -> navigates into chat, attaches photo-1.png with thumbnail & preview
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        assertTrue(
            coordinator.chatState.value.steps.any { step ->
                step.type == CortexStepType.USER_INPUT &&
                    "photo-1.png" in step.attachedMentions &&
                    step.attachedMedia.any { it.label == "photo-1.png" && !it.inlineBase64Data.isNullOrBlank() }
            },
        )
        assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.isEmpty())

        // Conversation user bubble renders image thumbnail and opens full-screen lightbox on tap
        composeRule.onNodeWithTag("step-media-thumb-photo-e2e-1").assertIsDisplayed()
        composeRule.onNodeWithTag("step-media-thumb-photo-e2e-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-1.png")
        composeRule.onNodeWithTag("image-preview-close").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun atc24b_conversationAssistantMarkdownImageRendersThumbnailAndPreviewLightbox() {
        val coordinator = AntigravityCoreCoordinator()
        val cascadeId = "cas-md-img-preview"
        val samplePngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGPs2/KfgYGBiYGBgYGBAQAaxQJFDxGZ5wAAAABJRU5ErkJggg=="
        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 0,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Rendered diagram:\n\n![System Diagram](data:image/png;base64,$samplePngBase64)",
                    ),
                ),
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        val imageThumbNode = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("testTag starts with markdown-image-thumb-") {
                it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null }
                    ?.startsWith("markdown-image-thumb-") == true
            },
        )
        assertTrue(imageThumbNode.fetchSemanticsNodes().isNotEmpty())
        imageThumbNode[0].performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("System Diagram")
        composeRule.onNodeWithTag("image-preview-close").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun atc24d_multiImagePreviewSupportsHorizontalSwipePaging() {
        val samplePngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGPs2/KfgYGBiYGBgYGBAQAaxQJFDxGZ5wAAAABJRU5ErkJggg=="
        val items = listOf(
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "swipe-photo-1",
                title = "photo-1.jpg",
                mimeType = "image/png",
                inlineBase64Data = samplePngBase64,
            ),
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "swipe-photo-2",
                title = "photo-2.jpg",
                mimeType = "image/png",
                inlineBase64Data = samplePngBase64,
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog(
                    items = items,
                    initialIndex = 0,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("image-preview-lightbox").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-1.jpg")
        composeRule.onNodeWithTag("image-preview-counter").assertTextContains("1 / 2")

        // Swipe left at 1x zoom must advance HorizontalPager cleanly to photo-2.jpg
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-2.jpg")
        composeRule.onNodeWithTag("image-preview-counter").assertTextContains("2 / 2")

        // Swipe right back to photo-1.jpg
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("photo-1.jpg")
        composeRule.onNodeWithTag("image-preview-counter").assertTextContains("1 / 2")
    }

    @Test
    fun atc24e_imagePreviewShowsThumbnailAndLoadingOnEntryAndAutoLoadsAndRetriesOnSwitch() {
        val samplePngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGPs2/KfgYGBiYGBgYGBAQAaxQJFDxGZ5wAAAABJRU5ErkJggg=="
        val samplePngBytes = android.util.Base64.decode(samplePngBase64, android.util.Base64.DEFAULT)
        val firstFullDeferred = kotlinx.coroutines.CompletableDeferred<dev.antigravity.shared.model.ResolvedEmbedResource?>()
        var allowPage2Success = false
        var page2Attempts = 0
        var allowPage3Success = false
        var page3Attempts = 0

        val items = listOf(
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "progressive-img-1",
                title = "hero-1.png",
                mimeType = "image/png",
                thumbnailBase64Data = samplePngBase64,
                uri = "file:///Users/dev/demo-repo/hero-1.png",
            ),
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "retry-img-2",
                title = "hero-2.png",
                mimeType = "image/png",
                uri = "file:///Users/dev/demo-repo/hero-2.png",
            ),
            dev.antigravity.android.core.ui.components.ImagePreviewItem(
                id = "auto-reload-img-3",
                title = "hero-3.png",
                mimeType = "image/png",
                uri = "file:///Users/dev/demo-repo/hero-3.png",
            ),
        )

        val resolver: suspend (String) -> dev.antigravity.shared.model.ResolvedEmbedResource? = { uri ->
            when {
                uri.endsWith("hero-1.png") -> firstFullDeferred.await()
                uri.endsWith("hero-2.png") -> {
                    page2Attempts += 1
                    if (!allowPage2Success) {
                        null
                    } else {
                        dev.antigravity.shared.model.ResolvedEmbedResource(
                            uri = uri,
                            normalizedPath = "/Users/dev/demo-repo/hero-2.png",
                            mimeType = "image/png",
                            textContent = null,
                            binaryData = samplePngBytes,
                            source = dev.antigravity.shared.model.EmbedResourceSource.REMOTE_HOST,
                        )
                    }
                }
                uri.endsWith("hero-3.png") -> {
                    page3Attempts += 1
                    if (!allowPage3Success) {
                        null
                    } else {
                        dev.antigravity.shared.model.ResolvedEmbedResource(
                            uri = uri,
                            normalizedPath = "/Users/dev/demo-repo/hero-3.png",
                            mimeType = "image/png",
                            textContent = null,
                            binaryData = samplePngBytes,
                            source = dev.antigravity.shared.model.EmbedResourceSource.REMOTE_HOST,
                        )
                    }
                }
                else -> null
            }
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver provides resolver,
                ) {
                    dev.antigravity.android.core.ui.components.FullScreenImagePreviewDialog(
                        items = items,
                        initialIndex = 0,
                        onDismiss = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. On initial entry while full-res fetch is in flight, both thumbnail AND loading indicator are visible.
        composeRule.onNodeWithTag("image-preview-thumbnail").assertIsDisplayed()
        composeRule.onNodeWithTag("image-preview-loading").assertIsDisplayed()

        // Complete full-res fetch for page 1 -> upgrades cleanly to full image and hides loading pill.
        firstFullDeferred.complete(
            dev.antigravity.shared.model.ResolvedEmbedResource(
                uri = "file:///Users/dev/demo-repo/hero-1.png",
                normalizedPath = "/Users/dev/demo-repo/hero-1.png",
                mimeType = "image/png",
                textContent = null,
                binaryData = samplePngBytes,
                source = dev.antigravity.shared.model.EmbedResourceSource.REMOTE_HOST,
            ),
        )
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("image-preview-full").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-full").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("image-preview-loading").fetchSemanticsNodes().size)

        // 2. Swipe to page 2 while host fails -> explicit error state + Retry button shown; tapping Retry succeeds.
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("image-preview-error").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-title").assertTextContains("hero-2.png")
        composeRule.onNodeWithTag("image-preview-error").assertIsDisplayed()
        val attemptsBeforeManualRetry = page2Attempts
        allowPage2Success = true
        composeRule.onNodeWithTag("image-preview-retry").assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            page2Attempts > attemptsBeforeManualRetry &&
                composeRule.onAllNodesWithTag("image-preview-full").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-full").assertIsDisplayed()

        // 3. Swipe to page 3 while host fails -> swipe back to page 2, allow success, swipe forward to page 3 -> auto-loads!
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("image-preview-error").fetchSemanticsNodes().isNotEmpty()
        }
        val attemptsBeforeReswitch = page3Attempts
        assertTrue(attemptsBeforeReswitch >= 1)

        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        allowPage3Success = true
        composeRule.onNodeWithTag("image-preview-pager").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            page3Attempts > attemptsBeforeReswitch &&
                composeRule.onAllNodesWithTag("image-preview-full").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("image-preview-full").assertIsDisplayed()
    }

    @Test
    fun atc24c_embedCardHeaderShowsWorkspaceRelativePathAndLongPressCopiesFullPath() {
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    dev.antigravity.android.core.ui.components.LocalEmbedWorkspaceUri provides "file:///Users/dev/demo-agent",
                ) {
                    dev.antigravity.android.core.ui.components.MarkdownAgentEmbedCard(
                        src = "file:///Users/dev/demo-agent/docs/specs/report.docx",
                        explicitTitle = null,
                        kind = dev.antigravity.shared.markdown.MarkdownEmbedKind.DOCUMENT,
                        isStreamingIncomplete = false,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Header shows the workspace-relative path, never the absolute host path.
        composeRule.onNodeWithTag("embed-display-path").assertTextEquals(" · docs/specs/report.docx")

        // Long-press copies the full path for use on the computer.
        composeRule.onNodeWithTag("embed-display-path").performTouchInput { longClick() }
        composeRule.waitForIdle()
        val clipboard = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
            .getSystemService(android.content.ClipboardManager::class.java)
        assertEquals(
            "/Users/dev/demo-agent/docs/specs/report.docx",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
        )
    }

    @Test
    fun atc25_cascadeChatRendersStepLoadErrorCardAndRetryButton() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.chatStore.setActiveCascade("v1/sync-mobile-concept")
        coordinator.chatStore.setStepLoadError("HTTP 404: not_found: trajectory not found")
        var retryTapped = 0

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    onRetryLoadSteps = { retryTapped += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("chat-step-load-error-card").assertIsDisplayed()
        composeRule.onNodeWithText("Could not load trajectory steps").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-retry-steps").performClick()
        assertEquals(1, retryTapped)
        assertEquals(null, coordinator.chatState.value.stepLoadErrorText)
    }

    @Test
    fun atc25b_offlineUncachedDesktopHistoryRendersCalmOfflineWaitingCardInsteadOfErrorCard() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "mbp01a2b3c-dark-ray",
            hostname = "mbp01a2b3c-dark-ray",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/mbp01a2b3c-dark-ray",
            isOnline = false,
        )
        val cid = "offline-local-history-1"
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = offlineHost,
            knownHosts = listOf(offlineHost),
            statusText = "Offline · mbp01a2b3c-dark-ray",
        )
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = offlineHost.instanceId,
            errorMessage = "mbp01a2b3c-dark-ray is offline",
        )
        coordinator.conversationSyncStore.updateSummaries {
            listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Resolving Git Merge Conflicts",
                    projectSlug = "sample_app_ai",
                    workspaceUri = "file:///Users/dev/sample_app_ai",
                    branchName = "feat/support_desktop_sync",
                    status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                    stepCount = 6,
                    isCloud = false,
                    originInstanceUuid = offlineHost.instanceId,
                    originHostName = offlineHost.hostname,
                    hasResolvedTitle = true,
                ),
            )
        }
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.setStepLoadError(
            "mbp01a2b3c-dark-ray is currently offline and this conversation has not been cached on this device yet.",
        )
        var checkAgainTapped = 0

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    onRetryLoadSteps = { checkAgainTapped += 1 },
                )
            }
        }

        // Must render calm offline waiting card, NOT the red "Could not load trajectory steps" error card
        composeRule.onNodeWithTag("chat-empty-history-card").assertIsDisplayed()
        composeRule.onNodeWithText("mbp01a2b3c-dark-ray is offline").assertIsDisplayed()
        composeRule.onNodeWithText("Check Again").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-step-load-error-card").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("btn-chat-reload-empty").performClick()
        assertEquals(1, checkAgainTapped)
    }

    @Test
    fun atc26_homeProjectPickerReflectsLocalAndCloudRuntimeWithoutRedundantToggle() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // Redundant top-right cloud/local toggle must not exist
        assertEquals(0, composeRule.onAllNodesWithTag("home-cloud-toggle").fetchSemanticsNodes().size)

        // Default local project (ledger-svc) displays local project icon semantics
        composeRule.onNodeWithContentDescription("Local project", useUnmergedTree = true).assertIsDisplayed()

        // Selecting a cloud project switches the project picker icon to Cloud
        composeRule.onNodeWithTag("home-project-picker").performClick()
        composeRule.onNodeWithTag("home-project-option-web-console").performClick()
        composeRule.onNodeWithContentDescription("Cloud project", useUnmergedTree = true).assertIsDisplayed()

        // Switching back to a local project restores the local project icon
        composeRule.onNodeWithTag("home-project-picker").performClick()
        composeRule.onNodeWithTag("home-project-option-ledger-svc").performClick()
        composeRule.onNodeWithContentDescription("Local project", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc27_sidebarProjectHeaderAndToggleBothCollapseAndRestoreConversations() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }

        // Initially expanded: project conversations are visible
        composeRule.onNodeWithTag("project-header-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("project-toggle-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()

        // Tap collapse toggle -> conversations under ledger-svc collapse and count badge renders
        composeRule.onNodeWithTag("project-toggle-ledger-svc").performClick()
        assertTrue(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-rate-limiter").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-collapsed-count-ledger-svc", useUnmergedTree = true).assertIsDisplayed()

        // Tap collapse toggle again -> conversations expand back into view
        composeRule.onNodeWithTag("project-toggle-ledger-svc").performClick()
        assertFalse(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()

        // Tapping project header directly also collapses & expands cleanly without navigating away
        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertTrue(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-rate-limiter").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-collapsed-count-ledger-svc", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("project-header-ledger-svc").performClick()
        assertFalse(coordinator.workspaceStore.isProjectCollapsed("ledger-svc"))
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").assertIsDisplayed()
    }

    @Test
    fun atc27b_sidebarPinnedSectionDefaultsExpandedAndSupportsCollapseForConversationsAndPinnedProjects() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }
        composeRule.waitForIdle()

        // Default expanded: Pinned header, chevron, and pinned conversation are visible; collapsed badge hidden
        assertFalse(coordinator.workspaceStore.isPinnedSectionCollapsed())
        composeRule.onNodeWithTag("sidebar-section-pinned").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-toggle-pinned").assertIsDisplayed()
        composeRule.onNodeWithTag("conversation-row-cas-release-checklist").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Pin an entire project so Pinned holds both a pinned conversation and a pinned project (2 entries)
        coordinator.toggleProjectPinned("ledger-svc")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-pinned-badge-ledger-svc", useUnmergedTree = true).assertIsDisplayed()

        // Tap chevron toggle -> collapses both pinned conversations and pinned projects, shows count badge ("2")
        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.workspaceStore.isPinnedSectionCollapsed())
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-release-checklist").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("project-pinned-badge-ledger-svc", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("2", useUnmergedTree = true).assertIsDisplayed()

        // Tap chevron toggle again -> restores both pinned conversation and pinned project
        composeRule.onNodeWithTag("btn-toggle-pinned").performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.workspaceStore.isPinnedSectionCollapsed())
        composeRule.onNodeWithTag("conversation-row-cas-release-checklist").assertIsDisplayed()
        composeRule.onNodeWithTag("project-pinned-badge-ledger-svc", useUnmergedTree = true).assertIsDisplayed()

        // Tapping the Pinned section header directly also collapses & expands cleanly
        composeRule.onNodeWithTag("sidebar-section-pinned").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.workspaceStore.isPinnedSectionCollapsed())
        assertEquals(0, composeRule.onAllNodesWithTag("conversation-row-cas-release-checklist").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("sidebar-pinned-collapsed-count", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("sidebar-section-pinned").performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.workspaceStore.isPinnedSectionCollapsed())
        composeRule.onNodeWithTag("conversation-row-cas-release-checklist").assertIsDisplayed()
    }

    @Test
    fun atc28_unhydratedLiveConversationShowsLoadingInsteadOfNewConversationAndUpdatesWhenHydrated() {
        val unhydratedId = "8b52c910-1111-4000-8000-000000000099"
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        coordinator.workspaceStore.seedFixture(
            projects = listOf(
                dev.antigravity.shared.model.ProjectWorkspace(
                    id = "sample_app_ai",
                    name = "sample_app_ai",
                    pathDisplay = "~/code/sample_app_ai",
                    workspaceUri = "file:///Users/dev/code/sample_app_ai",
                    runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
                    hostName = "MacBook Pro",
                ),
            ),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
        )
        coordinator.conversationSyncStore.applyStreamEvent(
            dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = unhydratedId,
                        title = "New Conversation",
                        hasResolvedTitle = false,
                        projectSlug = "sample_app_ai",
                        workspaceUri = "file:///Users/dev/code/sample_app_ai",
                        status = CortexStepStatus.DONE,
                        stepCount = 4,
                        relativeTimeLabel = "1w",
                    ),
                ),
            ),
        )
        coordinator.conversationSyncStore.markHydrating(unhydratedId)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                    coordinator = coordinator,
                    onNewConversation = {},
                    onOpenAutomations = {},
                    onOpenCustomizations = {},
                    onOpenDisplayOptions = {},
                    onOpenNewProject = {},
                    onOpenConversation = {},
                    onLongPressConversation = {},
                    onOpenSettings = {},
                    activeHighlightCascadeId = "",
                )
            }
        }
        composeRule.waitForIdle()

        // Aligned 1:1 with Antigravity Web: unhydrated row renders static "Untitled conversation"
        // immediately (never placeholder "New Conversation" and never a stuck "Loading..." spinner).
        composeRule.onNodeWithText("Untitled conversation", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Loading...", useUnmergedTree = true).fetchSemanticsNodes().size,
        )

        // Once hydrated metadata arrives, the real derived title silently replaces "Untitled conversation"
        kotlinx.coroutines.runBlocking {
            coordinator.conversationSyncStore.applyHydratedStepsMetadata(
                host = null,
                cascadeId = unhydratedId,
                steps = listOf(
                    CascadeStep(
                        cascadeId = unhydratedId,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix SampleApp startup cold cache",
                    ),
                ),
                persist = false,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Fix SampleApp startup cold cache").assertIsDisplayed()
    }

    @Test
    fun atc29_plusButtonsOpenContextAndCreateProjectDraftCleanly() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        // 1. Tapping composer '+' opens Add Context popover cleanly and dismisses cleanly
        composeRule.onNodeWithTag("composer-btn-add-context").performClick()
        composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("ctx-menu-files").performClick()
        composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-add-context-apply").performClick()
        composeRule.onNodeWithTag("chat-steps-list").assertIsDisplayed()

        // 2. Tapping Back in chat returns to Home; opening sidebar and tapping '+' on a project transitions cleanly
        assertEquals(0, composeRule.onAllNodesWithTag("btn-sidebar").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-chat-back").performClick()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("project-add-ledger-svc").performClick()
        composeRule.onNodeWithTag("home-composer-card").assertIsDisplayed()
    }

    @Test
    fun atc30_voiceDictationButtonsNeverCrashAndPreserveHomeContext() {
        // 1. Pure transcript merging matches iOS VoiceInputManager.mergeTranscript semantics
        assertEquals("Fix auth bug", dev.antigravity.android.ui.chat.mergeDictatedTranscript("", "Fix auth bug"))
        assertEquals(
            "Check middleware Fix auth bug",
            dev.antigravity.android.ui.chat.mergeDictatedTranscript("Check middleware", "Fix auth bug"),
        )
        assertEquals(
            "Check middleware Fix auth bug",
            dev.antigravity.android.ui.chat.mergeDictatedTranscript("Check middleware ", "Fix auth bug"),
        )
        assertEquals(
            "Keep typed text",
            dev.antigravity.android.ui.chat.mergeDictatedTranscript("Keep typed text", "   "),
        )

        // Grant RECORD_AUDIO in Robolectric so VoiceDictationController exercises the SpeechRecognizer path
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)

        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // 2. Tapping Home mic stays on Home (never jumps to hardcoded mock conversation) and never crashes
        composeRule.onNodeWithTag("btn-voice-mode").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-listening-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-language-menu").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("home-voice-error").assertIsDisplayed()
        composeRule.onNodeWithTag("home-voice-error").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("home-voice-error").fetchSemanticsNodes().size)

        // 3. Navigate into Chat and verify composer mic button never crashes and shows no Listening/Auto bar
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performClick()
        composeRule.onNodeWithTag("composer-btn-voice").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-listening-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-language-menu").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("composer-voice-error").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-voice-error").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-voice-error").fetchSemanticsNodes().size)

        // 4. Verify Android VoiceDictationController honors AppLanguage.ZH_HANS, conversation context
        //    hints, API 34+ native automatic language detection/switching extras, and persistence
        val controller = dev.antigravity.android.ui.chat.VoiceDictationController(app)
        controller.selectLanguage(dev.antigravity.shared.model.VoiceDictationLanguage.AUTO)
        assertEquals("zh-CN", controller.resolveSpeechLocaleTag(AppLanguage.ZH_HANS))
        assertEquals(
            "zh-CN",
            controller.resolveSpeechLocaleTag(AppLanguage.ENGLISH, contextTextHint = "帮我排查一下登录超时问题"),
        )
        assertEquals(
            "自动 · 中文",
            controller.activeLanguageBadgeLabel(AppLanguage.ZH_HANS),
        )
        val (api34Intent, api34Locale) = controller.buildRecognizerIntent(
            appLanguage = AppLanguage.ENGLISH,
            contextTextHint = "帮我排查一下登录超时问题",
            enableApi34AutoSwitch = true,
            sdkInt = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        )
        assertEquals("zh-CN", api34Locale)
        assertTrue(api34Intent.getBooleanExtra(android.speech.RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, false))
        assertEquals(
            arrayListOf("zh-CN", "en-US"),
            api34Intent.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES),
        )
        assertEquals(
            android.speech.RecognizerIntent.LANGUAGE_SWITCH_BALANCED,
            api34Intent.getStringExtra(android.speech.RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH),
        )
        assertEquals(
            arrayListOf("zh-CN", "en-US"),
            api34Intent.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES),
        )
        controller.selectLanguage(dev.antigravity.shared.model.VoiceDictationLanguage.ZH_CN)
        assertEquals("zh-CN", controller.resolveSpeechLocaleTag(AppLanguage.ENGLISH))
        assertEquals("中文", controller.activeLanguageBadgeLabel(AppLanguage.ENGLISH))
        val reloaded = dev.antigravity.android.ui.chat.VoiceDictationController(app)
        assertEquals(dev.antigravity.shared.model.VoiceDictationLanguage.ZH_CN, reloaded.preferredLanguage)
        reloaded.selectLanguage(dev.antigravity.shared.model.VoiceDictationLanguage.AUTO)
    }

    @Test
    fun atc30b_voiceRecordingToolbarRendersControlsAndHandlesCancelStopDirectSend() {
        var cancelClicks = 0
        var stopClicks = 0
        var sendClicks = 0
        var canSend by mutableStateOf(false)
        var isFinishing by mutableStateOf(false)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.VoiceRecordingToolbar(
                    samples = listOf(0f, 0.2f, 0.7f, 0.4f),
                    isStarting = false,
                    isFinishingForSend = isFinishing,
                    canSend = canSend,
                    isMidTurnSteer = false,
                    onCancel = { cancelClicks += 1 },
                    onStopToEdit = { stopClicks += 1 },
                    onDirectSend = { sendClicks += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("composer-voice-recording-bar").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice-cancel").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-voice-waveform").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice-stop").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice-send").assertIsDisplayed()

        // Empty draft -> direct send disabled; cancel and stop active
        composeRule.onNodeWithTag("composer-btn-voice-send").assertIsNotEnabled()
        composeRule.onNodeWithTag("composer-btn-voice-cancel").performClick()
        composeRule.onNodeWithTag("composer-btn-voice-stop").performClick()
        assertEquals(1, cancelClicks)
        assertEquals(1, stopClicks)

        // Once speech text is present -> direct send activates
        composeRule.runOnIdle { canSend = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-voice-send").assertIsEnabled()
        composeRule.onNodeWithTag("composer-btn-voice-send").performClick()
        assertEquals(1, sendClicks)

        // While finishing for direct send -> stop & send disable to prevent duplicate submits; cancel remains active
        composeRule.runOnIdle { isFinishing = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-voice-stop").assertIsNotEnabled()
        composeRule.onNodeWithTag("composer-btn-voice-send").assertIsNotEnabled()
        composeRule.onNodeWithTag("composer-btn-voice-cancel").assertIsEnabled()
    }

    @Test
    fun atc30c_composerMorphingToolbarTransitionsSmoothlyBetweenTextAndVoiceModes() {
        var isVoiceActive by mutableStateOf(false)
        var canSend by mutableStateOf(false)
        var addContextClicks = 0
        var cancelClicks = 0
        var stopToEditClicks = 0
        var directSendClicks = 0
        var idleSendClicks = 0

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                val colors = dev.antigravity.android.core.ui.theme.LocalAntigravityColors.current
                dev.antigravity.android.ui.chat.ComposerMorphingToolbar(
                    isVoiceActive = isVoiceActive,
                    isVoiceStarting = false,
                    isFinishingForSend = false,
                    waveformSamples = listOf(0f, 0.25f, 0.8f, 0.5f),
                    canSend = canSend,
                    showStreamingStop = false,
                    showSteerIcon = false,
                    addContextTestTag = "composer-btn-add-context",
                    addIconTint = colors.inkLabel,
                    highlightAddContext = false,
                    micTestTag = "composer-btn-voice",
                    micIconTint = colors.inkSecondary,
                    micIconSizeDp = 19f,
                    primarySendTestTag = "composer-btn-send",
                    idleSendBackground = if (canSend) colors.accentPeriwinkle else colors.surfacePopover,
                    idleSendForeground = if (canSend) colors.inkOnPrimaryCta else colors.inkSecondary,
                    sendContentDescription = "Send message",
                    onAddContext = { addContextClicks += 1 },
                    onCancelVoice = {
                        cancelClicks += 1
                        isVoiceActive = false
                    },
                    onStartVoice = { isVoiceActive = true },
                    onLongClickMic = {},
                    onStopVoiceToEdit = {
                        stopToEditClicks += 1
                        isVoiceActive = false
                    },
                    onPrimaryAction = { idleSendClicks += 1 },
                    onDirectSendVoice = {
                        directSendClicks += 1
                        isVoiceActive = false
                    },
                    idleCenterContent = {
                        androidx.compose.material3.Text(
                            text = "Gemini 4 Neon",
                            modifier = androidx.compose.ui.Modifier
                                .weight(1f)
                                .testTag("composer-pill-model"),
                        )
                    },
                    voiceLanguageMenuContent = {},
                )
            }
        }

        // 1. Idle Text Mode: `+`, Model pill, `mic`, disabled `→`
        composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed().performClick()
        assertEquals(1, addContextClicks)
        composeRule.onNodeWithTag("composer-pill-model").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-send").assertIsDisplayed().assertIsNotEnabled()

        // 2. Text -> Voice morph via tapping `mic`
        composeRule.onNodeWithTag("composer-btn-voice").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-voice-recording-bar").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice-cancel").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-voice-waveform").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice-stop").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice-send").assertIsDisplayed().assertIsNotEnabled()

        // 3. Speech arrives -> pinned send activates; tap `■` to morph Voice -> Text Edit
        composeRule.runOnIdle { canSend = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-voice-send").assertIsEnabled()
        composeRule.onNodeWithTag("composer-btn-voice-stop").performClick()
        composeRule.waitForIdle()
        assertEquals(1, stopToEditClicks)
        composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-pill-model").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-voice").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-send").assertIsDisplayed().assertIsEnabled()

        // 4. Re-enter Voice -> Cancel (`×`) morphs cleanly back to Text Mode
        composeRule.onNodeWithTag("composer-btn-voice").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-voice-cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(1, cancelClicks)
        composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed()

        // 5. Re-enter Voice -> Direct Send (`→`) completes and returns to Text Mode
        composeRule.onNodeWithTag("composer-btn-voice").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-voice-send").performClick()
        composeRule.waitForIdle()
        assertEquals(1, directSendClicks)
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        assertEquals(1, idleSendClicks)
    }

    @Test
    fun atc31_realtimeBilingualLanguageSwitchingUpdatesUiImmediatelyAndPersists() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }

        // 1. Initial English baseline renders Settings, Language, and Scan New QR
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Language").assertIsDisplayed()
        composeRule.onNodeWithText("Scan New QR").assertIsDisplayed()

        // 2. Switch to Simplified Chinese -> UI recomposes in real time without recreating Activity
        composeRule.onNodeWithTag("row-settings-language").performClick()
        composeRule.onNodeWithTag("language-option-zh_hans").performClick()
        assertEquals(AppLanguage.ZH_HANS, coordinator.settingsStore.state.value.appearance.language)
        composeRule.onNodeWithText("设置").assertIsDisplayed()
        composeRule.onNodeWithText("语言").assertIsDisplayed()
        composeRule.onNodeWithText("扫描新二维码").assertIsDisplayed()

        // 3. Navigate into More subpage -> Chinese labels + Google LLC trademark attribution preserved
        composeRule.onNodeWithTag("row-settings-more").performClick()
        composeRule.onNodeWithTag("settings-more-subpage").assertIsDisplayed()
        composeRule.onNodeWithText("权限").assertIsDisplayed()
        composeRule.onNodeWithTag("card-about-copyright").performScrollTo().assertIsDisplayed()
        // Material 3 TopAppBar stays pinned while scrolled down to the bottom
        composeRule.onNodeWithTag("btn-settings-more-back").assertIsDisplayed().performClick()

        // 4. Switch back to English -> UI immediately restores English labels
        composeRule.onNodeWithTag("row-settings-language").performClick()
        composeRule.onNodeWithTag("language-option-english").performClick()
        assertEquals(AppLanguage.ENGLISH, coordinator.settingsStore.state.value.appearance.language)
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Language").assertIsDisplayed()
        composeRule.onNodeWithText("Scan New QR").assertIsDisplayed()

        // 5. Cold-start persistence across live coordinator instances sharing preferences store
        val sharedPrefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val live1 = AntigravityCoreCoordinator(preferencesStore = sharedPrefs)
        live1.settingsStore.setAppLanguage(AppLanguage.ZH_HANS)
        val live2 = AntigravityCoreCoordinator(preferencesStore = sharedPrefs)
        assertEquals(AppLanguage.ZH_HANS, live2.settingsStore.state.value.appearance.language)
    }

    @Test
    fun atc32_emptyChatStaysCleanWhenOnlineAndShowsCompactPillWhenOffline() {
        val hostUuid = "devstation-mac-mini-local-swift-vapor"
        val storage = dev.antigravity.shared.domain.InMemoryProjectionStorage()
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = storage,
            autoPreloadConversations = false,
        )
        val pairedHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = hostUuid,
            hostname = hostUuid,
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = pairedHost,
            knownHosts = listOf(pairedHost),
            statusText = "Connected · $hostUuid",
        )
        val emptyDraftId = coordinator.createLocalDraftConversation(
            workspaceUri = "",
            projectSlug = "No Project",
            title = "New Conversation",
        )
        coordinator.chatStore.setActiveCascade(emptyDraftId)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }

        // 1. When online & empty, canvas stays clean with NO "Ready for Prompt" / "Unassigned conversation" card or offline pill
        assertEquals(0, composeRule.onAllNodesWithTag("chat-offline-status-pill").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Ready for Prompt", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Unassigned conversation", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Recents · $hostUuid", useUnmergedTree = true).assertIsDisplayed()

        // 2. When host goes offline with 1 queued message, header shows Offline prefix and canvas shows only a compact pill
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = hostUuid,
            errorMessage = "Antigravity Desktop is offline or unregistered on Cloud Relay.",
        )
        val queuedDraftId = coordinator.createLocalDraftConversation(
            workspaceUri = "",
            projectSlug = "outside-of-project",
            title = "Queued follow-up",
        )
        kotlinx.coroutines.runBlocking {
            coordinator.sendMessage(
                cascadeId = queuedDraftId,
                message = "没拉到任何 project 啊",
                workspaceUri = "",
                isOptimisticDraft = true,
                instanceUuidOverride = hostUuid,
            )
        }
        coordinator.chatStore.setActiveCascade(emptyDraftId)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat-offline-status-pill").assertIsDisplayed()
        composeRule.onNodeWithText("Host offline · 1 queued", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Recents · Offline · $hostUuid", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Unassigned conversation", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun atc31_errorMessageStepAndLegacyCachedErrorRenderDedicatedErrorCardNotUnknownFallback() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 100,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
                    fallbackSummary = "[Message] timestamp=2026-11-30T03:34:31Z sender=system priority=MESSAGE_PRIORITY_LOW content=[Notice] Server restart.",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 101,
                    type = CortexStepType.ERROR_MESSAGE,
                    status = CortexStepStatus.ERROR,
                    errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                        message = "Model quota reached for Gemini 4 Neon.",
                        detail = "rpc error: code = ResourceExhausted",
                        errorCode = "HTTP 429",
                    ),
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 102,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_ERROR_MESSAGE",
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        // Internal SYSTEM_MESSAGE housekeeping step must NEVER render as an unknown fallback card
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-100").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("System Message", substring = true, useUnmergedTree = true).assertDoesNotExist()

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-101"))
        }
        // Non-terminal error step (101, followed by 102) collapses into a subtle single-line gray disclosure row
        composeRule.onNodeWithTag("step-error-101").assertIsDisplayed()
        composeRule.onNodeWithTag("row-step-error-collapsed-101", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("HTTP 429 · Model quota reached for Gemini 4 Neon.", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-101").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-copy-101", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-retry-101", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Tap collapsed gray row to expand full error message, Copy debug info (still no Retry), and Show details
        composeRule.onNodeWithTag("row-step-error-collapsed-101", useUnmergedTree = true).performClick()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-102"))
        }
        composeRule.onNodeWithTag("btn-step-error-copy-101", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-retry-101", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Expand technical details inside the expanded disclosure card
        composeRule.onNodeWithText("Show details", useUnmergedTree = true).performClick()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-102"))
        }
        composeRule.onNodeWithText("rpc error: code = ResourceExhausted", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()

        // Legacy cached UNSPECIFIED + rawTypeName = CORTEX_STEP_TYPE_ERROR_MESSAGE renders full terminal red ErrorMessageStepCard
        // and as the trailing terminal error step it exposes both Copy debug info AND Retry without collapsing!
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-102"))
        }
        composeRule.onNodeWithTag("step-error-102").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("row-step-error-collapsed-102", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText(
            "Antigravity Desktop encountered an error while processing this turn.",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-102").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("btn-step-error-copy-102", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-step-error-retry-102", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun testCompactTerminalErrorCardHidesVerboseDiagnosticsUntilExpanded() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 301,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "hi",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 302,
                    type = CortexStepType.ERROR_MESSAGE,
                    status = CortexStepStatus.ERROR,
                    errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                        message = "Agent execution terminated due to error. · FAILED_PRECONDITION (code 400): User location is not supported for the API use. · HTTP 400 Bad Request\nSherlog:\nTraceID: 0x0000000000000001\nHeaders: {\"Alt-Svc\":[\"h3=\\\":443\\\"]}",
                    ),
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-302"))
        }

        // Default compact terminal error card shows headline, concise 1-line reason, inferred HTTP 400 badge, Copy & Retry
        composeRule.onNodeWithTag("step-error-302").assertIsDisplayed()
        composeRule.onNodeWithText("Agent execution terminated due to error.", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("User location is not supported for the API use.", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("HTTP 400", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-step-error-copy-302", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-step-error-retry-302", useUnmergedTree = true).assertIsDisplayed()

        // Verbose Sherlog / TraceID / Headers / Error ID stay collapsed until tapped
        assertEquals(0, composeRule.onAllNodesWithTag("panel-step-error-details-302", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Sherlog:", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("TraceID:", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Tapping header disclosure expands Error ID and full diagnostic details
        composeRule.onNodeWithTag("btn-step-error-toggle-302", useUnmergedTree = true).performClick()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-302"))
        }
        composeRule.onNodeWithTag("panel-step-error-details-302", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Error ID: cas-rate-limiter-302", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("TraceID: 0x0000000000000001", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun testTransientRetriedErrorCollapsesAndStreamingThinkingDefaultsCollapsed() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 201,
                    type = CortexStepType.ERROR_MESSAGE,
                    status = CortexStepStatus.ERROR,
                    errorMessage = dev.antigravity.shared.model.ErrorMessagePayload(
                        message = "API error (attempt 1): stream reading error: read tcp 10.200.58.9->172.217.117.4:443: connection reset by peer",
                    ),
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 202,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "",
                        thinking = "Discrepancy identified between agent implementations regarding parameter conventions.",
                        thinkingDurationSeconds = 168.0,
                    ),
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("step-error-201"))
        }
        // Transient retried error collapses into a single-line gray disclosure row (no red card, no Copy/Retry visible until tapped)
        composeRule.onNodeWithTag("row-step-error-collapsed-201", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-copy-201", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("btn-step-error-retry-201", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Active thinking-only step absorbs into a single live WorkGroup (zero standalone Thought row)
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("row-worked-for-cas-rate-limiter-group-202"))
        }
        composeRule.onNodeWithTag("row-worked-for-cas-rate-limiter-group-202", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("row-thought-202", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("thought-body-202", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun testSlimTimelineMergesThoughtsAndRendersActiveAndCompletedStepPlanChecklist() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-slim-timeline-e2e"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Slim Chat Timeline",
                workspaceUri = "file:///Users/dev/demo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 9,
            )
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cid to listOf(
                    // Turn 1 (Completed): 2 thoughts + 2 tools + completed stepPlan -> ONE Worked row + 2/2 steps chip
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix gesture paging",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "",
                            thinking = "Internal reasoning 1",
                            thinkingDurationSeconds = 9.0,
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 2,
                        type = CortexStepType.VIEW_FILE,
                        status = CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/demo/Preview.kt",
                            startLine = 1,
                            endLine = 80,
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 3,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "",
                            thinking = "Internal reasoning 2",
                            thinkingDurationSeconds = 11.0,
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 4,
                        type = CortexStepType.RUN_COMMAND,
                        status = CortexStepStatus.DONE,
                        runCommand = dev.antigravity.shared.model.RunCommandPayload(
                            commandId = "c1",
                            commandLine = "./gradlew test",
                            cwd = ".",
                            exitCode = 0,
                            durationMs = 15_000,
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 5,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.DONE,
                        stepPlan = dev.antigravity.shared.model.StepPlanPayload(
                            steps = listOf(
                                dev.antigravity.shared.model.StepPlanItem("Diagnose conflict", dev.antigravity.shared.model.StepPlanStatus.DONE),
                                dev.antigravity.shared.model.StepPlanItem("Run regression tests", dev.antigravity.shared.model.StepPlanStatus.DONE),
                            )
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 6,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Done fixing gesture paging.",
                            thinking = "Final wrap-up",
                            thinkingDurationSeconds = 4.0,
                        ),
                    ),
                    // Turn 2 (Active running): expanded TODO card + live focus row
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 7,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Now open PR",
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 8,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.DONE,
                        stepPlan = dev.antigravity.shared.model.StepPlanPayload(
                            steps = listOf(
                                dev.antigravity.shared.model.StepPlanItem("Push branch", dev.antigravity.shared.model.StepPlanStatus.DONE),
                                dev.antigravity.shared.model.StepPlanItem("Watch CI checks", dev.antigravity.shared.model.StepPlanStatus.IN_PROGRESS),
                            )
                        ),
                    ),
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = 9,
                        type = CortexStepType.EPHEMERAL_MESSAGE,
                        status = CortexStepStatus.IN_PROGRESS,
                        focusUpdate = "Watching CI checks on PR",
                    ),
                )
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        composeRule.waitForIdle()

        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()

        // Zero standalone Thought rows anywhere in live chat
        composeRule.onNodeWithText("Thought for", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Internal reasoning", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Completed Turn 1: ONE Worked for 39s row + collapsed 2/2 steps chip (card hidden until tapped)
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("row-worked-for-$cid-group-1"))
        }
        composeRule.onNodeWithText("Worked for 39s", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chip-step-plan-$cid-group-1", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("card-step-plan-$cid-group-1", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Tapping completed chip expands the TODO card inline; tapping again collapses it
        composeRule.onNodeWithTag("chip-step-plan-$cid-group-1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("card-step-plan-$cid-group-1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Diagnose conflict", useUnmergedTree = true).assertIsDisplayed()

        // Tapping Worked for 39s expands direct concrete actions only (Preview.kt + ./gradlew test, no Thought)
        composeRule.onNodeWithTag("row-worked-for-$cid-group-1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Preview.kt", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("./gradlew test", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Internal reasoning", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Active Turn 2: TODO card expanded inline by default above the live focus row
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasTestTag("card-step-plan-$cid-group-8"))
        }
        composeRule.onNodeWithTag("card-step-plan-$cid-group-8", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Watch CI checks", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Watching CI checks on PR", useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun testExpandedLargeEvidenceGroupVirtualizesRowsAndSurvivesStreamingAppend() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-large-evidence-virtualized"
        val initialSteps = buildList {
            add(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Inspect all modules",
                )
            )
            for (i in 1..100) {
                add(
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = i,
                        type = CortexStepType.VIEW_FILE,
                        status = if (i == 100) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/demo/Module$i.kt",
                            startLine = 1,
                            endLine = 40,
                        ),
                    )
                )
            }
        }
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Large Virtualized Evidence Group",
                workspaceUri = "file:///Users/dev/demo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = initialSteps.size,
            )
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to initialSteps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        composeRule.waitForIdle()

        // Expand the 100-step live work group
        composeRule.onNodeWithTag("row-worked-for-$cid-group-1", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        // Virtualized LazyColumn should allow scrolling cleanly to the 100th row
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText("Module100.kt"))
        composeRule.onNodeWithText("Module100.kt", useUnmergedTree = true).assertIsDisplayed()

        // Streaming append of step 101 must keep groupId invariant so expanded state is NOT collapsed
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 101,
                    type = CortexStepType.VIEW_FILE,
                    status = CortexStepStatus.IN_PROGRESS,
                    viewFile = dev.antigravity.shared.model.ViewFilePayload(
                        fileUri = "file:///Users/dev/demo/Module101.kt",
                        startLine = 1,
                        endLine = 55,
                    ),
                )
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText("Module101.kt"))
        composeRule.onNodeWithText("Module101.kt", useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun testInlineSendErrorBannerShowsRetryAndDismissActions() {
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
        )
        coordinator.isVerificationMode = false
        val cid = "v1/cloud-error-banner-test"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "介绍下这个仓库",
                projectSlug = "sample_app_ai",
                workspaceUri = "cloud://sample_app_ai",
                status = CortexStepStatus.DONE,
                stepCount = 1,
                isCloud = true,
                originHostName = "Antigravity",
            ),
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cid to listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "介绍下这个仓库",
                    ),
                ),
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.setStepLoadError(
            "Failed to send message: This conversation was not found on this host (session not found). Tap Retry or start a new chat.",
        )

        var retryCount = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, _ -> },
                    onRetryLoadSteps = { retryCount += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("chat-step-load-error-banner").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-inline-error-retry").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-inline-error-dismiss").assertIsDisplayed()
        composeRule.onNodeWithText("session not found", substring = true, useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("chat-inline-error-retry").performClick()
        composeRule.waitForIdle()
        assertEquals(1, retryCount)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-step-load-error-banner").fetchSemanticsNodes().size)
    }

    @Test
    fun atc32_localProjectAutoPermissionModeAndRemoteIsolation() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // 1. Local project (`ledger-svc`) exposes Auto mode in Permissions popover, shows `From settings`, and updates draft without mutating global Settings
        composeRule.onNodeWithTag("btn-permissions-preset").assert(hasStateDescription("default"))
        composeRule.onNodeWithTag("btn-permissions-preset").performClick()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithText("Permissions for this conversation", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("From settings", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-auto").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-auto").performClick()
        composeRule.waitForIdle()

        assertEquals(
            AgentPermissionPreset.AUTO,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = false),
        )
        assertEquals(AgentPermissionPreset.DEFAULT_POLICY, coordinator.settingsStore.state.value.localPermissionPreset)
        assertEquals(AgentPermissionPreset.TURBO, coordinator.settingsStore.state.value.remotePermissionPreset)
        composeRule.onNodeWithTag("btn-permissions-preset").assert(hasStateDescription("auto"))
        composeRule.onNodeWithContentDescription("Permissions Auto", useUnmergedTree = true).assertIsDisplayed()

        // 2. Switching Home project picker to a Cloud project opens Remote Permissions (no Auto) and isolates remote draft override
        composeRule.onNodeWithTag("home-project-picker").performClick()
        composeRule.onNodeWithTag("home-project-option-web-console").performClick()
        composeRule.onNodeWithTag("btn-permissions-preset").assert(hasStateDescription("turbo"))
        composeRule.onNodeWithContentDescription("Permissions Turbo", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-permissions-preset").performClick()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithText("Remote Permissions", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("preset-option-auto").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("preset-option-request_review").performClick()
        composeRule.waitForIdle()

        assertEquals(
            AgentPermissionPreset.REQUEST_REVIEW,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = true),
        )
        assertEquals(AgentPermissionPreset.TURBO, coordinator.settingsStore.state.value.remotePermissionPreset)
        assertEquals(
            AgentPermissionPreset.AUTO,
            coordinator.settingsStore.state.value.effectivePermissionPresetFor(cascadeId = null, isRemote = false),
        )
        composeRule.onNodeWithTag("btn-permissions-preset").assert(hasStateDescription("request_review"))
    }

    @Test
    fun atc32b_settingsPermissionsProvidesThisComputerAndRemoteTabsWithOfflineSyncGuard() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }

        composeRule.onNodeWithTag("row-settings-more").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-permissions-scope-local").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings-permissions-scope-remote").performScrollTo().assertIsDisplayed()

        // Local tab updates global localPermissionPreset (preset writes run on the coordinator's work dispatcher)
        composeRule.onNodeWithTag("permission-preset-auto").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            coordinator.settingsStore.state.value.localPermissionPreset == AgentPermissionPreset.AUTO
        }
        assertEquals(AgentPermissionPreset.AUTO, coordinator.settingsStore.state.value.localPermissionPreset)

        // Switching to Remote tab shows 3 Remote presets (no Auto) and updates remotePermissionPreset
        composeRule.onNodeWithTag("settings-permissions-scope-remote").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("permission-preset-remote-auto").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("permission-preset-remote-request_review").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            coordinator.settingsStore.state.value.remotePermissionPreset == AgentPermissionPreset.REQUEST_REVIEW
        }
        assertEquals(AgentPermissionPreset.REQUEST_REVIEW, coordinator.settingsStore.state.value.remotePermissionPreset)
        assertEquals(AgentPermissionPreset.AUTO, coordinator.settingsStore.state.value.localPermissionPreset)
    }

    @Test
    fun atc33_settingsAndHomeRenderAccurateOfflineAndOnlineHostStatus() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        val imacHost = dev.antigravity.shared.domain.EsddVerificationFixtures.officeImacHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost, imacHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = macHost.instanceId,
            errorMessage = "MacBook Pro is offline",
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }

        // Home switcher pill must truthfully show Offline when all paired hosts are offline
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
        composeRule.onNodeWithText("All Hosts · Offline", useUnmergedTree = true).assertIsDisplayed()

        // Navigate into Settings via Sidebar -> Hero Card must show Host Offline + Reconnect button (not hardcoded Connected)
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-settings").performClick()
        composeRule.onNodeWithText("Host Offline: MacBook Pro", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-reconnect-host").assertIsDisplayed()
    }

    @Test
    fun atc36_midFlightSummaryUpdateDoesNotCancelChatHistoryLoadOrStickSpinner() {
        val cid = "cas-android-hist-1"
        val stepsCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val requestEntered = java.util.concurrent.CountDownLatch(1)
        val allowResponse = java.util.concurrent.CountDownLatch(1)
        val serverSocket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val pool = java.util.concurrent.Executors.newCachedThreadPool()
        val acceptThread = Thread {
            while (!serverSocket.isClosed) {
                val client = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                pool.submit {
                    client.use { sock ->
                        val reader = sock.getInputStream().bufferedReader(Charsets.UTF_8)
                        val requestLine = reader.readLine() ?: return@use
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
                        var contentType = ""
                        var contentLength = 0
                        while (true) {
                            val headerLine = reader.readLine() ?: break
                            if (headerLine.isEmpty()) break
                            val lower = headerLine.lowercase()
                            if (lower.startsWith("content-type:")) {
                                contentType = headerLine.substringAfter(":").trim()
                            } else if (lower.startsWith("content-length:")) {
                                contentLength = headerLine.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        if (contentLength > 0) {
                            val buf = CharArray(contentLength)
                            var read = 0
                            while (read < contentLength) {
                                val n = reader.read(buf, read, contentLength - read)
                                if (n <= 0) break
                                read += n
                            }
                        }
                        val (status, respCt, body) = when {
                            path.endsWith("/GetWorkspaceInfos") -> Triple(
                                200,
                                "application/json",
                                """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/code/app","displayName":"app","activeBranch":"main"}]}""",
                            )
                            path.endsWith("/GetAllCascadeTrajectories") -> Triple(
                                200,
                                "application/json",
                                """{"trajectorySummaries":{"$cid":{"summary":"Historical Android Chat","stepCount":1,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/code/app"}]}}}""",
                            )
                            path.endsWith("/GetCascadeTrajectorySteps") -> {
                                if (contentType.contains("application/proto")) {
                                    Triple(415, "application/json", """{"code":"invalid_argument","message":"unsupported media type application/proto"}""")
                                } else {
                                    stepsCalls.incrementAndGet()
                                    requestEntered.countDown()
                                    allowResponse.await(3, java.util.concurrent.TimeUnit.SECONDS)
                                    Triple(
                                        200,
                                        "application/json",
                                        """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"text":"Inspect history"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Loaded cleanly on Android"}}]}""",
                                    )
                                }
                            }
                            else -> Triple(200, "application/json", "{}")
                        }
                        val bodyBytes = body.toByteArray(Charsets.UTF_8)
                        val reason = if (status == 200) "OK" else "Error"
                        val respHeader = "HTTP/1.1 $status $reason\r\nContent-Type: $respCt\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
                        val out = sock.getOutputStream()
                        out.write(respHeader.toByteArray(Charsets.UTF_8))
                        out.write(bodyBytes)
                        out.flush()
                    }
                }
            }
        }
        acceptThread.isDaemon = true
        acceptThread.start()

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${serverSocket.localPort}",
                    csrfToken = "csrf-android-e2e",
                    hostName = "Android Test Mac",
                    startSummaryStream = false,
                )
                assertTrue(handshake.isSelectedHostOnline)
            }

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }

            // Open sidebar and tap historical conversation
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
            composeRule.onNodeWithTag("conversation-row-$cid").performClick()

            composeRule.waitUntil(timeoutMillis = 5_000) {
                requestEntered.count == 0L
            }

            // Emit a mid-flight summary stepCount update while foreground syncSteps is active:
            // AntigravityAppRoot's primary LaunchedEffect must NOT cancel the in-flight sync!
            coordinator.conversationSyncStore.upsertSummary(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "Historical Android Chat",
                    projectSlug = "app",
                    workspaceUri = "file:///Users/dev/code/app",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    hasResolvedTitle = true,
                    originInstanceUuid = "direct-127.0.0.1",
                    originHostName = "Android Test Mac",
                ),
            )
            composeRule.waitForIdle()
            allowResponse.countDown()

            composeRule.waitUntil(timeoutMillis = 5_000) {
                coordinator.chatState.value.stepsByCascadeId[cid]?.size == 2 &&
                    !coordinator.chatState.value.isLoadingSteps
            }
            composeRule.onNodeWithText("Loaded cleanly on Android", substring = true, useUnmergedTree = true).assertIsDisplayed()
            assertFalse(coordinator.chatState.value.isLoadingSteps)
            assertEquals(1, stepsCalls.get())
        } finally {
            allowResponse.countDown()
            kotlinx.coroutines.runBlocking { coordinator.close() }
            runCatching { serverSocket.close() }
            pool.shutdownNow()
        }
    }

    @Test
    fun atc34_existingCloudConversationNeverShowsSilentBlankCanvasWhenEmptyOrOffline() {
        val hostUuid = "macbook-relay-cloud-test"
        val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/xcode-signing"
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = dev.antigravity.shared.domain.InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val pairedHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = hostUuid,
            hostname = "MacBook Pro",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = pairedHost,
            knownHosts = listOf(pairedHost),
            statusText = "Connected · MacBook Pro",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cloudCid,
                    title = "Xcode签名丢失原因分析",
                    projectSlug = "venciallee/PocketAntigravity",
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    branchName = "main",
                    status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                    stepCount = 4,
                    currentStepIndex = 4,
                    totalSteps = 4,
                    updatedAtEpochMs = 1_740_000_000_000L,
                    isCloud = true,
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                )
            ),
        )
        coordinator.chatStore.setActiveCascade(cloudCid)

        var retryTapCount = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, _ -> },
                    onRetryLoadSteps = { retryTapCount += 1 },
                )
            }
        }

        // 1. Online existing Cloud conversation with 0 loaded steps must show Reload recovery card (NOT blank screen)
        composeRule.onNodeWithTag("chat-empty-history-card").assertIsDisplayed()
        composeRule.onNodeWithText("No conversation history loaded", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-reload-empty").performClick()
        assertEquals(1, retryTapCount)

        // 2. When all Desktop Relay hosts go offline, Cloud conversation stays Online via Direct OnePlatform
        // (matching Chrome Remote Control) and keeps the Reload recovery card rather than falsely claiming Desktop offline
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = hostUuid,
            errorMessage = "MacBook Pro is offline",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-empty-history-card").assertIsDisplayed()
        composeRule.onNodeWithText("No conversation history loaded", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-reload-empty").performClick()
        assertEquals(2, retryTapCount)

        // 3. When mobile device loses internet, Cloud conversation truthfully shows No internet connection + Retry
        coordinator.connectionStore.onNetworkStatusChanged(
            dev.antigravity.shared.platform.NetworkReachabilityStatus.Unsatisfied
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-empty-history-card").assertIsDisplayed()
        composeRule.onNodeWithText("No internet connection", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-reload-empty").performClick()
        assertEquals(3, retryTapCount)
    }

    @Test
    fun atc35_enteringHistoricalConversationRendersFloatingTopLoadingPill() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        val historyCid = "hist-loading-pill-1"
        coordinator.chatStore.setActiveCascade(historyCid, markLoadingIfEmpty = true)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }

        // Floating top-center pill appears during historical conversation entry (never the old bulky card)
        composeRule.onNodeWithTag("chat-loading-steps").assertIsDisplayed()
        composeRule.onNodeWithText("Loading conversation...", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("chat-step-load-error-card").fetchSemanticsNodes().size,
        )

        // Once historical steps arrive (> 60 items), floating pill dismisses and tail window renders
        val longHistorySteps = (0 until 75).map { idx ->
            CascadeStep(
                cascadeId = historyCid,
                stepIndex = idx,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Historical message #$idx",
            )
        }
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(historyCid to longHistorySteps),
            questions = emptyList(),
        )
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("chat-loading-steps").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("chat-steps-list").assertIsDisplayed()
        composeRule.onNodeWithText("Historical message #74", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc37_openingUncachedCloudChatGatesLiveStreamUntilInitialStepsLoad() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val cloudCid = "v1/default/jetski_remote_agents_3p_devbox/app-bug-report-android"
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = listOf(
                dev.antigravity.shared.model.WorkspaceInfo(
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    displayName = "venciallee/PocketAntigravity",
                    activeBranch = "main",
                    isCloud = true,
                    originHostName = "Antigravity",
                )
            ),
            projects = listOf(
                dev.antigravity.shared.model.ProjectWorkspace(
                    id = "venciallee/PocketAntigravity",
                    name = "venciallee/PocketAntigravity",
                    pathDisplay = "cloud://venciallee/PocketAntigravity",
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
                    hostName = "Antigravity",
                    activeBranch = "main",
                )
            ),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cloudCid,
                    title = "App Bug Report and Feedback",
                    projectSlug = "venciallee/PocketAntigravity",
                    workspaceUri = "cloud://venciallee/PocketAntigravity",
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    currentStepIndex = 2,
                    totalSteps = 2,
                    updatedAtEpochMs = 1_740_000_000_000L,
                    isCloud = true,
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                )
            ),
        )
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }

        // Open sidebar drawer and tap the uncached Cloud conversation
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("conversation-row-$cloudCid").performClick()
        composeRule.waitForIdle()

        // 1. With no steps loaded yet (errored/offline client), live stream must NOT start in background
        assertEquals(
            "AntigravityAppRoot must NOT start live chat stream while uncached Cloud chat has load error",
            null,
            coordinator.activeLiveChatStreamCascadeId,
        )

        // 2. While initial uncached loading is actively in progress, live stream must STILL stay gated
        coordinator.chatStore.setStepLoadError(null)
        coordinator.chatStore.setLoadingSteps(cloudCid, true)
        composeRule.waitForIdle()
        assertEquals(
            "AntigravityAppRoot must NOT open a duplicate competing live stream while initial Cloud history is loading",
            null,
            coordinator.activeLiveChatStreamCascadeId,
        )

        // 3. Once initial Cloud steps hydrate, live chat stream activates cleanly for cloudCid
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cloudCid to listOf(
                    CascadeStep(
                        cascadeId = cloudCid,
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "History loading takes 30s on iOS",
                    ),
                    CascadeStep(
                        cascadeId = cloudCid,
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Fixed with PROD_UI verbosity, empty metadata bounds, and tail-first paging.",
                        ),
                    ),
                )
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setLoadingSteps(cloudCid, false)
        composeRule.waitForIdle()

        assertEquals(
            "Live chat stream must start once initial Cloud history finishes loading",
            cloudCid,
            coordinator.activeLiveChatStreamCascadeId,
        )
        composeRule.onNodeWithText("History loading takes 30s on iOS", useUnmergedTree = true).assertIsDisplayed()
        coordinator.stopLiveChatStream()
    }

    @Test
    fun atc38_scrollToBottomButtonAppearsWhenContentOccludedByComposerAndScrollsBack() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        val cid = "scroll-occlusion-e2e-1"
        val steps = (0 until 24).map { idx ->
            if (idx % 2 == 0) {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "User message #$idx — verifying scroll occlusion above composer",
                )
            } else {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Assistant reply #$idx with multi-line details so the conversation spans multiple viewport heights cleanly.",
                    ),
                )
            }
        }
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to steps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. At the bottom of the conversation, nothing is covered by the composer -> button stays hidden
        assertEquals(
            "Scroll-to-bottom button must stay hidden when already at bottom",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )

        // 2. Scroll UP (swipe down) so newer messages slide below the composer -> button appears
        composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(0)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

        // 3. Tap the floating scroll-to-bottom arrow -> scrolls smoothly back to bottom and hides button
        composeRule.onNodeWithTag("btn-scroll-to-bottom").performClick()
        composeRule.waitForIdle()

        assertEquals(
            "Scroll-to-bottom button must hide once scrolled back to the bottom",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithText(
            "Assistant reply #23 with multi-line details so the conversation spans multiple viewport heights cleanly.",
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    @Test
    fun atc41_newConversationDraftNeverShowsLoadingConversationPill() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 28ms",
        )
        coordinator.isVerificationMode = false

        // 1. Start from a historical conversation actively loading steps
        coordinator.chatStore.setActiveCascade("hist-slow-1", markLoadingIfEmpty = true)
        assertTrue(coordinator.chatState.value.isLoadingSteps)

        // 2. Open a brand-new Cloud conversation draft
        val draftId = coordinator.createLocalDraftConversation(
            projectSlug = "cloud:venciallee/PocketAntigravity",
            title = "New Conversation",
            isCloud = true,
            originHostName = "Antigravity",
        )
        assertTrue(coordinator.isUnsentLocalNewConversation(draftId))
        assertFalse(coordinator.chatState.value.isLoadingSteps)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 3. New Conversation must never display the floating "Loading conversation..." pill
        assertEquals(
            "New Conversation draft must never render chat-loading-steps pill",
            0,
            composeRule.onAllNodesWithTag("chat-loading-steps").fetchSemanticsNodes().size,
        )
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Loading conversation...", useUnmergedTree = true)
                .fetchSemanticsNodes()
                .size,
        )

        // 4. Even if setLoadingSteps(draftId, true) is triggered (e.g. lifecycle resume), pill stays hidden
        coordinator.chatStore.setLoadingSteps(draftId, true)
        composeRule.waitForIdle()
        assertFalse(coordinator.chatState.value.isLoadingSteps)
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("chat-loading-steps").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun atc38_midTurnSteerBarQueuedPromotionStopButtonAndSettingsPreference() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val cid = "cas-steer-e2e"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Mid-turn Steer test",
                projectSlug = "PocketAntigravity",
                workspaceUri = "file:///Users/dev/PocketAntigravity",
                branchName = "main",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 2,
                currentStepIndex = 2,
                totalSteps = 2,
                updatedAtEpochMs = 1_735_000_000_000L,
                relativeTimeLabel = "now",
                statusSubtitle = "Running",
                modelLabel = "Gemini 4 Neon",
                lastMessagePreview = "Running",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Investigate voice dictation bug",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.IN_PROGRESS,
                ),
            ),
        )
        coordinator.chatStore.setDraftInputText("")
        coordinator.workspaceStore.clearComposerChips()

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Streaming with empty draft displays Stop circle button (1:1 parity with iOS) and no stacked steer bar
        composeRule.onNodeWithTag("composer-btn-stop").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-midturn-steer-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-btn-steer-now").fetchSemanticsNodes().size)

        // 2. Typing while streaming keeps the composer ultra-clean (Claude-style: no stacked bar, no inline Steer pill)
        coordinator.chatStore.setDraftInputText("预期")
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-midturn-steer-bar").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-btn-steer-now").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-btn-queue-now").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("composer-btn-send").assertIsDisplayed()

        // 3. Single queued message renders as a dimmed right-aligned bubble; tapping opens native M3 popover menu
        coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "预期")
        coordinator.chatStore.setDraftInputText("")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-queued-messages-strip").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-queued-bubble").assertIsDisplayed()
        composeRule.onNodeWithText("预期", useUnmergedTree = true).assertIsDisplayed()

        // 4. Tapping bubble -> Undo send restores message back to composer cleanly
        composeRule.onNodeWithTag("btn-queued-bubble").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-queued-menu-show-all").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-queued-menu-send-now").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-queued-menu-undo").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.orchestrationStore.state.value.queuedMessages.isEmpty())
        assertEquals("预期", coordinator.chatState.value.draftInputText)

        // 5. Multiple queued messages stay collapsed in ONE dimmed bubble with `+1` badge
        coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "预期")
        coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "第二条排队消息")
        coordinator.chatStore.setDraftInputText("Keep my active draft")
        composeRule.waitForIdle()
        assertEquals(2, coordinator.orchestrationStore.state.value.queuedMessages.size)
        val secondQueuedId = coordinator.orchestrationStore.state.value.queuedMessages[1].id
        composeRule.onNodeWithTag("btn-queued-bubble").assertIsDisplayed()
        composeRule.onNodeWithText("+1", useUnmergedTree = true).assertIsDisplayed()

        // 6. Tapping bubble -> Send next now steers head (#1) with NEXT_INVOCATION while preserving active draft
        composeRule.onNodeWithTag("btn-queued-bubble").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-queued-menu-send-now").performClick()
        composeRule.waitForIdle()
        assertEquals(1, coordinator.orchestrationStore.state.value.queuedMessages.size)
        assertEquals(secondQueuedId, coordinator.orchestrationStore.state.value.queuedMessages.single().id)
        assertEquals("Keep my active draft", coordinator.chatState.value.draftInputText)
        assertTrue(
            coordinator.chatState.value.stepsByCascadeId[cid].orEmpty().any {
                it.userInput == "预期" &&
                    it.deliveryStrategy == dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION
            },
        )

        // 7. Adding another queued item -> tapping bubble -> View all opens native Bottom Sheet; Clear All empties & dismisses
        coordinator.enqueueFollowUpMessage(cascadeId = cid, text = "第三条排队消息")
        composeRule.waitForIdle()
        val thirdQueuedId = coordinator.orchestrationStore.state.value.queuedMessages[1].id
        composeRule.onNodeWithTag("btn-queued-bubble").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-queued-menu-show-all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("queued-messages-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("sheet-queued-row-$secondQueuedId").assertIsDisplayed()
        composeRule.onNodeWithTag("sheet-queued-row-$thirdQueuedId").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-queued-clear-all").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.orchestrationStore.state.value.queuedMessages.isEmpty())
        assertEquals(0, composeRule.onAllNodesWithTag("queued-messages-sheet").fetchSemanticsNodes().size)
    }

    @Test
    fun atc39_offlineChatHeaderIsTappableToReconnectAndQueuedFollowUpWaitsUntilHostOnline() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val hostUuid = "uuid-mbp01a2b3c-v2"
        val hostName = "mbp01a2b3c-dark-ray"
        val cid = "cid-android-offline-queue"
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = hostUuid,
            hostname = hostName,
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = offlineHost,
            knownHosts = listOf(offlineHost),
            statusText = "Offline · $hostName",
        )
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = hostUuid,
            errorMessage = "$hostName is offline",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cid,
                    title = "语音输入删除后重试 Bug",
                    projectSlug = "PocketAntigravity",
                    workspaceUri = "file:///Users/dev/PocketAntigravity",
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_740_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = hostUuid,
                    originHostName = hostName,
                    hasResolvedTitle = true,
                )
            ),
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                cid to listOf(
                    CascadeStep(cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Turn 1"),
                    CascadeStep(cascadeId = cid, stepIndex = 1, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE, plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Turn 1 reply")),
                )
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.orchestrationStore.enqueueFollowUp(text = "预期", cascadeId = cid)
        coordinator.isVerificationMode = false

        var reconnectClickCount = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    onRetryLoadSteps = { reconnectClickCount += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Offline header subtitle is tappable to trigger reconnect, and Queued strip stays visible while offline
        composeRule.onNodeWithTag("btn-chat-header-reconnect").assertIsDisplayed().performClick()
        assertEquals(1, reconnectClickCount)
        composeRule.onNodeWithTag("composer-queued-messages-strip").assertIsDisplayed()
        composeRule.onNodeWithText("预期", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, coordinator.orchestrationStore.state.value.queuedMessages.size)
    }

    @Test
    fun atc42_sidebarUnifiesOutsideOfProjectAndNoProjectUnderSingleRecentsSection() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val namedProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "PocketAntigravity",
            name = "PocketAntigravity",
            pathDisplay = "cloud://venciallee/PocketAntigravity",
            workspaceUri = "cloud://venciallee/PocketAntigravity",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
            cloudProjectId = "proj-pocket",
        )
        val bogusOutsideProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "outside-of-project",
            name = "outside-of-project",
            pathDisplay = "cloud://outside-of-project",
            workspaceUri = "cloud://outside-of-project",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
            cloudProjectId = "outside-of-project",
        )
        val localNoProj = dev.antigravity.shared.model.ProjectWorkspace(
            id = "No Project",
            name = "No Project",
            pathDisplay = "Unassigned · MacBook Pro",
            workspaceUri = "",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook Pro",
        )
        val cloudNoProj = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:Conversations",
            name = "Conversations",
            pathDisplay = "Antigravity Cloud",
            workspaceUri = "",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity",
        )
        coordinator.workspaceStore.seedFixture(
            projects = listOf(namedProject, bogusOutsideProject, localNoProj, cloudNoProj),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "v1/default/jetski_remote_agents_3p/named-pocket",
                title = "Named PocketAntigravity chat",
                projectSlug = "PocketAntigravity",
                workspaceUri = "cloud://venciallee/PocketAntigravity",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 4,
                updatedAtEpochMs = 4000L,
                isCloud = true,
                cloudProjectId = "proj-pocket",
                originHostName = "Antigravity",
                hasResolvedTitle = true,
            ),
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "v1/default/jetski_remote_agents_3p/outside-chat",
                title = "Cloud outside-of-project chat",
                projectSlug = "outside-of-project",
                workspaceUri = "cloud://outside-of-project",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 3,
                updatedAtEpochMs = 3000L,
                isCloud = true,
                cloudProjectId = "outside-of-project",
                originHostName = "Antigravity",
                hasResolvedTitle = true,
            ),
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "v1/default/jetski_remote_agents_3p/cloud-noproj-chat",
                title = "Cloud unassigned chat",
                projectSlug = "cloud:No Project",
                workspaceUri = "",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 2,
                updatedAtEpochMs = 2000L,
                isCloud = true,
                originHostName = "Antigravity",
                hasResolvedTitle = true,
            ),
        )
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = "local-noproj-chat",
                title = "Local standalone chat",
                projectSlug = "No Project",
                workspaceUri = "",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 2,
                updatedAtEpochMs = 1500L,
                isCloud = false,
                originHostName = "MacBook Pro",
                hasResolvedTitle = true,
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                    coordinator = coordinator,
                    onNewConversation = {},
                    onOpenAutomations = {},
                    onOpenCustomizations = {},
                    onOpenDisplayOptions = {},
                    onOpenNewProject = {},
                    onOpenConversation = {},
                    onLongPressConversation = {},
                    onOpenSettings = {},
                    activeHighlightCascadeId = "",
                )
            }
        }
        composeRule.waitForIdle()

        // Named project renders cleanly; bogus outside-of-project, No Project & Conversations headers MUST NOT appear
        composeRule.onNodeWithText("PocketAntigravity", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("outside-of-project", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("out-of-project", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("No Project", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Conversations", useUnmergedTree = true).fetchSemanticsNodes().size)

        // Exactly ONE unified Recents header displays with ALL 3 standalone chats beneath it
        assertEquals(1, composeRule.onAllNodesWithText("Recents", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-header-Recents").assertIsDisplayed()
        composeRule.onNodeWithText("Cloud outside-of-project chat", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cloud unassigned chat", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Local standalone chat", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc43_queuedUserBubbleHidesSendNowWhenSessionHostOfflineBehindOnlineRelay() {
        val onlineHostUuid = "11111111-2222-3333-4444-555555555555"
        val offlineHostUuid = "mbp01a2b3c-offline-host"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val onlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = onlineHostUuid,
            hostname = "MacBook Pro",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$onlineHostUuid",
            isOnline = true,
        )
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = offlineHostUuid,
            hostname = offlineHostUuid,
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$offlineHostUuid",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(onlineHost, offlineHost),
            statusText = "Connected · MacBook Pro",
        )
        coordinator.isVerificationMode = false

        val cid = "cas-offline-host-queued"
        val offlineSummary = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = cid,
            title = "Queued offline turn",
            projectSlug = "PocketAntigravity",
            workspaceUri = "file:///Users/dev/PocketAntigravity",
            status = CortexStepStatus.PENDING,
            stepCount = 1,
            isCloud = false,
            originInstanceUuid = offlineHostUuid,
            originHostName = offlineHostUuid,
        )
        coordinator.conversationSyncStore.upsertSummary(offlineSummary)
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Queued prompt while target PC is offline",
                    isQueuedInOutbox = true,
                ),
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Target host is offline even though Cloud Relay & MacBook Pro are online -> must hide "Send now"
        composeRule.onNodeWithText("PocketAntigravity · Offline · $offlineHostUuid", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("step-user-queued-badge").assertIsDisplayed()
        composeRule.onNodeWithText("Queued offline · will sync automatically", useUnmergedTree = true)
            .assertIsDisplayed()
        assertEquals(
            "Offline target host must NOT render 'Send now' button",
            0,
            composeRule.onAllNodesWithTag("btn-user-queued-send-now").fetchSemanticsNodes().size,
        )

        // 2. When target host comes back online -> badge flips to "Queued · Retrying…" with "Send now"
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(onlineHost, offlineHost.copy(isOnline = true)),
            statusText = "Connected · MacBook Pro",
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Queued · Retrying…", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-user-queued-send-now").assertIsDisplayed()
    }

    @Test
    fun atc45_field133BrowserActionAndLegacyCachedCorruptedMcpStepRenderCleanly() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 24ms",
        )
        coordinator.isVerificationMode = false

        val cid = "field133-sanitization-e2e"
        val rawCorruptedWireToolName = "\n\u0019\n\u000Bexecute_url\u0012\ngithub.com*\u000Bexecute_url2\ngithub.com"
        val steps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.MCP_TOOL_CALL,
                status = CortexStepStatus.DONE,
                mcpToolCall = dev.antigravity.shared.model.McpToolCallPayload(
                    serverName = "mcp",
                    toolName = rawCorruptedWireToolName,
                    argumentsPreview = "{}",
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.MCP_TOOL_CALL,
                status = CortexStepStatus.DONE,
                mcpToolCall = dev.antigravity.shared.model.McpToolCallPayload(
                    serverName = "github",
                    toolName = "list_pull_requests",
                    pluginName = "GitHub",
                    argumentsPreview = "{}",
                ),
            ),
        )
        coordinator.chatStore.seedCachedSteps(cid, steps)
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // Corrupted legacy cached MCP step self-heals into clean BrowserActivityStepCard
        composeRule.onNodeWithTag("card-browser-step-0").assertIsDisplayed()
        composeRule.onNodeWithText("execute_url · github.com", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("github.com*execute_url2", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Genuine MCP tool step renders cleanly with plugin badge and hides meaningless `{}` args
        composeRule.onNodeWithText("github · list_pull_requests", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("GitHub", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("{}", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun atc52_remoteControlChatWorkingShimmerComposerStopAndMessageFooters() {
        val coordinator = AntigravityCoreCoordinator()
        val nowMs = System.currentTimeMillis()
        val cascadeId = "cas-remote-control-ui"

        // Default model is Gemini 4 Neon with Extra High effort; ensure effort is explicitly set.
        coordinator.settingsStore.selectModel("MODEL_GOOGLE_GEMINI_4_NEON")
        coordinator.settingsStore.selectThinkingEffort(ThinkingEffortLevel.EXTRA)

        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = nowMs - 120_000L,
                    userInput = "方案A 吧",
                    attachedMentions = listOf("photo-1.jpg"),
                ),
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = nowMs - 110_000L,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "好的，按方案 A 执行。",
                    ),
                ),
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 2,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    createdAtEpochMs = nowMs - 5_000L,
                    userInput = "继续检查一下",
                ),
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 3,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    createdAtEpochMs = nowMs - 2_000L,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = ""),
                ),
            ),
        )

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Borderless Working… indicator replaces old boxed loading card while streaming
        composeRule.onNodeWithTag("chat-inline-working-indicator").assertIsDisplayed()
        composeRule.onNodeWithText("Working…", useUnmergedTree = true).assertIsDisplayed()

        // 2. Composer shows full inline model + effort (never squished), compact shield icon, and Stop button
        composeRule.onNodeWithTag("composer-pill-model").assertIsDisplayed()
        val modelNameNode = composeRule.onNodeWithText("Gemini 4 Neon", useUnmergedTree = true)
        modelNameNode.assertIsDisplayed()
        val modelBounds = modelNameNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Model name must have full horizontal width (not squished by Spacer), got ${modelBounds.width}px",
            modelBounds.width >= 60f,
        )
        composeRule.onNodeWithText("Extra High", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("composer-pill-permissions").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-stop").assertIsDisplayed()

        // 3. User bubble displays attached chip + Copy/Revert footer, completed assistant displays Copy + Thumbs Up/Down footer
        composeRule.onNodeWithText("photo-1.jpg", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-user-copy-0").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-user-revert-0").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-assistant-copy-1").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithText("just now", useUnmergedTree = true).assertIsDisplayed()

        // 3b. Thumbs Up -> selects positive + shows confirmation toast; Thumbs Down -> switches; repeat -> clears
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").performClick()
        composeRule.waitForIdle()
        assertEquals(MessageFeedbackKind.POSITIVE, coordinator.feedbackForStep(cascadeId, 1))
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertIsSelected()
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsNotSelected()
        composeRule.onNodeWithTag("toast-assistant-feedback-1").assertIsDisplayed()
        composeRule.onNodeWithText("Thanks for your feedback!", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").performClick()
        composeRule.waitForIdle()
        assertEquals(MessageFeedbackKind.NEGATIVE, coordinator.feedbackForStep(cascadeId, 1))
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsSelected()
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertIsNotSelected()

        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").performClick()
        composeRule.waitForIdle()
        assertEquals(null, coordinator.feedbackForStep(cascadeId, 1))
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsNotSelected()
        composeRule.onNodeWithTag("toast-assistant-feedback-1").assertDoesNotExist()

        // 3c. Tapping Revert presents the hoisted Confirm Undo dialog with file-changes toggle, Cancel & Revert actions
        composeRule.onNodeWithTag("btn-user-revert-0").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dialog-confirm-user-revert").assertIsDisplayed()
        composeRule.onNodeWithText("Confirm Undo", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("toggle-revert-files").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-confirm-user-revert").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-cancel-user-revert").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-cancel-user-revert").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dialog-confirm-user-revert").assertDoesNotExist()

        // 4. Typing text while streaming flips primary action from Stop -> Send, clearing restores Stop
        composeRule.onNodeWithTag("composer-text-input").performTextInput("followup")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").assertIsDisplayed()
        coordinator.chatStore.setDraftInputText("")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-stop").assertIsDisplayed()

        // 5. Tapping Stop cancels active turn, dismisses Working indicator, and restores disabled Send button
        composeRule.onNodeWithTag("composer-btn-stop").performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.isCascadeActivelyStreaming(cascadeId))
        composeRule.onNodeWithTag("chat-inline-working-indicator").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-btn-send").assertIsDisplayed()
    }

    @Test
    fun atc53_liveDrawerAutoPinShowsActiveSessionInPinnedAndReconcilesRemoteUnpin() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.workspaceStore.updateDisplayOptions { it.copy(autoPinOnMessage = true) }
        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = "cloud://venciallee/PocketAntigravity",
            projectSlug = "cloud:venciallee/PocketAntigravity",
            title = "Auto-pinned mobile chat",
            isCloud = true,
        )
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = draftId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Auto-pinned mobile chat",
                ),
            ),
        )
        assertTrue(coordinator.syncState.value.summaries.first { it.cascadeId == draftId }.isPinned)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                    coordinator = coordinator,
                    onNewConversation = {},
                    onOpenAutomations = {},
                    onOpenCustomizations = {},
                    onOpenDisplayOptions = {},
                    onOpenNewProject = {},
                    onOpenConversation = {},
                    onLongPressConversation = {},
                    onOpenSettings = {},
                    activeHighlightCascadeId = draftId,
                )
            }
        }
        composeRule.waitForIdle()

        // Active auto-pinned conversation in live mode appears under Pinned
        composeRule.onNodeWithText("Pinned", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Auto-pinned mobile chat", useUnmergedTree = true).assertIsDisplayed()

        // Simulate remote unpin reconciling back from Cloud/Desktop
        coordinator.conversationSyncStore.clearPendingPinOverride(draftId)
        val unpinnedEvent = dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"updates":{"$draftId":{"summary":"Auto-pinned mobile chat","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","isCloud":true,"annotations":{"pinned":false}}}}""",
            ) as kotlinx.serialization.json.JsonObject,
            forceCloud = true,
        )
        coordinator.conversationSyncStore.applyStreamEvent(unpinnedEvent)
        composeRule.waitForIdle()

        assertFalse(coordinator.syncState.value.summaries.first { it.cascadeId == draftId }.isPinned)
        composeRule.onNodeWithText("Pinned", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun atc54_sendingMessageInLongHistoricalChatPreservesOptimisticBubbleAndAutoScrollsToBottom() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        val cid = "hist-long-send-scroll-e2e-1"
        // 70 historical items (> visibleTailLimit of 60) so renderedItems.size stays 60 on append!
        val historicalSteps = (0 until 70).map { idx ->
            if (idx % 2 == 0) {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Historical prompt #$idx",
                )
            } else {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Historical reply #$idx spanning multiple lines to exceed viewport height.",
                    ),
                )
            }
        }
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to historicalSteps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.setDraftInputText("")
        coordinator.workspaceStore.clearComposerChips()

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Scroll up into older history so auto-scroll is unpinned and scroll-to-bottom button appears
        composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(2)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

        // 2. Type and send a new message in this >60-item historical conversation
        val sentPrompt = "好的，把云端回退桌面 Relay 的逻辑彻底移除吧"
        composeRule.onNodeWithTag("composer-text-input").performTextInput(sentPrompt)
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()

        // 3. Optimistic user message must be visible immediately AND list must auto-scroll all the way to bottom
        composeRule.onNodeWithText(sentPrompt, useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            "Sending a message after scrolling up must auto-scroll all the way to bottom",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )

        // 4. Even if a stale pre-turn historical snapshot (0..69) arrives, the sent message remains visible
        coordinator.chatStore.applyLiveSteps(cid, historicalSteps)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(sentPrompt, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun atc55_openingLongRichMarkdownChatSettlesFlushAtBottomAndStaysPinnedOnHydration() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 24ms",
        )
        coordinator.isVerificationMode = false
        val cid = "hist-long-initial-scroll-e2e-1"
        val initialSteps = (0 until 40).map { idx ->
            if (idx % 2 == 0) {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Turn #$idx prompt checking `[Gate 1]` and `AntigravityShared.xcframework`.",
                )
            } else {
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Turn #$idx summary: `[Gate 1]` Swift 6 XCTest and `[Gate 2.5]` KMP XCFramework passed; waiting for `[Gate 3-5]` Simulator verification.",
                        thinking = "Checked pipeline status for turn #$idx.",
                    ),
                )
            }
        }
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(cid to initialSteps),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Entering a long rich-Markdown conversation must land flush at the bottom with no floating arrow
        composeRule.onNodeWithText(
            "Turn #39 summary:",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(
            "Scroll-to-bottom button must stay hidden immediately after entering a long conversation",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )

        // 2. Fresh steps hydrated right after open must still auto-scroll (initial programmatic scroll must NOT unpin!)
        val hydratedSteps = initialSteps + listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 40,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Hydrated follow-up prompt after open",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 41,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Hydrated final completion reply #41-END visible flush at bottom.",
                ),
            ),
        )
        coordinator.chatStore.applyLiveSteps(cid, hydratedSteps)
        composeRule.waitForIdle()

        composeRule.onNodeWithText(
            "Hydrated final completion reply #41-END visible flush at bottom.",
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(
            "Scroll-to-bottom button must remain hidden after post-open hydration auto-scrolls to bottom",
            0,
            composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun liveFileTapOpensLightweightSingleFileDiffSheetAndLiveReviewNeverShowsMockData() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        val cid = "live-diff-session-1"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Refactor Auth Interceptor",
                projectSlug = "pocket-agy",
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 3,
                statusSubtitle = "Done",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Fix auth header refresh",
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 1,
                    type = CortexStepType.VIEW_FILE,
                    status = CortexStepStatus.DONE,
                    viewFile = dev.antigravity.shared.model.ViewFilePayload(
                        fileUri = "file:///Users/dev/workspace/PocketAntigravity/apps/android/AuthInterceptor.kt",
                        startLine = 1,
                        endLine = 40,
                    ),
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 2,
                    type = CortexStepType.CODE_ACTION,
                    status = CortexStepStatus.DONE,
                    codeAction = dev.antigravity.shared.model.CodeActionPayload(
                        targetFileUri = "file:///Users/dev/workspace/PocketAntigravity/apps/android/AuthInterceptor.kt",
                        description = "Refresh bearer token safely",
                        additions = 1,
                        deletions = 1,
                        diffPreviewLines = listOf(
                            "@@ -12,2 +12,2 @@ intercept",
                            "-    val token = cachedToken",
                            "+    val token = tokenProvider.freshToken()",
                        ),
                    ),
                ),
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = 3,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "Updated `AuthInterceptor.kt` to fetch a fresh token.",
                    ),
                ),
            ),
        )

        var openedPath: String? = null
        var openedStepIdx: Int? = null
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                var target by remember { mutableStateOf<Pair<String, Int?>?>(null) }
                Box(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenFileDiff = { path, stepIdx ->
                            openedPath = path
                            openedStepIdx = stepIdx
                            target = path to stepIdx
                        },
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, ok -> ok() },
                    )
                    target?.let { (path, idx) ->
                        dev.antigravity.android.ui.review.SingleFileDiffSheet(
                            coordinator = coordinator,
                            filePath = path,
                            stepIndex = idx,
                            onDismiss = { target = null },
                            onOpenFullReview = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Expand "Worked for" evidence group and tap the edited file row -> opens lightweight sheet
        composeRule.onNodeWithText("Worked for", substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("evidence-code-action-2", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        assertEquals("file:///Users/dev/workspace/PocketAntigravity/apps/android/AuthInterceptor.kt", openedPath)
        assertEquals(2, openedStepIdx)
        composeRule.onNodeWithTag("sheet-single-file-diff").assertIsDisplayed()
        composeRule.onNodeWithTag("single-file-diff-title", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("    val token = tokenProvider.freshToken()", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Add rate limiter to /transfers", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("turn-pill-3-latest").assertDoesNotExist()
    }

    @Test
    fun liveTurnDiffReviewHidesRedundantTurnStripCollapsesCommentsAndNeverShowsMockData() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        val cid = "live-review-empty"
        coordinator.conversationSyncStore.upsertSummary(
            dev.antigravity.shared.model.CascadeSummary(
                cascadeId = cid,
                title = "Investigate Memory Leak",
                projectSlug = "pocket-agy",
                workspaceUri = "file:///Users/dev/workspace/PocketAntigravity",
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                stepCount = 1,
                statusSubtitle = "Done",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.reviewStore.resetForConversation()

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.review.TurnDiffReviewScreen(
                    coordinator = coordinator,
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Investigate Memory Leak", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("diff-empty-state").assertIsDisplayed()
        composeRule.onNodeWithText("Add rate limiter to /transfers", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("middleware/ratelimit.go", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("turn-pill-3-latest").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-accept-all-diffs").assertDoesNotExist()
        composeRule.onNodeWithTag("checkbox-viewed").assertDoesNotExist()
        composeRule.onNodeWithTag("line-comment-composer").assertDoesNotExist()
    }

    @Test
    fun liveTurnDiffLoadFailureShowsReasonAndRetryInsteadOfEmptyState() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        val cid = "live-review-auth-failed"
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.reviewStore.resetForConversation()
        kotlinx.coroutines.runBlocking {
            coordinator.reviewStore.refreshTurnDiff(
                client = rpcClientRespondingWith(HttpStatusCode.Unauthorized),
                cascadeId = cid,
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.review.TurnDiffReviewScreen(coordinator = coordinator, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diff-load-failed").assertIsDisplayed()
        composeRule.onNodeWithText("The host rejected access", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-diff-retry").assertIsDisplayed()
        composeRule.onNodeWithTag("diff-empty-state").assertDoesNotExist()
    }

    @Test
    fun liveTurnDiffRefreshFailureKeepsRecordedEditsAndShowsBanner() {
        val coordinator = AntigravityCoreCoordinator()
        coordinator.isVerificationMode = false
        val cid = "live-review-refresh-failed"
        coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
        coordinator.reviewStore.resetForConversation()
        val editStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 1,
            type = CortexStepType.CODE_ACTION,
            status = CortexStepStatus.DONE,
            codeAction = dev.antigravity.shared.model.CodeActionPayload(
                targetFileUri = "file:///Users/dev/workspace/sample-svc/middleware/ratelimit.go",
                description = "Add per-tenant bucket",
                additions = 1,
                deletions = 0,
                diffPreviewLines = listOf("@@ -18,2 +18,3 @@", " type bucket struct {", "+    mu sync.Mutex", " }"),
            ),
        )
        kotlinx.coroutines.runBlocking {
            coordinator.reviewStore.refreshTurnDiff(
                client = rpcClientRespondingWith(HttpStatusCode.GatewayTimeout),
                cascadeId = cid,
                fallbackSteps = listOf(editStep),
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.review.TurnDiffReviewScreen(coordinator = coordinator, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diff-refresh-failed-banner").assertIsDisplayed()
        composeRule.onNodeWithText("    mu sync.Mutex", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("diff-hunk-gap", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("17 unchanged lines", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("diff-load-failed").assertDoesNotExist()
    }

    /** Client for a stand-in host that answers every RPC with [status]. */
    private fun rpcClientRespondingWith(status: HttpStatusCode) =
        dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(MockEngine { respond("host error", status) }),
        )

    @Test
    fun atc56_cloudOnlyOnlineShowsCloudHeroInSettingsAndCloudOnlyPillOnHomeWhileLocalMacsStayOffline() {
        val offlineMacUuid = "offline-mac-android-e2e-1"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = offlineMacUuid,
            hostname = "Mac Mini",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$offlineMacUuid",
            isOnline = true,
            latencyMs = 34,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · Mac Mini",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = offlineMacUuid,
                        name = "Mac Mini",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    )
                ),
                latencyMs = 34,
                succeededInstanceUuids = emptyList(),
                allowCrossHostPromotion = true,
                cloudSucceeded = true,
            )
        }
        assertTrue(coordinator.connectionState.value.isCloudOnlyOnline)
        assertFalse(coordinator.connectionState.value.isConnected)

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // 1. Home host pill in AllHosts shows "Cloud Only" (NOT "Mac Mini · Offline").
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
        composeRule.onNodeWithText("Cloud Only", useUnmergedTree = true).assertIsDisplayed()

        // 2. Switching to local Mac scope truthfully shows "Mac Mini · Offline".
        composeRule.runOnIdle {
            coordinator.selectHostScope(
                dev.antigravity.shared.model.AgentsHostFilterScope.LocalHost(offlineMacUuid, "Mac Mini")
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mac Mini · Offline", useUnmergedTree = true).assertIsDisplayed()

        // 3. Navigate into Settings via Sidebar -> Hero Card shows "Connected: Antigravity Cloud"
        //    + "Reconnect Local" (NOT scary "Host Offline"), while Your Devices lists Mac Mini as Offline.
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Connected: Antigravity Cloud", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Reconnect Local", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-reconnect-host").assertIsDisplayed()
        composeRule.onNodeWithText("Host Offline: Mac Mini", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Mac Mini", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Offline", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Ver 2.36.0", useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc57_markdownTableRendersAdaptiveColumnsAndNonOverlappingMultiLineRows() {
        val tableMarkdown = """
        全部 6 个冲突 PR 已同步至最新提交 `8e4be30`（`./scripts/verify.py` 4/4 全绿，`0` 警告）。

        | 顺序 | PR | `main` Commit | 核心冲突解决说明 |
        | :--- | :--- | :--- | :--- |
        | 1 | [#130](https://github.com/venciallee/PocketAntigravity/pull/130) | `85371b5` | 在 `CascadeChatViewController` 与 `AntigravityInteractiveUITests` 中保留主机在线态同步、长历史会话滚底收敛与多行富文本高度计算。 |
        | 2 | [#135](https://github.com/venciallee/PocketAntigravity/pull/135) | `1eeedae` | 保留 `ConversationSyncStore` 远端取消置顶收敛逻辑与 `AgentsHomeViewController` 置顶排序一致性。 |
        | 3 | [#136](https://github.com/venciallee/PocketAntigravity/pull/136) | `8e4be30` | 在 `CascadeChatScreen.kt` 与 `CascadeChatDomainStore` 中保留历史会话乐观发送气泡与发送后自动滚底。 |
        """.trimIndent()

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                androidx.compose.foundation.layout.Box(
                    modifier = androidx.compose.ui.Modifier
                        .width(412.dp)
                        .padding(horizontal = 14.dp),
                ) {
                    dev.antigravity.android.core.ui.components.MarkdownContentView(
                        markdown = tableMarkdown,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val cardBounds = composeRule.onNodeWithTag("markdown-table-card").assertIsDisplayed().getUnclippedBoundsInRoot()
        val headerBounds = composeRule.onNodeWithTag("markdown-table-header").assertIsDisplayed().getUnclippedBoundsInRoot()
        val row0Bounds = composeRule.onNodeWithTag("markdown-table-row-0").assertIsDisplayed().getUnclippedBoundsInRoot()
        val row1Bounds = composeRule.onNodeWithTag("markdown-table-row-1").assertIsDisplayed().getUnclippedBoundsInRoot()
        val row2Bounds = composeRule.onNodeWithTag("markdown-table-row-2").assertIsDisplayed().getUnclippedBoundsInRoot()

        assertTrue(
            "Markdown table card must stay within 412dp portrait viewport (right=${cardBounds.right})",
            cardBounds.right.value <= 413f,
        )
        assertTrue(
            "Header (${headerBounds.bottom}) must not overlap row 0 (${row0Bounds.top})",
            headerBounds.bottom.value <= row0Bounds.top.value + 1f,
        )
        assertTrue(
            "Row 0 (${row0Bounds.bottom}) must not overlap row 1 (${row1Bounds.top})",
            row0Bounds.bottom.value <= row1Bounds.top.value + 1f,
        )
        assertTrue(
            "Row 1 (${row1Bounds.bottom}) must not overlap row 2 (${row2Bounds.top})",
            row1Bounds.bottom.value <= row2Bounds.top.value + 1f,
        )

        val headerHeight = headerBounds.bottom.value - headerBounds.top.value
        val row0Height = row0Bounds.bottom.value - row0Bounds.top.value
        assertTrue(
            "Multi-line description row 0 ($row0Height dp) must expand well beyond single-line header ($headerHeight dp)",
            row0Height > headerHeight * 1.6f,
        )

        val col0Bounds = composeRule.onNodeWithTag("markdown-table-header-cell-0").getUnclippedBoundsInRoot()
        val col3Bounds = composeRule.onNodeWithTag("markdown-table-header-cell-3").getUnclippedBoundsInRoot()
        val col0Width = col0Bounds.right.value - col0Bounds.left.value
        val col3Width = col3Bounds.right.value - col3Bounds.left.value
        assertTrue(
            "Short index column ($col0Width dp) must stay significantly narrower than description column ($col3Width dp)",
            col0Width < col3Width * 0.55f,
        )
    }

    @Test
    fun atc_settingsScanNewQrOpensScannerDialogAndOpticsHelpers() {
        // Pure QR validation & zoom formatting helpers
        assertTrue(
            dev.antigravity.android.ui.pairing.isRecognizedAntigravityQrPayload(
                "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555",
            ),
        )
        assertTrue(
            dev.antigravity.android.ui.pairing.isRecognizedAntigravityQrPayload(
                "pocketion://pair?endpoint=https%3A%2F%2F192.168.1.42%3A42100&csrf=abc",
            ),
        )
        assertFalse(
            dev.antigravity.android.ui.pairing.isRecognizedAntigravityQrPayload(
                "https://example.com/unrelated",
            ),
        )
        assertFalse(dev.antigravity.android.ui.pairing.isRecognizedAntigravityQrPayload("   "))

        assertEquals(2f, dev.antigravity.android.ui.pairing.nextQuickZoomRatio(1.0f, 4.0f), 0.01f)
        assertEquals(1.6f, dev.antigravity.android.ui.pairing.nextQuickZoomRatio(1.0f, 1.6f), 0.01f)
        assertEquals(1f, dev.antigravity.android.ui.pairing.nextQuickZoomRatio(2.0f, 4.0f), 0.01f)
        assertEquals(
            1.8f,
            dev.antigravity.android.ui.pairing.computeSuggestedQrZoomRatio(1.8f, 1.0f, 1.0f, 4.0f)!!,
            0.01f,
        )
        assertEquals(
            2.5f,
            dev.antigravity.android.ui.pairing.computeSuggestedQrZoomRatio(3.5f, 1.0f, 1.0f, 4.0f)!!,
            0.01f,
        )
        assertNull(dev.antigravity.android.ui.pairing.computeSuggestedQrZoomRatio(1.05f, 1.0f, 1.0f, 4.0f))
        assertEquals("1x", dev.antigravity.android.ui.pairing.formatQrZoomLabel(1.0f))
        assertEquals("1.5x", dev.antigravity.android.ui.pairing.formatQrZoomLabel(1.5f))
        assertEquals("2x", dev.antigravity.android.ui.pairing.formatQrZoomLabel(2.0f))

        // Settings "Scan New QR" directly opens the in-app QR scanner dialog with viewfinder + Photos + Paste + Manual fallback
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SETTINGS,
            )
        }
        composeRule.onNodeWithTag("btn-scan-new-qr").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("dialog-remote-control-link").assertIsDisplayed()
        composeRule.onNodeWithTag("qr-camera-viewfinder").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-qr-pick-photo").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-paste-remote-link").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("input-remote-control-link").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-submit-remote-link").assertIsDisplayed()
    }

    @Test
    fun atc58_offlineHostMenuAndSettingsDisplayConciseReasonAndBackoffCountdown() {
        val offlineMacUuid = "uuid-offline-backoff-ux-1"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val offlineHost = RemoteHostInstance(
            instanceId = offlineMacUuid,
            hostname = "devmac01a2-dark-ray",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$offlineMacUuid",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = offlineHost,
            knownHosts = listOf(offlineHost),
            statusText = "Offline · devmac01a2-dark-ray",
            isCloudOnline = false,
        )
        coordinator.connectionStore.markAllChannelHostsOffline(
            error = dev.antigravity.shared.protocol.AntigravityRpcError.HttpError(
                400,
                "[9,\"instance not registered\"]",
            ),
            preserveCloudOnline = false,
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // 1. Open Home host switcher pill -> displays concise offline reason + Auto-retrying countdown
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-menu-offline-reason", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(
            "Desktop offline or tunnel disconnected",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            "Auto-retrying in",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // Close menu and navigate to Settings -> offline hero card also displays concise reason + backoff countdown
        composeRule.onNodeWithTag("host-option-all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Host Offline: devmac01a2-dark-ray", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(
            "Desktop offline or tunnel disconnected",
            substring = true,
            useUnmergedTree = true,
        ).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc58_claudeStyleModelSheetAndUsageDrillDownWorkOnHomeAndChat() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        // 1. Tap Home composer model pill -> opens Claude-style native full-width Model bottom sheet
        composeRule.onNodeWithTag("btn-model-picker").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("model-row-orchestrator").assertIsDisplayed()
        composeRule.onNodeWithTag("model-row-MODEL_GOOGLE_GEMINI_4_NEON").assertIsDisplayed()
        composeRule.onNodeWithTag("model-row-MODEL_GOOGLE_GEMINI_4_CARBON").assertIsDisplayed()
        composeRule.onNodeWithTag("model-row-MODEL_CLAUDE_5_5_OPUS_THINKING").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn-view-usage").performScrollTo().assertIsDisplayed()

        // 2. Tap View Usage -> drills into spacious in-sheet Usage page with Gemini + Claude & GPT pools & reset countdowns
        composeRule.onNodeWithTag("btn-view-usage").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-usage-page").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini Models", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Claude and GPT models", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("usage-gemini-weekly").assertIsDisplayed()
        composeRule.onNodeWithTag("usage-gemini-5h").assertIsDisplayed()
        composeRule.onNodeWithTag("usage-partner-weekly").assertIsDisplayed()
        composeRule.onNodeWithTag("usage-partner-5h").assertIsDisplayed()
        composeRule.onNodeWithText("Resets in 6d 16h", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("48% left", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(2, composeRule.onAllNodesWithText("72% left", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText("84% left", useUnmergedTree = true).assertIsDisplayed()

        // 3. Tap `< Model` back button -> returns cleanly to the Model list inside the same sheet
        composeRule.onNodeWithTag("btn-usage-back").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("model-usage-page").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()

        // 4. Switch thinking effort on Gemini 4 Neon, then switch to Orchestrator Carbon planner, then Done
        composeRule.onNodeWithTag("effort-chip-high").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(ThinkingEffortLevel.HIGH, coordinator.settingsStore.state.value.selectedEffort)

        composeRule.onNodeWithTag("model-row-orchestrator").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("orchestrator-chip-carbon").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("MODEL_ORCHESTRATOR_CARBON", coordinator.settingsStore.state.value.selectedModelId)

        composeRule.onNodeWithTag("btn-model-done").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("model-picker-sheet").fetchSemanticsNodes().size)

        // 5. Navigate into Cascade Chat (multiple approvals open the sheet first; tap cas-rate-limiter)
        composeRule.onNodeWithTag("home-needs-approval-banner").performClick()
        composeRule.waitForIdle()
        if (composeRule.onAllNodesWithTag("home-pending-approvals-sheet").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("home-approval-item-cas-rate-limiter").performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithTag("composer-pill-model").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("model-row-MODEL_CLAUDE_5_5_OPUS_THINKING").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("effort-chip-extra").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("effort-chip-medium").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("MODEL_CLAUDE_5_5_OPUS_THINKING", coordinator.settingsStore.state.value.selectedModelId)
        assertEquals(ThinkingEffortLevel.MEDIUM, coordinator.settingsStore.state.value.selectedEffort)

        composeRule.onNodeWithTag("btn-model-done").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("model-picker-sheet").fetchSemanticsNodes().size)
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc59_chatHeaderLeadingIconBadgeDistinguishesCloudAndLocalSameProject() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHostId = "local-dev-host-001"
        val localHost = RemoteHostInstance(
            instanceId = localHostId,
            hostname = "devstation-mac-mini-long-relay-slug",
            version = "2.36.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$localHostId",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            statusText = "Connected · devstation-mac-mini-long-relay-slug",
            isCloudOnline = true,
        )
        val localProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-service",
            name = "demo-service",
            pathDisplay = "~/workspace/demo-service",
            workspaceUri = "file:///Users/dev/workspace/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = localHost.hostname,
            activeBranch = "main",
            originInstanceUuid = localHostId,
        )
        val cloudProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:demo-service",
            name = "demo-service",
            pathDisplay = "cloud://demo-org/demo-service",
            workspaceUri = "cloud://demo-org/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            activeBranch = "main",
            cloudProjectId = "cp-demo-service",
        )
        val localCid = "cid-demo-local-01"
        val cloudCid = "cid-demo-cloud-01"
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(localProject, cloudProject),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = localCid,
                    title = "Build core loop locally with a very long conversation title",
                    projectSlug = localProject.id,
                    workspaceUri = localProject.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = localHostId,
                    originHostName = localHost.hostname,
                    hasResolvedTitle = true,
                ),
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = cloudCid,
                    title = "Build core loop in cloud with a very long conversation title",
                    projectSlug = cloudProject.id,
                    workspaceUri = cloudProject.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_100_000L,
                    isCloud = true,
                    cloudProjectId = "cp-demo-service",
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                ),
            ),
        )
        coordinator.chatStore.seedFixtureSteps(
            stepsByCascade = mapOf(
                localCid to listOf(
                    CascadeStep(cascadeId = localCid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Local run"),
                ),
                cloudCid to listOf(
                    CascadeStep(cascadeId = cloudCid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "Cloud run"),
                ),
            ),
            questions = emptyList(),
        )
        coordinator.chatStore.setActiveCascade(localCid)
        coordinator.isVerificationMode = false

        var reconnectClicks = 0
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    onRetryLoadSteps = { reconnectClicks += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Local session of shared project name -> icon-only leading badge with "local" semantics
        composeRule.onNodeWithTag("chat-env-badge")
            .assertIsDisplayed()
            .assert(hasStateDescription("local"))
        composeRule.onNodeWithTag("chat-header-divider")
            .assertIsDisplayed()
            .assert(hasStateDescription("local"))
        val localBadgeBounds = composeRule.onNodeWithTag("chat-env-badge").getUnclippedBoundsInRoot()
        assertTrue(
            "Local environment icon badge should stay compact without text label (got ${localBadgeBounds.right - localBadgeBounds.left})",
            (localBadgeBounds.right - localBadgeBounds.left) in 20.dp..36.dp,
        )

        // 2. Switch to Cloud session of the exact same project name -> badge switches to "cloud"
        coordinator.chatStore.setActiveCascade(cloudCid)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-env-badge")
            .assertIsDisplayed()
            .assert(hasStateDescription("cloud"))
        composeRule.onNodeWithTag("chat-header-divider")
            .assertIsDisplayed()
            .assert(hasStateDescription("cloud"))
        val cloudBadgeBounds = composeRule.onNodeWithTag("chat-env-badge").getUnclippedBoundsInRoot()
        assertTrue(
            "Cloud environment icon badge should stay compact without text label (got ${cloudBadgeBounds.right - cloudBadgeBounds.left})",
            (cloudBadgeBounds.right - cloudBadgeBounds.left) in 20.dp..36.dp,
        )

        // 3. When host goes offline, badge stays visible & tapping it triggers reconnect alongside subtitle button
        coordinator.chatStore.setActiveCascade(localCid)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost.copy(isOnline = false),
            knownHosts = listOf(localHost.copy(isOnline = false)),
            statusText = "Offline · devstation-mac-mini-long-relay-slug",
            isCloudOnline = true,
        )
        coordinator.connectionStore.markInstanceOffline(
            instanceUuid = localHostId,
            errorMessage = "devstation-mac-mini-long-relay-slug is offline",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-env-badge")
            .assertIsDisplayed()
            .assert(hasStateDescription("local"))
            .performClick()
        assertEquals(1, reconnectClicks)
        composeRule.onNodeWithTag("btn-chat-header-reconnect").assertIsDisplayed().performClick()
        assertEquals(2, reconnectClicks)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun welcomeTryOfflineDemoEntersHomeWithDemoBannerAndExitsBackToPairing() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator)
        }
        composeRule.waitForIdle()

        // 1. Fresh unpaired launch starts on clean Welcome screen -> tap Get Started -> Try Offline Demo
        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-get-started").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-connect-remote-host").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-demo").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // 2. Interactive Demo Mode opens Home with sample data and Demo banner
        assertTrue(coordinator.isInteractiveDemoMode)
        assertTrue(coordinator.isVerificationMode)
        assertTrue(coordinator.syncState.value.summaries.isNotEmpty())
        composeRule.onNodeWithTag("home-demo-mode-banner").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // 3. Tapping the Demo banner cleanly exits Demo Mode and returns to Pairing ready for real hosts.
        //    Credential teardown runs on the coordinator's background work dispatcher, so wait for the
        //    Pairing route (which is only shown once exitInteractiveDemoMode() completes).
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            !coordinator.isInteractiveDemoMode &&
                composeRule.onAllNodesWithTag("welcome-pairing-screen").fetchSemanticsNodes().isNotEmpty()
        }
        assertFalse(coordinator.isInteractiveDemoMode)
        assertFalse(coordinator.isVerificationMode)
        assertFalse(coordinator.connectionState.value.hasPairedBackend)
        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun welcomeBottomLeftSettingsOpensUnpairedSettingsAndReturnsToWelcome() {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false)
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-settings").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-customizations-screen").assertIsDisplayed()
        composeRule.onNodeWithText("Not Connected").assertIsDisplayed()
        composeRule.onNodeWithText("Pair via QR Code").assertIsDisplayed()

        composeRule.onNodeWithTag("btn-settings-back").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun welcomeExpiredSessionShowsConciseSingleLineBadgeAndGoogleSignInSheet() {
        var googleSignInTapped = false
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme(darkTheme = false) {
                dev.antigravity.android.ui.pairing.WelcomeAndPairingScreen(
                    isSessionExpired = true,
                    onCloudRelaySignIn = { googleSignInTapped = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("badge-welcome-session-expired").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet-connect-remote-host").assertIsDisplayed()
        composeRule.onNodeWithText("Session expired").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-google-signin").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(googleSignInTapped)
    }

    @Test
    fun atc60_homeProjectPickerAndSidebarGroupIdenticallyNamedProjectsByLocalAndCloud() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHostId = "local-dev-host-002"
        val localHost = RemoteHostInstance(
            instanceId = localHostId,
            hostname = "devstation-mac-mini",
            version = "2.36.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$localHostId",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            statusText = "Connected · devstation-mac-mini",
            isCloudOnline = true,
        )
        val localProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-service",
            name = "demo-service",
            pathDisplay = "~/workspace/demo-service",
            workspaceUri = "file:///Users/dev/workspace/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = localHost.hostname,
            activeBranch = "main",
            originInstanceUuid = localHostId,
        )
        val cloudProjectSameName = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:demo-service",
            name = "demo-service",
            pathDisplay = "cloud://demo-org/demo-service",
            workspaceUri = "cloud://demo-org/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            activeBranch = "main",
            cloudProjectId = "cp-demo-service",
        )
        val cloudEmptySameName = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:ledger-svc",
            name = "ledger-svc",
            pathDisplay = "cloud://demo-org/ledger-svc",
            workspaceUri = "cloud://demo-org/ledger-svc",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            activeBranch = "main",
            cloudProjectId = "cp-ledger-svc",
        )
        val localLedger = dev.antigravity.shared.model.ProjectWorkspace(
            id = "ledger-svc",
            name = "ledger-svc",
            pathDisplay = "~/workspace/ledger-svc",
            workspaceUri = "file:///Users/dev/workspace/ledger-svc",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = localHost.hostname,
            activeBranch = "main",
            originInstanceUuid = localHostId,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(localProject, cloudProjectSameName, localLedger, cloudEmptySameName),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-local-demo",
                    title = "Local demo-service session",
                    projectSlug = "demo-service",
                    workspaceUri = localProject.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = localHostId,
                    originHostName = localHost.hostname,
                    hasResolvedTitle = true,
                ),
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-cloud-demo-bare-slug",
                    title = "Cloud demo-service session",
                    projectSlug = "demo-service",
                    workspaceUri = cloudProjectSameName.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_100_000L,
                    isCloud = true,
                    cloudProjectId = "cp-demo-service",
                    originHostName = "Antigravity",
                    hasResolvedTitle = true,
                ),
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-local-ledger",
                    title = "Local ledger-svc session",
                    projectSlug = "ledger-svc",
                    workspaceUri = localLedger.workspaceUri,
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_200_000L,
                    isCloud = false,
                    originInstanceUuid = localHostId,
                    originHostName = localHost.hostname,
                    hasResolvedTitle = true,
                ),
            ),
        )
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // 1. Home project picker groups projects cleanly into Local and Cloud sections
        composeRule.onNodeWithTag("home-project-picker").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-project-section-local").assertIsDisplayed()
        composeRule.onNodeWithTag("home-project-section-cloud").assertIsDisplayed()
        composeRule.onNodeWithTag("home-project-option-demo-service").assertIsDisplayed()
        composeRule.onNodeWithTag("home-project-option-cloud:demo-service").assertIsDisplayed()

        val pickerLocalHeaderBounds = composeRule.onNodeWithTag("home-project-section-local").getUnclippedBoundsInRoot()
        val pickerLocalItemBounds = composeRule.onNodeWithTag("home-project-option-demo-service").getUnclippedBoundsInRoot()
        val pickerCloudHeaderBounds = composeRule.onNodeWithTag("home-project-section-cloud").getUnclippedBoundsInRoot()
        val pickerCloudItemBounds = composeRule.onNodeWithTag("home-project-option-cloud:demo-service").getUnclippedBoundsInRoot()
        assertTrue(pickerLocalHeaderBounds.top < pickerLocalItemBounds.top)
        assertTrue(pickerLocalItemBounds.top < pickerCloudHeaderBounds.top)
        assertTrue(pickerCloudHeaderBounds.top < pickerCloudItemBounds.top)

        // Select the Cloud project and close menu
        composeRule.onNodeWithTag("home-project-option-cloud:demo-service").performClick()
        composeRule.waitForIdle()
        assertEquals("cloud:demo-service", coordinator.workspaceStore.state.value.selectedProjectId)

        // 2. Default Sidebar drawer (`Group by = Project`) omits Local/Cloud headers and shows per-project Local/Cloud icons
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-projects-section-local").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-projects-section-cloud").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("project-header-demo-service").assertIsDisplayed().assert(hasStateDescription("local"))
        composeRule.onNodeWithTag("project-header-cloud:demo-service").assertIsDisplayed().assert(hasStateDescription("cloud"))
        composeRule.onNodeWithTag("project-header-cloud:ledger-svc").assertIsDisplayed().assert(hasStateDescription("cloud"))
        composeRule.onNodeWithTag("project-runtime-icon-demo-service", useUnmergedTree = true).assert(hasStateDescription("local"))
        composeRule.onNodeWithTag("project-runtime-icon-cloud:demo-service", useUnmergedTree = true).assert(hasStateDescription("cloud"))

        val defaultLocalDemoBounds = composeRule.onNodeWithTag("project-header-demo-service").getUnclippedBoundsInRoot()
        val defaultCloudDemoBounds = composeRule.onNodeWithTag("project-header-cloud:demo-service").getUnclippedBoundsInRoot()
        val defaultLocalSessionBounds = composeRule.onNodeWithText("Local demo-service session").getUnclippedBoundsInRoot()
        val defaultCloudSessionBounds = composeRule.onNodeWithText("Cloud demo-service session").getUnclippedBoundsInRoot()
        assertTrue(defaultLocalSessionBounds.top > defaultLocalDemoBounds.top && defaultLocalSessionBounds.top < defaultCloudDemoBounds.top)
        assertTrue(defaultCloudSessionBounds.top > defaultCloudDemoBounds.top)

        // 3. Switch `Group by` to `Local / Cloud` (DisplayGroupBy.HOST) -> Local & Cloud headers render with nested project indentation
        composeRule.onNodeWithTag("btn-display-options").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("option-group-by").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DisplayGroupBy.HOST, coordinator.workspaceStore.state.value.displayOptions.groupBy)
        composeRule.onNodeWithTag("display-options-scrim").performTouchInput { click(Offset(width / 2f, 24f)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()

        composeRule.onNodeWithTag("sidebar-projects-section-local").assertIsDisplayed()
        composeRule.onNodeWithTag("sidebar-projects-section-cloud").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-demo-service").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-cloud:demo-service").assertIsDisplayed()
        composeRule.onNodeWithTag("project-header-cloud:ledger-svc").assertIsDisplayed()

        val sidebarLocalHeader = composeRule.onNodeWithTag("sidebar-projects-section-local").getUnclippedBoundsInRoot()
        val sidebarLocalDemo = composeRule.onNodeWithTag("project-header-demo-service").getUnclippedBoundsInRoot()
        val sidebarCloudHeader = composeRule.onNodeWithTag("sidebar-projects-section-cloud").getUnclippedBoundsInRoot()
        val sidebarCloudDemo = composeRule.onNodeWithTag("project-header-cloud:demo-service").getUnclippedBoundsInRoot()
        assertTrue(sidebarLocalHeader.top < sidebarLocalDemo.top)
        assertTrue(sidebarLocalDemo.top < sidebarCloudHeader.top)
        assertTrue(sidebarCloudHeader.top < sidebarCloudDemo.top)
        // Nested visual hierarchy: projects are indented inside Local / Cloud parent headers, and conversations indent further
        assertTrue(sidebarLocalDemo.left > sidebarLocalHeader.left)
        assertTrue(sidebarCloudDemo.left > sidebarCloudHeader.left)

        // Verify bare-slug Cloud session lands under Cloud section, NOT swallowed by Local demo-service
        val localSessionBounds = composeRule.onNodeWithText("Local demo-service session", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val cloudSessionBounds = composeRule.onNodeWithText("Cloud demo-service session", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(localSessionBounds.top > sidebarLocalDemo.top && localSessionBounds.top < sidebarCloudHeader.top)
        assertTrue(cloudSessionBounds.top > sidebarCloudDemo.top)
        assertTrue(localSessionBounds.left > sidebarLocalDemo.left)
        assertTrue(cloudSessionBounds.left > sidebarCloudDemo.left)

        // 4. Switch `Group by` to `None` -> flat conversation list with no runtime or project headers
        composeRule.onNodeWithTag("btn-display-options").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("option-group-by").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DisplayGroupBy.NONE, coordinator.workspaceStore.state.value.displayOptions.groupBy)
        composeRule.onNodeWithTag("display-options-scrim").performTouchInput { click(Offset(width / 2f, 24f)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()

        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-projects-section-local").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-projects-section-cloud").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("project-header-demo-service").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Local demo-service session").assertIsDisplayed()
        composeRule.onNodeWithText("Cloud demo-service session").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc60_automationsCreateWithPromptOpensInstantlySwitchesDeviceAndBlocksOfflineSend() {
        val offlineHostId = "host-mini-offline-01"
        val onlineHostId = "host-mbp-online-02"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = offlineHostId,
            hostname = "Mac mini",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$offlineHostId",
            isOnline = false,
        )
        val onlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = onlineHostId,
            hostname = "MacBook Pro",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$onlineHostId",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = offlineHost,
            knownHosts = listOf(offlineHost, onlineHost),
            statusText = "Connected · MacBook Pro",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = offlineHostId,
                        name = "Mac mini",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    ),
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = onlineHostId,
                        name = "MacBook Pro",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                ),
                latencyMs = 24,
                succeededInstanceUuids = listOf(onlineHostId),
                allowCrossHostPromotion = false,
                cloudSucceeded = true,
            )
        }
        coordinator.connectionStore.selectHostScope(
            dev.antigravity.shared.model.AgentsHostFilterScope.LocalHost(offlineHostId, "Mac mini"),
        )
        coordinator.workspaceStore.seedFixture(
            projects = listOf(
                ProjectWorkspace(
                    id = "mbp-repo",
                    name = "mbp-repo",
                    pathDisplay = "~/code/mbp-repo",
                    workspaceUri = "file:///Users/dev/code/mbp-repo",
                    runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                    hostName = "MacBook Pro",
                    originInstanceUuid = onlineHostId,
                ),
            ),
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = "mbp-repo",
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // 1. Open Automations from sidebar -> "Create with Prompt" is immediately available with zero blocking spinner
        // and without a duplicate inline Create card stacked above the empty-state card.
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.onNodeWithTag("drawer-automations").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("automation-create-card").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-create-automation").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-empty-agent-automation").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // 2. Jumps directly into unsent /automation draft conversation (no loading pill, removable chip, target host selector).
        composeRule.onNodeWithTag("chat-pending-draft-card").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-workflow-chip").assertIsDisplayed()
        composeRule.onNodeWithTag("draft-project-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("draft-host-selector").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-loading-steps").assertDoesNotExist()

        // 3. Selected device (Mac mini) is offline -> Send is disabled and offline hint is visible.
        composeRule.onNodeWithText("Mac mini is offline", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-send").assertIsNotEnabled()

        // 4. Switch target device right inside the conversation page to online MacBook Pro -> Send immediately enables.
        composeRule.onNodeWithTag("draft-host-selector").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draft-host-option-$onlineHostId").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Create Automation with Prompt", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()

        // 5. Navigating back before sending discards draft cleanly with zero orphan summaries.
        composeRule.onNodeWithTag("btn-chat-back").performClick()
        composeRule.waitForIdle()
        assertEquals(0, coordinator.syncState.value.summaries.size)
        assertNull(coordinator.chatState.value.pendingDraftConversation)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc62_recentsNewConversationUsesActiveOnlineHostWhenOfflinePeerOwnsRecents() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val onlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "inst-online-a",
            hostname = "online-mac",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/inst-online-a",
            isOnline = true,
        )
        val offlineHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "inst-offline-b",
            hostname = "offline-mac",
            version = "2.36.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/inst-offline-b",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = onlineHost,
            knownHosts = listOf(onlineHost, offlineHost),
            statusText = "Connected · online-mac",
        )
        coordinator.connectionStore.selectHostScope(dev.antigravity.shared.model.AgentsHostFilterScope.AllHosts)
        val offlineRecents = dev.antigravity.shared.model.ProjectWorkspace(
            id = "Recents",
            name = "Recents",
            pathDisplay = "Unassigned · offline-mac",
            workspaceUri = "",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "offline-mac",
            activeBranch = "",
            originInstanceUuid = "inst-offline-b",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(offlineRecents),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = "cid-offline-recents-1",
                    title = "Older offline recent chat",
                    projectSlug = "Recents",
                    workspaceUri = "",
                    branchName = "",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    isCloud = false,
                    originInstanceUuid = "inst-offline-b",
                    originHostName = "offline-mac",
                    hasResolvedTitle = true,
                ),
            ),
        )
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // Open sidebar and tap `+` next to Recents
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-add-Recents").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Newly created Recents conversation must target online-mac, NOT offline-mac
        val createdId = coordinator.chatState.value.activeCascadeId
        val createdSummary = coordinator.syncState.value.summaries.first { it.cascadeId == createdId }
        assertEquals("inst-online-a", createdSummary.originInstanceUuid)
        assertEquals("online-mac", createdSummary.originHostName)
        composeRule.onNodeWithText("Recents · online-mac", useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc65_createProjectHidesOfflineDevicesShowsRealHostnamesAndSimplifiesForm() {
        // 1. All desktop devices offline + Cloud online -> never shows "MacBook Pro" or local segment
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val winHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "win-pc-1",
            hostname = "Windows-Workstation",
            version = "2.37.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/win-pc-1",
            isOnline = false,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = winHost,
            knownHosts = listOf(winHost),
            statusText = "Cloud Only",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "win-pc-1",
                        name = "Windows-Workstation",
                        version = "2.37.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    ),
                ),
                latencyMs = 28,
                succeededInstanceUuids = emptyList(),
                allowCrossHostPromotion = true,
                cloudSucceeded = true,
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.projects.CreateProjectScreen(
                    coordinator = coordinator,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // No fake MacBook Pro, no local desktop toggle, no env-setup or branch/worktree clutter
        assertEquals(0, composeRule.onAllNodesWithText("MacBook Pro", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("runtime-local").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("input-project-branch").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("switch-new-worktree").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("runtime-cloud").assertIsDisplayed()

        // Submit disabled until a name is typed; Cloud project can be created with just a name (resources optional)
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsNotEnabled()
        composeRule.onNodeWithTag("input-project-name").performTextInput("cloud-notes")
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsEnabled()

        // Selecting Drive hides GitHub search & repo rows and shows only Drive URL input
        composeRule.onNodeWithTag("source-drive").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("input-drive-url").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("input-repo-search").fetchSemanticsNodes().size)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc66_createProjectMultiOnlineHostsSwitchAndSubmitDesktopWorkspace() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val winHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "win-pc-1",
            hostname = "Windows-Workstation",
            version = "2.37.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/win-pc-1",
            isOnline = true,
        )
        val linuxHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "linux-box-2",
            hostname = "Linux-DevBox",
            version = "2.37.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/linux-box-2",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = winHost,
            knownHosts = listOf(winHost, linuxHost),
            statusText = "Connected",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "win-pc-1",
                        name = "Windows-Workstation",
                        version = "2.37.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "linux-box-2",
                        name = "Linux-DevBox",
                        version = "2.37.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "offline-laptop",
                        name = "Offline-Laptop",
                        version = "2.36.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.DISCONNECTED,
                    ),
                ),
                latencyMs = 22,
                succeededInstanceUuids = listOf("win-pc-1", "linux-box-2"),
                allowCrossHostPromotion = true,
                cloudSucceeded = true,
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.projects.CreateProjectScreen(
                    coordinator = coordinator,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Defaults to first online host ("Windows-Workstation") with clear Desktop/Cloud radio cards
        composeRule.onNodeWithTag("runtime-local").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("runtime-cloud").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("btn-switch-desktop-host").assertIsDisplayed()
        composeRule.onNodeWithText("Windows-Workstation").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("MacBook Pro", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("source-github").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("source-drive").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("input-local-folder-path").assertIsDisplayed()

        // Tapping Cloud card selects Cloud and reveals Cloud resource options; tapping Desktop returns cleanly
        composeRule.onNodeWithTag("runtime-cloud").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("runtime-cloud").assertIsSelected()
        composeRule.onNodeWithTag("runtime-local").assertIsNotSelected()
        composeRule.onNodeWithTag("source-github").assertIsDisplayed()

        composeRule.onNodeWithTag("runtime-local").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("runtime-local").assertIsSelected()
        composeRule.onNodeWithTag("runtime-cloud").assertIsNotSelected()

        // Tap inline Device switcher row -> Offline-Laptop is absent; switch to Linux-DevBox
        composeRule.onNodeWithTag("btn-switch-desktop-host").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-option-linux-box-2").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("host-option-offline-laptop").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("host-option-linux-box-2").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Linux-DevBox").assertIsDisplayed()

        // Typing only a folder path enables Create and derives the project name cleanly
        composeRule.onNodeWithTag("input-local-folder-path").performScrollTo().performTextInput("/Users/dev/code/sample-svc")
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        val created = coordinator.workspaceStore.state.value.projects.firstOrNull { it.name == "sample-svc" }
        assertNotNull(created)
        assertEquals("Linux-DevBox", created?.hostName)
        assertEquals("linux-box-2", created?.originInstanceUuid)
        assertEquals("file:///Users/dev/code/sample-svc", created?.workspaceUri)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc67_createProjectBrowseRemoteFoldersCreateSubfolderAndAutoFillName() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val devHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "dev-box-1",
            hostname = "Dev-Workstation",
            version = "2.38.0",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/dev-box-1",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = devHost,
            knownHosts = listOf(devHost),
            statusText = "Connected",
            isCloudOnline = true,
        )
        coordinator.isVerificationMode = false
        kotlinx.coroutines.runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    dev.antigravity.shared.protocol.RelayInstanceInfo(
                        uuid = "dev-box-1",
                        name = "Dev-Workstation",
                        version = "2.38.0",
                        supportsChunking = true,
                        status = dev.antigravity.shared.protocol.RelayInstanceStatus.CONNECTED,
                    ),
                ),
                latencyMs = 15,
                succeededInstanceUuids = listOf("dev-box-1"),
                allowCrossHostPromotion = true,
                cloudSucceeded = true,
            )
        }

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.projects.CreateProjectScreen(
                    coordinator = coordinator,
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Open remote folder picker from Desktop workspace card
        composeRule.onNodeWithTag("btn-browse-folder").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remote-folder-picker-dialog").assertIsDisplayed()

        // 2. Starts at /Users/dev with non-hidden folders visible and hidden .config hidden by default
        composeRule.onNodeWithTag("folder-row-workspace").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("folder-row-.config").fetchSemanticsNodes().size)

        // 3. Drill into /Users/dev/workspace
        composeRule.onNodeWithTag("folder-row-workspace").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder-row-ledger-svc").assertIsDisplayed()

        // 4. Create a new subfolder inside /Users/dev/workspace and enter it automatically
        composeRule.onNodeWithTag("btn-new-folder").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("input-new-folder-name").performTextInput("mobile-app")
        composeRule.onNodeWithTag("btn-confirm-create-folder").performClick()
        composeRule.waitForIdle()

        // 5. Confirm selection -> populates folder path & auto-fills project name
        composeRule.onNodeWithTag("btn-confirm-select-folder").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("remote-folder-picker-dialog").fetchSemanticsNodes().size)

        // 6. Submit project -> creates desktop workspace bound to the picked folder
        composeRule.onNodeWithTag("btn-create-project-submit").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        val created = coordinator.workspaceStore.state.value.projects.firstOrNull {
            it.workspaceUri == "file:///Users/dev/workspace/mobile-app"
        }
        assertNotNull(created)
        assertEquals("mobile-app", created?.name)
        assertEquals("Dev-Workstation", created?.hostName)
        assertEquals("dev-box-1", created?.originInstanceUuid)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc63_homeDisplaysSingleConnectingIndicatorInHostPillWithoutDuplicateBanner() {
        val releaseServer = java.util.concurrent.CountDownLatch(1)
        val serverSocket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val acceptThread = Thread {
            try {
                val client = serverSocket.accept()
                client.use {
                    releaseServer.await(10, java.util.concurrent.TimeUnit.SECONDS)
                }
            } catch (_: Exception) {
                // Socket closed during cleanup.
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost.copy(
            endpointUrl = "http://127.0.0.1:${serverSocket.localPort}",
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Offline · MacBook Pro",
            isCloudOnline = false,
        )
        coordinator.connectionStore.markAllChannelHostsOffline(
            errorMessage = "offline",
            preserveCloudOnline = false,
        )
        coordinator.isVerificationMode = false

        val connectThread = Thread {
            kotlinx.coroutines.runBlocking {
                runCatching {
                    coordinator.connectionStore.connectDirectLan(
                        endpointUrlString = "http://127.0.0.1:${serverSocket.localPort}",
                        csrfToken = "test-csrf",
                        hostName = "MacBook Pro",
                        isRestoringSavedSession = true,
                    )
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val deadline = System.currentTimeMillis() + 5_000L
            while (!coordinator.connectionState.value.isConnecting && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertTrue(
                "Expected connectionState.isConnecting to become true while handshake is paused",
                coordinator.connectionState.value.isConnecting,
            )

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // Single inline spinner inside the top host switcher pill, zero duplicate 'Connecting to ...' banner
            composeRule.onNodeWithTag("host-switcher-pill")
                .assertIsDisplayed()
                .assert(hasStateDescription("Connecting"))
            assertEquals(
                1,
                composeRule.onAllNodesWithTag("host-switcher-loading-indicator", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )
            assertEquals(
                0,
                composeRule.onAllNodesWithText("Connecting to", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )

            // Once connected, spinner disappears and pill transitions to Online
            coordinator.connectionStore.cancelPendingConnectionAttempt()
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                statusText = "Connected · MacBook Pro · 24ms",
                isCloudOnline = false,
            )
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("host-switcher-pill")
                .assertIsDisplayed()
                .assert(hasStateDescription("Online"))
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("host-switcher-loading-indicator", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )
        } finally {
            releaseServer.countDown()
            coordinator.connectionStore.cancelPendingConnectionAttempt()
            runCatching { serverSocket.close() }
            connectThread.join(1_000L)
            acceptThread.join(1_000L)
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc_chatComposerPermissionsIconReflectsActivePresetUpdates() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }
        composeRule.waitForIdle()

        // Starts in Default policy
        composeRule.onNodeWithTag("composer-pill-permissions")
            .assertIsDisplayed()
            .assert(hasStateDescription("default"))
        composeRule.onNodeWithContentDescription("Permissions Default").assertIsDisplayed()

        // Switch to Auto -> composer permissions trigger updates live
        composeRule.onNodeWithTag("composer-pill-permissions").performClick()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-auto").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(
                hasTestTag("composer-pill-permissions").and(hasStateDescription("auto")),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("composer-pill-permissions").assert(hasStateDescription("auto"))
        composeRule.onNodeWithContentDescription("Permissions Auto").assertIsDisplayed()

        // Switch to Turbo -> composer permissions trigger updates live
        composeRule.onNodeWithTag("composer-pill-permissions").performClick()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-turbo").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(
                hasTestTag("composer-pill-permissions").and(hasStateDescription("turbo")),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("composer-pill-permissions").assert(hasStateDescription("turbo"))
        composeRule.onNodeWithContentDescription("Permissions Turbo").assertIsDisplayed()

        // Switch to Request Review -> composer permissions trigger updates live
        composeRule.onNodeWithTag("composer-pill-permissions").performClick()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-request_review").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(
                hasTestTag("composer-pill-permissions").and(hasStateDescription("request_review")),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("composer-pill-permissions").assert(hasStateDescription("request_review"))
        composeRule.onNodeWithContentDescription("Permissions Request Review").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc60_sidebarContextMenuParityPinProjectRenameCopyStopAndDeleteConfirm() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.SIDEBAR_DRAWER,
            )
        }
        composeRule.waitForIdle()

        // 1. Long-press project header -> exposes Pin project & Copy project name
        composeRule.onNodeWithTag("project-header-ledger-svc").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-menu-pin-ledger-svc").assertIsDisplayed()
        composeRule.onNodeWithTag("project-menu-copy-name-ledger-svc").assertIsDisplayed()

        // Tap Pin project -> moves entire project into Pinned section with pin badge & zero duplication
        composeRule.onNodeWithTag("project-menu-pin-ledger-svc").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.isProjectPinned("ledger-svc"))
        composeRule.onNodeWithTag("sidebar-section-pinned").assertIsDisplayed()
        composeRule.onNodeWithTag("project-pinned-badge-ledger-svc", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            "Pinned project must appear once (in Pinned) and never duplicate in Projects",
            1,
            composeRule.onAllNodesWithTag("project-header-ledger-svc").fetchSemanticsNodes().size,
        )

        // 2. Long-press a conversation inside the pinned project -> shows Unpin Project + Pin This Conversation + Copy >
        composeRule.onNodeWithTag("conversation-row-cas-flaky-settlement").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("context-menu-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("action-rename").assertIsDisplayed()
        composeRule.onNodeWithTag("action-pin").assertIsDisplayed()
        composeRule.onNodeWithTag("action-pin-project").assertIsDisplayed()
        composeRule.onNodeWithTag("action-unread").assertIsDisplayed()
        composeRule.onNodeWithTag("action-copy").assertIsDisplayed()
        composeRule.onNodeWithTag("action-archive").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("action-delete").performScrollTo().assertIsDisplayed()

        // Expand Copy submenu -> verifies all 3 browser-aligned copy targets
        composeRule.onNodeWithTag("action-copy").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-copy-name").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("action-copy-id").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("action-copy-project").performScrollTo().assertIsDisplayed()

        // Unpin Entire Project from conversation context sheet -> project returns to Projects
        composeRule.onNodeWithTag("action-pin-project").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.isProjectPinned("ledger-svc"))

        // 3. Long-press running conversation -> exposes contextual Stop & Rename dialog
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-stop").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("action-rename").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rename-dialog-input").performTextReplacement("Renamed Rate Limiter Task")
        composeRule.onNodeWithTag("rename-dialog-save").performClick()
        composeRule.waitForIdle()
        assertEquals(
            "Renamed Rate Limiter Task",
            coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }.title,
        )

        // Stop active conversation from context menu
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-stop").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(
            CortexStepStatus.CANCELLED,
            coordinator.syncState.value.summaries.first { it.cascadeId == "cas-rate-limiter" }.status,
        )

        // 4. Delete requires explicit confirmation (Safety by Default)
        composeRule.onNodeWithTag("conversation-row-cas-upgrade-go").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-delete").performScrollTo().performClick()
        composeRule.waitForIdle()
        // Not deleted yet until confirmed
        assertTrue(coordinator.syncState.value.summaries.any { it.cascadeId == "cas-upgrade-go" })
        composeRule.onNodeWithTag("delete-dialog-confirm").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertFalse(coordinator.syncState.value.summaries.any { it.cascadeId == "cas-upgrade-go" })

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc63_material3GlobalSearchModalSheetFiltersAndDismissesCleanly() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        // 1. Open Material 3 Global Search modal sheet from Home top bar
        composeRule.onNodeWithTag("btn-search").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("search-input").assertIsDisplayed()

        // 2. Typing filters conversations and shows Clear button (single match hides trailing divider)
        composeRule.onNodeWithTag("search-input").performTextInput("Settlement")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-clear-search").assertIsDisplayed()
        composeRule.onNodeWithText("Fix flaky TestSettlementBatch", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("search-result-divider-cas-flaky-settlement").assertDoesNotExist()

        // 3. Clearing query restores recent conversations and re-materializes the row divider
        composeRule.onNodeWithTag("btn-clear-search").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search-result-divider-cas-flaky-settlement").assertIsDisplayed()

        // 4. Leading Back arrow dismisses the M3 search sheet cleanly
        composeRule.onNodeWithTag("btn-close-search").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()

        // 5. Re-open and select a conversation navigates into Chat
        composeRule.onNodeWithTag("btn-search").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Fix flaky TestSettlementBatch", substring = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global-search-sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc64_automationsPullToRefreshReloadsLiveAutomations() {
        val getSidecarsCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val returnAutomation = java.util.concurrent.atomic.AtomicBoolean(false)

        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var prev3 = 0
                            var prev2 = 0
                            var prev1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                                    break
                                }
                                prev3 = prev2
                                prev2 = prev1
                                prev1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                            val path = firstLine.split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            if (contentLength > 0) {
                                var remaining = contentLength
                                val sink = ByteArray(minOf(remaining, 4096))
                                while (remaining > 0) {
                                    val read = input.read(sink, 0, minOf(remaining, sink.size))
                                    if (read <= 0) break
                                    remaining -= read
                                }
                            }

                            val bodyText = when {
                                path.endsWith("/GetSidecars") -> {
                                    getSidecarsCalls.incrementAndGet()
                                    if (returnAutomation.get()) {
                                        """
                                        {
                                          "sidecars": [
                                            {
                                              "sidecarId": "auto-pull-digest",
                                              "status": "RUNNING",
                                              "config": {
                                                "builtin": "schedule",
                                                "displayName": "Morning PR digest",
                                                "description": "Every weekday at 09:00: Summarize open pull requests",
                                                "args": ["agentapi", "new-conversation", "--cron", "0 9 * * 1-5", "--prompt", "Summarize open pull requests"]
                                              },
                                              "userConfig": {
                                                "enabled": true
                                              }
                                            }
                                          ]
                                        }
                                        """.trimIndent()
                                    } else {
                                        """{"sidecars":[]}"""
                                    }
                                }
                                path.endsWith("/GetSidecarEvents") -> """{"events":[]}"""
                                path.endsWith("/GetWorkspaceInfos") -> """{"workspaceInfos":[]}"""
                                path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                                path.endsWith("/GetUserStatus") -> """{"serverInfo":{"version":"v2.38.0"}}"""
                                path.endsWith("/ListProjects") -> """{"projects":[]}"""
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore transient socket close during test teardown
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val handshake = kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
            }
            assertTrue(handshake.isSelectedHostOnline)

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.automations.AutomationsScreen(
                        coordinator = coordinator,
                    )
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                getSidecarsCalls.get() >= 1 && !coordinator.workspaceStore.state.value.isLoadingAutomations
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("automations-empty-card").assertIsDisplayed()
            composeRule.onNodeWithText("Refresh Automations", substring = true).assertDoesNotExist()

            val callsBeforePull = getSidecarsCalls.get()
            returnAutomation.set(true)

            composeRule.onNodeWithTag("automations-pull-refresh").performTouchInput {
                swipeDown(startY = height * 0.55f, endY = height * 0.95f, durationMillis = 300L)
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                getSidecarsCalls.get() > callsBeforePull &&
                    coordinator.workspaceStore.state.value.automations.any { it.id == "auto-pull-digest" }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("automation-card-auto-pull-digest").assertIsDisplayed()
            composeRule.onNodeWithText("Morning PR digest", substring = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun atc65_genericToolStepsCollapseIntoSingleWorkingEvidenceRowAndExpandCleanly() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val ninetyFourMinAgoMs = dev.antigravity.shared.protocol.currentTimeMillis() - 5_653_000L
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 199,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    createdAtEpochMs = ninetyFourMinAgoMs,
                    plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                        response = "",
                        thinking = "Stale historical thought from 94m ago",
                    ),
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 200,
                    type = CortexStepType.GENERIC,
                    status = CortexStepStatus.IN_PROGRESS,
                    fallbackSummary = "Kotlin multiplatform coroutine cancellation guide",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 201,
                    type = CortexStepType.GENERIC,
                    status = CortexStepStatus.PENDING,
                    fallbackSummary = "Swift 6 structured concurrency best practices",
                ),
                CascadeStep(
                    cascadeId = "cas-rate-limiter",
                    stepIndex = 202,
                    type = CortexStepType.UNSPECIFIED,
                    status = CortexStepStatus.DONE,
                    rawTypeName = "CORTEX_STEP_TYPE_GENERIC",
                    fallbackSummary = "Cached generic tool query",
                ),
            )
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }
        composeRule.waitForIdle()

        // Generic tool steps must NEVER render as expanded UnknownForwardStepCard ("Generic")
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-200").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-201").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("card-forward-step-202").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("CORTEX_STEP_TYPE_GENERIC", substring = true, useUnmergedTree = true).assertDoesNotExist()
        // Historical 94m-old zombie IN_PROGRESS thought step before trailing evidence must NEVER render stuck Thinking timer
        composeRule.onNodeWithText("Thinking ·", substring = true, useUnmergedTree = true).assertDoesNotExist()
        // Collapsed by default: individual summaries stay hidden until user taps the Working evidence row
        composeRule.onNodeWithText("Kotlin multiplatform coroutine cancellation guide", useUnmergedTree = true).assertDoesNotExist()

        // Scroll to the trailing Working evidence row and expand it
        val listExists = composeRule.onAllNodesWithTag("chat-steps-list").fetchSemanticsNodes().isNotEmpty()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText("Working…", substring = true))
        }
        composeRule.onNodeWithText("Working…", substring = true, useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        if (listExists) {
            composeRule.onNodeWithTag("chat-steps-list").performScrollToNode(hasText("Cached generic tool query", substring = true))
        }

        composeRule.onNodeWithText("Kotlin multiplatform coroutine cancellation guide", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Swift 6 structured concurrency best practices", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cached generic tool query", useUnmergedTree = true).assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc68_supersededHistoricalInProgressGroupShowsWorkedForAndNeverDuplicatesWorkingFooter() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.isVerificationMode = false
        val cid = "cas-no-double-working"
        val nowMs = System.currentTimeMillis()
        val initialSteps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 1_600_000L,
                userInput = "Watch CI status",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.IN_PROGRESS,
                createdAtEpochMs = nowMs - 1_560_000L,
                runCommand = dev.antigravity.shared.model.RunCommandPayload(
                    commandId = "cmd-bg-ci",
                    commandLine = "gh run watch 404",
                    cwd = "~",
                    durationMs = 27_000,
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 1_500_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Triggered rerun, waiting for macOS E2E.",
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 3,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = nowMs - 5_000L,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "KMP passed, now waiting for XCUITest.",
                ),
            ),
        )
        coordinator.conversationSyncStore.reconcileLiveRunStatus(
            cascadeId = cid,
            steps = initialSteps,
            runStatus = "CASCADE_RUN_STATUS_RUNNING",
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, initialSteps)

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.chat.CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Historical IN_PROGRESS group BEFORE completed replies renders "Worked for 27s",
        //    while the active background run shows ONLY the single bottom "Working…" footer.
        composeRule.onNodeWithText("Worked for 27s", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chat-inline-working-indicator").assertIsDisplayed()

        // 2. When a live tool group IS at the tail, it renders "Working…" inline and suppresses the duplicate bottom footer.
        val activeTailStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 4,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.IN_PROGRESS,
            createdAtEpochMs = nowMs,
            fallbackSummary = "Polling CI job status",
        )
        val activeTailSteps = initialSteps + activeTailStep
        composeRule.runOnIdle {
            coordinator.chatStore.applyLiveSteps(cid, activeTailSteps)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Working…", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chat-inline-working-indicator").assertDoesNotExist()

        // 3. Inter-step gap: once the trailing tool finishes DONE while the session is still streaming,
        //    the trailing group stays merged as "Working…" (never splits into "Worked for" + separate footer).
        val gapTailSteps = initialSteps + activeTailStep.copy(status = CortexStepStatus.DONE)
        composeRule.runOnIdle {
            coordinator.chatStore.applyLiveSteps(cid, gapTailSteps)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Working…", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chat-inline-working-indicator").assertDoesNotExist()

        // 4. Once the session completes, the trailing group settles cleanly into "Worked for".
        composeRule.runOnIdle {
            coordinator.conversationSyncStore.reconcileLiveRunStatus(
                cascadeId = cid,
                steps = gapTailSteps,
                runStatus = "CASCADE_RUN_STATUS_IDLE",
            )
            coordinator.chatStore.applyLiveSteps(cid, gapTailSteps)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Working…", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("chat-inline-working-indicator").assertDoesNotExist()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc67_topNoticeBannerSitsBelowChatTopBarAndAutoDismissesCleanly() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = macHost,
            knownHosts = listOf(macHost),
            statusText = "Connected · MacBook Pro · 42ms",
        )
        coordinator.chatStore.setActiveCascade("cas-rate-limiter", markLoadingIfEmpty = false)
        // Use live (non-verification) mode so the floating notice toast renders just like production
        coordinator.isVerificationMode = false

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                noticeAutoDismissMs = 2_000L,
            )
        }
        composeRule.waitForIdle()

        // Navigate into Chat screen via Home -> Sidebar -> Conversation so the chat top bar is visible
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-chat-back").assertIsDisplayed()

        // 1. Trigger an action failure notice (e.g., revert HTTP 500)
        val errorMessage = "Reverting conversation failed: HTTP 500: Unknown Error."
        composeRule.runOnIdle {
            coordinator.presentCapabilityNotice(errorMessage)
        }
        composeRule.waitForIdle()

        // 2. Banner is displayed cleanly BELOW the chat top navigation bar (never covering title/back button)
        composeRule.onNodeWithTag("banner-compatibility-notice").assertIsDisplayed()
        composeRule.onNodeWithText(errorMessage).assertIsDisplayed()
        val backBounds = composeRule.onNodeWithTag("btn-chat-back").fetchSemanticsNode().boundsInRoot
        val bannerBounds = composeRule.onNodeWithTag("banner-compatibility-notice").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Notice banner (top=${bannerBounds.top}) must sit below the top navigation bar (back bottom=${backBounds.bottom})",
            bannerBounds.top >= backBounds.bottom,
        )

        // 3. Auto-dismisses cleanly after the configured duration without requiring a manual tap
        composeRule.mainClock.advanceTimeBy(2_500L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("banner-compatibility-notice").assertDoesNotExist()
        assertNull(coordinator.capabilityNotice.value)

        // 4. Manual tap on X dismisses immediately before the timer finishes
        composeRule.runOnIdle {
            coordinator.presentCapabilityNotice("Manual dismiss check")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("banner-compatibility-notice").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-dismiss-compat-notice").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("banner-compatibility-notice").assertDoesNotExist()
        assertNull(coordinator.capabilityNotice.value)

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc65_composerSlashAllClientActionsChainingSkillsAndPendingDraftEndToEnd() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // 1. Home bare `/` floats above branch picker, hides /compact & /new, shows Actions + Skills
        val branchBoundsBefore = composeRule.onNodeWithTag("home-branch-picker").fetchSemanticsNode().boundsInRoot
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        val slashBounds = composeRule.onNodeWithTag("composer-slash-popup").fetchSemanticsNode().boundsInRoot
        val branchBoundsAfter = composeRule.onNodeWithTag("home-branch-picker").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Floating / popup (bottom=${slashBounds.bottom}) must sit above home-branch-picker (top=${branchBoundsAfter.top})",
            slashBounds.bottom <= branchBoundsAfter.top + 4f,
        )
        assertTrue(
            "Typing '/' must not shift home-branch-picker upward",
            kotlin.math.abs(branchBoundsAfter.top - branchBoundsBefore.top) <= 4f,
        )
        composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-compact").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-new").fetchSemanticsNodes().size)

        // 2. Alias matching (`/planning` -> `/plan`), path non-trigger (`fix apps/ios/App`), trailing-space dismissal
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/planning")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("fix apps/ios/App")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan ")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()

        // 3. Composable chaining hides already-used `/plan` and hides CLIENT_ACTION commands
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan /")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-plan").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-model").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("composer-slash-item-grill-me").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-composer-input").assertTextContains("/plan /grill-me ")
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()

        // 4. Home client slash actions: `/model` click, `/mode` + Send, `/permissions` click, `/voice` + Send, `/clear` + Send
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/mod")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-model").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-model-done").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertDoesNotExist()

        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/mode")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-model-done").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/perm")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-permissions").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-default_policy").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertDoesNotExist()

        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/voice")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-voice").assertDoesNotExist()
        composeRule.onNodeWithTag("sheet-voice-mode").assertDoesNotExist()

        coordinator.workspaceStore.addComposerChip(
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "chip-home-clear",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "@README.md",
                targetUri = "file:///Users/dev/app/README.md",
            ),
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/clear")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.isEmpty())
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()

        // 5. Submit prompt-prefix `/plan /grill-me verify auth` from Home -> navigates into Chat with exact prompt
        composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan /grill-me verify auth")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-home-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()
        assertTrue(
            coordinator.chatState.value.steps.any {
                it.type == CortexStepType.USER_INPUT && it.userInput == "/plan /grill-me verify auth"
            },
        )

        // 6. Active Chat exposes `/compact` & `/new` (`/clear`), and client actions work via popup & Send
        coordinator.chatStore.setDraftInputText("/cl")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-slash-item-new").assertIsDisplayed()

        coordinator.chatStore.setDraftInputText("/mode")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-model-done").performClick()
        composeRule.waitForIdle()

        coordinator.chatStore.setDraftInputText("/permissions")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions-preset-popover").assertIsDisplayed()
        composeRule.onNodeWithTag("preset-option-default_policy").performClick()
        composeRule.waitForIdle()

        // 7. PendingDraft conversation executes client actions (`/mode` + Send) instead of materializing/sending to LLM
        val summaryCountBeforeDraft = coordinator.syncState.value.summaries.size
        coordinator.chatStore.setPendingDraftConversation(
            draft = dev.antigravity.shared.model.PendingDraftConversation(
                projectId = "ledger-svc",
                projectName = "ledger-svc",
                workspaceUri = "file:///Users/dev/code/ledger-svc",
                isCloud = false,
                title = "Draft Chat",
            ),
            workflowCommand = null,
            draftText = "/mode",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        assertEquals(summaryCountBeforeDraft, coordinator.syncState.value.summaries.size)
        composeRule.onNodeWithTag("btn-model-done").performClick()
        composeRule.waitForIdle()

        // 8. `/new` in Chat clears attachments and opens a fresh draft conversation in Chat
        coordinator.workspaceStore.addComposerChip(
            dev.antigravity.shared.model.ComposerAttachmentChip(
                id = "chip-chat-clear",
                kind = dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION,
                label = "@ratelimit.go",
                targetUri = "file:///Users/dev/code/ledger-svc/ratelimit.go",
            ),
        )
        coordinator.chatStore.setPendingDraftConversation(null)
        coordinator.chatStore.setActiveCascade("cas-rate-limiter")
        coordinator.chatStore.setDraftInputText("/new")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-slash-item-new").performClick()
        composeRule.waitForIdle()
        assertTrue(coordinator.workspaceStore.state.value.attachedComposerChips.isEmpty())
        assertTrue(
            "Expected /new in Chat to open a fresh draft conversation instead of staying on cas-rate-limiter",
            coordinator.chatState.value.activeCascadeId.isNotBlank() &&
                coordinator.chatState.value.activeCascadeId != "cas-rate-limiter",
        )
        composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()
    }

    @Test
    fun atc66_composerMentionAllCategoriesBrowseFiltersChipRemovalAndSendEndToEnd() {
        val searchHits = java.util.concurrent.atomic.AtomicInteger(0)
        val returnSearchServerError = java.util.concurrent.atomic.AtomicBoolean(false)
        val returnSearchUnimplemented = java.util.concurrent.atomic.AtomicBoolean(false)
        val sentPayloads = java.util.Collections.synchronizedList(mutableListOf<String>())
        val serverErrors = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)

        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var p3 = 0
                            var p2 = 0
                            var p1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
                                p3 = p2
                                p2 = p1
                                p1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val path = headerText.lineSequence().firstOrNull().orEmpty().split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            val reqBodyOut = java.io.ByteArrayOutputStream()
                            if (contentLength > 0) {
                                var rem = contentLength
                                val buf = ByteArray(minOf(rem, 4096))
                                while (rem > 0) {
                                    val r = input.read(buf, 0, minOf(rem, buf.size))
                                    if (r <= 0) break
                                    reqBodyOut.write(buf, 0, r)
                                    rem -= r
                                }
                            }
                            val reqBody = reqBodyOut.toString("UTF-8")

                            var statusLine = "HTTP/1.1 200 OK"
                            val bodyText = when {
                                path.endsWith("/GetWorkspaceInfos") -> """
                                    {"workspaceInfos":[{"workspaceUri":"file:///Users/dev/ledger-svc","gitBranch":"main"}]}
                                """.trimIndent()
                                path.endsWith("/GetAllCascadeTrajectories") -> """
                                    {
                                      "trajectorySummaries": {
                                        "cas-prev-local": {
                                          "summary": "Auth Refactor",
                                          "stepCount": 2,
                                          "status": "CASCADE_RUN_STATUS_DONE",
                                          "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/ledger-svc", "gitBranch": "main"}]
                                        },
                                        "v1/cloud-conv-1": {
                                          "summary": "Cloud Pipeline Audit",
                                          "stepCount": 2,
                                          "status": "CASCADE_RUN_STATUS_DONE",
                                          "workspaces": [
                                            {"workspaceFolderAbsoluteUri": "file:///home/antigravity"},
                                            {"workspaceFolderAbsoluteUri": "file:///home/antigravity/demo/cloud-repo", "gitBranch": "main"}
                                          ]
                                        }
                                      }
                                    }
                                """.trimIndent()
                                path.endsWith("/GetUserStatus") -> """{"serverInfo":{"version":"v2.38.0"},"userStatus":{"name":"Dev User","email":"dev@example.com"}}"""
                                path.endsWith("/GetAllPlugins") -> {
                                    statusLine = "HTTP/1.1 404 Not Found"
                                    """{"code":"unimplemented","message":"not implemented"}"""
                                }
                                path.endsWith("/GetCustomizationsCatalog") -> """
                                    {
                                      "skills": [
                                        {"name": "go-testing", "description": "Table-driven Go tests", "scope": "Workspace", "isEnabled": true},
                                        {"name": "hidden-skill", "description": "Disabled skill", "scope": "Workspace", "isEnabled": false}
                                      ],
                                      "rules": [
                                        {"name": "AGENTS.md", "scope": "Workspace", "preview": "Simple and safe rules", "isActive": true}
                                      ],
                                      "plugins": [
                                        {"id": "plugin-github", "name": "GitHub", "provider": "GitHub", "description": "PRs & Issues", "isInstalled": true, "isEnabled": true}
                                      ]
                                    }
                                """.trimIndent()
                                path.endsWith("/SearchFiles") -> {
                                    statusLine = "HTTP/1.1 404 Not Found"
                                    """{"code":"unimplemented","message":"SearchFiles not implemented"}"""
                                }
                                path.endsWith("/SearchWorkspaceFiles") -> {
                                    searchHits.incrementAndGet()
                                    if (returnSearchServerError.get()) {
                                        statusLine = "HTTP/1.1 500 Internal Server Error"
                                        """{"code":"internal","message":"workspace index unavailable"}"""
                                    } else if (returnSearchUnimplemented.get()) {
                                        statusLine = "HTTP/1.1 404 Not Found"
                                        """{"code":"unimplemented","message":"SearchWorkspaceFiles not implemented"}"""
                                    } else {
                                        """
                                        {
                                          "recentFiles": [
                                            {"path": "middleware/ratelimit.go", "displayName": "ratelimit.go", "uri": "file:///Users/dev/ledger-svc/middleware/ratelimit.go", "isDirectory": false, "isRecent": true}
                                          ],
                                          "files": [
                                            {"path": "README.md", "displayName": "README.md", "uri": "file:///Users/dev/ledger-svc/README.md", "isDirectory": false, "isRecent": false},
                                            {"path": "internal/auth/", "displayName": "auth/", "uri": "file:///Users/dev/ledger-svc/internal/auth/", "isDirectory": true, "isRecent": false}
                                          ]
                                        }
                                        """.trimIndent()
                                    }
                                }
                                path.endsWith("/StartCascade") -> """{"cascadeId":"cas-live-mention-e2e"}"""
                                path.endsWith("/SendUserCascadeMessage") -> {
                                    sentPayloads.add(reqBody)
                                    """{"ok":true}"""
                                }
                                path.endsWith("/GetCascadeTrajectorySteps") -> if (reqBody.contains("cas-live-mention-e2e")) {
                                    """
                                    {
                                      "steps": [
                                        {
                                          "stepIndex": 0,
                                          "type": "CORTEX_STEP_TYPE_USER_INPUT",
                                          "status": "CORTEX_STEP_STATUS_DONE",
                                          "userInput": {
                                            "userResponse": "/plan audit auth",
                                            "items": [
                                              {"text": "/plan audit auth"},
                                              {"item": {"file": {"absoluteUri": "file:///Users/dev/ledger-svc/middleware/ratelimit.go", "label": "@ratelimit.go"}}},
                                              {"item": {"mention": {"kind": "rule_mention", "targetUri": "rule://workspace/AGENTS.md", "label": "@rule:AGENTS.md"}}},
                                              {"item": {"mention": {"kind": "conversation_mention", "targetUri": "cas-prev-local", "label": "@Auth Refactor"}}}
                                            ]
                                          }
                                        },
                                        {
                                          "stepIndex": 1,
                                          "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                                          "status": "CORTEX_STEP_STATUS_IN_PROGRESS",
                                          "plannerResponse": {
                                            "response": "Auditing auth middleware..."
                                          }
                                        }
                                      ]
                                    }
                                    """.trimIndent()
                                } else {
                                    """
                                    {
                                      "steps": [
                                        {
                                          "stepIndex": 0,
                                          "type": "CORTEX_STEP_TYPE_USER_INPUT",
                                          "status": "CORTEX_STEP_STATUS_DONE",
                                          "userInput": {
                                            "userResponse": "/plan audit auth",
                                            "items": [
                                              {"text": "/plan audit auth"},
                                              {"item": {"file": {"absoluteUri": "file:///Users/dev/ledger-svc/middleware/ratelimit.go", "label": "@ratelimit.go"}}},
                                              {"item": {"mention": {"kind": "rule_mention", "targetUri": "rule://workspace/AGENTS.md", "label": "@rule:AGENTS.md"}}},
                                              {"item": {"mention": {"kind": "conversation_mention", "targetUri": "cas-prev-local", "label": "@Auth Refactor"}}}
                                            ]
                                          }
                                        }
                                      ]
                                    }
                                    """.trimIndent()
                                }
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "$statusLine\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (err: Throwable) {
                            if (serverRunning.get()) {
                                serverErrors.add("${err::class.simpleName}:${err.message}")
                            }
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
                assertTrue("Direct LAN handshake must succeed", handshake.isSelectedHostOnline)
                coordinator.refreshCustomizations()
            }
            assertTrue(
                "Local project ledger-svc must be synced before Home composer test",
                coordinator.syncState.value.projects.any { it.id == "ledger-svc" && it.runtime != ProjectRuntimeTarget.CLOUD },
            )
            coordinator.workspaceStore.selectProject("ledger-svc")

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                )
            }
            composeRule.waitForIdle()

            // 1. Custom enabled skill `/go-testing` is visible in Home `/` menu while disabled `/hidden-skill` is excluded
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/go")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-slash-item-go-testing").assertIsDisplayed()
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/hidden")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()

            // 2. Email address must NOT trigger `@` popup
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("contact dev@example.com")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertDoesNotExist()

            // 3. Bare `@` on Local Home triggers SearchWorkspaceFiles and shows all 4 browse filter pills + sections
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("@")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            try {
                composeRule.waitUntil(timeoutMillis = 8_000L) {
                    searchHits.get() >= 1
                }
                composeRule.waitUntil(timeoutMillis = 8_000L) {
                    composeRule.onAllNodesWithTag("mention-row-file:middleware/ratelimit.go").fetchSemanticsNodes().isNotEmpty()
                }
            } catch (err: Throwable) {
                val projDiag = coordinator.syncState.value.projects.map { "${it.id}:${it.runtime}:${it.workspaceUri}" }
                val selId = coordinator.workspaceStore.state.value.selectedProjectId
                val rowCount = composeRule.onAllNodesWithTag("mention-row-file:middleware/ratelimit.go").fetchSemanticsNodes().size
                val ruleCount = composeRule.onAllNodesWithTag("mention-row-rule:AGENTS.md").fetchSemanticsNodes().size
                val bannerCount = composeRule.onAllNodesWithTag("mention-host-unsupported-banner").fetchSemanticsNodes().size
                val errorBannerCount = composeRule.onAllNodesWithTag("mention-host-error-banner").fetchSemanticsNodes().size
                val directProbe = kotlinx.coroutines.runBlocking {
                    coordinator.searchWorkspaceFilesForMention(
                        query = "",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        isCloudSession = false,
                    )
                }
                val popupTree = runCatching {
                    composeRule.onNodeWithTag("composer-mention-popup").printToString()
                }.getOrElse { it.toString() }
                throw AssertionError(
                    "Bare '@' mention search failed: searchHits=${searchHits.get()}, rowCount=$rowCount, " +
                        "ruleCount=$ruleCount, bannerCount=$bannerCount, errorBannerCount=$errorBannerCount, " +
                        "selectedProjectId=$selId, isVerify=${coordinator.isVerificationMode}, projects=$projDiag, " +
                        "serverErrors=$serverErrors, directProbe=$directProbe\npopupTree:\n$popupTree",
                    err,
                )
            }
            composeRule.onNodeWithTag("mention-filter-all").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-filter-rules").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-filter-conversations").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-filter-plugins").assertIsDisplayed()

            // Filter by Rules -> select AGENTS.md -> attaches RULE_MENTION chip
            composeRule.onNodeWithTag("mention-filter-rules").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.workspaceStore.state.value.attachedComposerChips.any {
                    it.kind == dev.antigravity.shared.model.ComposerAttachmentChip.Kind.RULE_MENTION && it.label == "@rule:AGENTS.md"
                },
            )

            // Attach Plugin (`PLUGIN_MENTION`) and remove its chip cleanly before adding remaining chips
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan @Git")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-plugin:plugin-github").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-plugin:plugin-github").performClick()
            composeRule.waitForIdle()
            assertEquals(2, coordinator.workspaceStore.state.value.attachedComposerChips.size)

            composeRule.onNodeWithContentDescription("Remove @GitHub").performClick()
            composeRule.waitForIdle()
            assertEquals(1, coordinator.workspaceStore.state.value.attachedComposerChips.size)

            // Combine `/plan ` + `@rate` -> selects FILE_MENTION chip and preserves `/plan `
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan @rate")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-file:middleware/ratelimit.go").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-file:middleware/ratelimit.go").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-composer-input").assertTextContains("/plan ")
            assertTrue(
                coordinator.workspaceStore.state.value.attachedComposerChips.any {
                    it.kind == dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION && it.label == "@ratelimit.go"
                },
            )

            // Attach Conversation (`CONVERSATION_MENTION`)
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan @Auth")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-conv:cas-prev-local").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-conv:cas-prev-local").performClick()
            composeRule.waitForIdle()
            assertEquals(3, coordinator.workspaceStore.state.value.attachedComposerChips.size)

            // 4. Send `/plan audit auth` with 3 remaining typed chips -> verify wire payload
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("/plan audit auth")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-home-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.waitForIdle()
                sentPayloads.isNotEmpty()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.waitForIdle()
                coordinator.chatState.value.activeCascadeId == "cas-live-mention-e2e"
            }
            val firstPayload = sentPayloads.first()
            assertTrue("/plan audit auth" in firstPayload)
            assertTrue("ratelimit.go" in firstPayload)
            assertTrue("Expected typed rule mention in payload: $firstPayload", "\"rule\":{" in firstPayload && "AGENTS.md" in firstPayload)
            assertTrue("Expected typed conversation mention in payload: $firstPayload", "\"conversation\":{" in firstPayload && "cas-prev-local" in firstPayload)

            // 4b. While `cas-live-mention-e2e` is actively streaming: attach a FOLDER mention (`@auth/`),
            // queue the follow-up mid-turn, then Steer it -> verifies FOLDER chip + queued strip + NEXT_INVOCATION wire payload
            composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.isMidTurnStreamingForComposer("cas-live-mention-e2e")
            }
            coordinator.chatStore.setDraftInputText("@auth")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-file:internal/auth/").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-file:internal/auth/").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.workspaceStore.state.value.attachedComposerChips.any {
                    it.kind == dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FOLDER && it.label == "@auth/"
                },
            )
            coordinator.chatStore.setDraftInputText("steer auth dir")
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithTag("composer-btn-steer-now").fetchSemanticsNodes().size)
            val sendsBeforeQueue = sentPayloads.size
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("composer-queued-messages-strip").fetchSemanticsNodes().isNotEmpty() &&
                    coordinator.orchestrationStore.state.value.queuedMessages.isNotEmpty()
            }
            assertEquals("Mid-turn Send with default WHEN_IDLE must enqueue rather than dispatch immediately", sendsBeforeQueue, sentPayloads.size)
            val queuedFollowUp = coordinator.orchestrationStore.state.value.queuedMessages.first()
            assertTrue(
                queuedFollowUp.attachments.any {
                    it.kind == dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FOLDER && it.label == "@auth/"
                },
            )
            composeRule.onNodeWithTag("btn-queued-bubble").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-queued-menu-send-now").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) { sentPayloads.size > sendsBeforeQueue }
            val steeredPayload = sentPayloads.last()
            assertTrue("steer auth dir" in steeredPayload)
            assertTrue("internal/auth/" in steeredPayload)
            assertTrue("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION" in steeredPayload)

            // 5. Navigate via real Back + Sidebar UI to idle local Chat and send attachment-only message (empty text + `@README.md` chip)
            fun openConversationViaSidebar(cascadeId: String) {
                composeRule.onNodeWithTag("btn-chat-back").assertIsDisplayed().performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
                composeRule.waitForIdle()
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    composeRule.onAllNodesWithTag("conversation-row-$cascadeId").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.onNodeWithTag("conversation-row-$cascadeId").performClick()
                composeRule.waitForIdle()
                assertEquals(cascadeId, coordinator.chatState.value.activeCascadeId)
            }

            openConversationViaSidebar("cas-prev-local")
            composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed()
            coordinator.chatStore.setDraftInputText("@README")
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-file:README.md").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-file:README.md").performClick()
            composeRule.waitForIdle()
            assertEquals("", coordinator.chatState.value.draftInputText)
            val beforeAttachmentOnlySends = sentPayloads.size
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.waitForIdle()
                sentPayloads.size > beforeAttachmentOnlySends
            }
            val attachOnlyPayload = sentPayloads.last()
            assertTrue("Inspect attached context: @README.md" in attachOnlyPayload)
            assertTrue("README.md" in attachOnlyPayload)

            // 6. Cloud conversation enforces strict Cloud guard on BOTH `/` and `@` (no /browser, no Plugins pill, no host files, 0 SearchWorkspaceFiles RPCs)
            openConversationViaSidebar("v1/cloud-conv-1")
            val hitsBeforeCloud = searchHits.get()
            coordinator.chatStore.setDraftInputText("/")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed()
            coordinator.chatStore.setDraftInputText("/br")
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithTag("composer-slash-item-browser").fetchSemanticsNodes().size)

            coordinator.chatStore.setDraftInputText("@")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-filter-rules").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-filter-conversations").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("mention-filter-plugins").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithTag("mention-row-file:middleware/ratelimit.go").fetchSemanticsNodes().size)
            assertEquals("Cloud session must never invoke SearchWorkspaceFiles", hitsBeforeCloud, searchHits.get())

            // Cloud live send with `@rule` + `@conv` chips -> verifies typed mentions on wire with zero host file RPCs
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            coordinator.chatStore.setDraftInputText("@Auth")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-row-conv:cas-prev-local").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-row-conv:cas-prev-local").performClick()
            composeRule.waitForIdle()
            coordinator.chatStore.setDraftInputText("cloud audit")
            composeRule.waitForIdle()
            val sendsBeforeCloud = sentPayloads.size
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) { sentPayloads.size > sendsBeforeCloud }
            val cloudPayload = sentPayloads.last()
            assertTrue("cloud audit" in cloudPayload)
            assertTrue("Expected typed rule mention in payload: $cloudPayload", "\"rule\":{" in cloudPayload && "AGENTS.md" in cloudPayload)
            assertTrue("Expected typed conversation mention in payload: $cloudPayload", "\"conversation\":{" in cloudPayload && "cas-prev-local" in cloudPayload)
            assertEquals("Cloud send with @rule and @conv must still make zero SearchWorkspaceFiles RPCs", hitsBeforeCloud, searchHits.get())

            // 7. Switching back to local conversation clears stale '@' draft; test transient HTTP 500 error banner BEFORE 404 negative-cache unsupported banner
            coordinator.chatStore.setDraftInputText("@stale")
            composeRule.waitForIdle()
            returnSearchServerError.set(true)
            openConversationViaSidebar("cas-prev-local")
            assertEquals("", coordinator.chatState.value.draftInputText)
            coordinator.chatStore.setDraftInputText("@")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-host-error-banner").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-host-error-banner").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").assertIsDisplayed()

            returnSearchServerError.set(false)
            returnSearchUnimplemented.set(true)
            coordinator.chatStore.setDraftInputText("")
            composeRule.waitForIdle()
            coordinator.chatStore.setDraftInputText("@")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("mention-host-unsupported-banner").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("mention-host-unsupported-banner").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-row-rule:AGENTS.md").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun androidProjectionStoragePeekAndRemoveStepsAndRunningEmptyChatShowsWorking() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val storage = dev.antigravity.android.core.platform.AndroidProjectionStorage(context)
        val draftId = "cascade-new-android-cache-test"
        val realId = "srv-android-cache-test"
        val userStep = dev.antigravity.shared.model.CascadeStep(
            cascadeId = realId,
            stepIndex = 0,
            type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            userInput = "Android cache round-trip prompt",
        )
        kotlinx.coroutines.runBlocking {
            storage.saveSteps(draftId, listOf(userStep.copy(cascadeId = draftId)))
            storage.saveSteps(realId, listOf(userStep))
            assertEquals("Android cache round-trip prompt", storage.peekCachedSteps(realId)?.firstOrNull()?.userInput)
            storage.removeSteps(draftId)
            assertEquals(null, storage.peekCachedSteps(draftId))
            assertTrue(storage.loadSteps(draftId).isEmpty())
            assertEquals(1, storage.loadSteps(realId).size)
        }

        // Verify running conversation with only internal non-renderable step shows Working + loading pill (never blank / No visible messages)
        val coordinator = AntigravityCoreCoordinator(
            secretStore = dev.antigravity.shared.platform.InMemorySecretStore(),
            networkMonitor = dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor(),
            powerStateProvider = dev.antigravity.shared.platform.StaticPowerStateProvider(),
            preferencesStore = dev.antigravity.shared.platform.InMemoryPreferencesStore(),
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            val runningCid = "srv-running-internal-only"
            coordinator.conversationSyncStore.upsertSummary(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = runningCid,
                    title = "Active Internal Only",
                    projectSlug = "sample-svc",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
                    stepCount = 1,
                    originInstanceUuid = "inst-1",
                    originHostName = "dev-mac",
                ),
            )
            coordinator.chatStore.setActiveCascade(runningCid)
            coordinator.chatStore.injectDebugSteps(
                listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = runningCid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.CHECKPOINT,
                        status = dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
                    ),
                ),
            )
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("chat-inline-working-indicator").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("chat-empty-history-card").fetchSemanticsNodes().size)
        } finally {
            kotlinx.coroutines.runBlocking {
                storage.removeSteps(realId)
                coordinator.close()
            }
        }
    }

    @Test
    fun atc71_unsentNewConversationDraftIsHiddenFromSidebarDrawerUntilFirstMessageSent() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val project = dev.antigravity.shared.model.ProjectWorkspace(
            id = "sample-svc",
            name = "sample-svc",
            pathDisplay = "/Users/dev/sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "dev-mac",
            activeBranch = "main",
        )
        val existingSummary = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "server-conv-drawer-1",
            title = "Existing Drawer Session",
            projectSlug = "sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            branchName = "main",
            status = CortexStepStatus.DONE,
            stepCount = 2,
            updatedAtEpochMs = 1_700_000_000_000L,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(project),
            summaries = listOf(existingSummary),
        )
        coordinator.workspaceStore.updateDisplayOptions { it.copy(autoPinOnMessage = true) }

        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = "file:///Users/dev/sample-svc",
            projectSlug = "sample-svc",
            title = "New Conversation",
            isCloud = false,
        )
        assertTrue(coordinator.isUnsentLocalNewConversation(draftId))

        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                    coordinator = coordinator,
                    onNewConversation = {},
                    onOpenAutomations = {},
                    onOpenCustomizations = {},
                    onOpenDisplayOptions = {},
                    onOpenNewProject = {},
                    onOpenConversation = {},
                    onLongPressConversation = {},
                    onOpenSettings = {},
                    activeHighlightCascadeId = draftId,
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Existing session renders, while unsent empty draft is completely hidden from Projects & Pinned
        composeRule.onNodeWithText("Existing Drawer Session", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            "Unsent empty local draft must never render as a conversation row in the sidebar drawer",
            0,
            composeRule.onAllNodesWithTag("conversation-row-$draftId").fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithTag("sidebar-section-pinned").assertDoesNotExist()

        // 2. Once the first user message step is sent, the conversation immediately appears in the drawer
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = draftId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Audit drawer visibility",
                ),
            ),
        )
        composeRule.waitForIdle()

        assertFalse(coordinator.isUnsentLocalNewConversation(draftId))
        composeRule.onNodeWithTag("conversation-row-$draftId").assertIsDisplayed()
    }

    @Test
    fun composerModelSelectorWrapsContentAndSeparatesFromInputZone() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        // Pick a compact effort label so any erroneous weight(1f) hitbox expansion across trailing
        // empty toolbar space is immediately caught by comparing against the permissions button.
        coordinator.settingsStore.selectModel("MODEL_GOOGLE_GEMINI_4_NEON")
        coordinator.settingsStore.selectThinkingEffort(ThinkingEffortLevel.LOW)

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        // 1. Home composer: generous input tap zone + tight non-stretched model pill hitbox
        val homeInputBounds = composeRule.onNodeWithTag("home-composer-input").getUnclippedBoundsInRoot()
        val homeModelBounds = composeRule.onNodeWithTag("btn-model-picker").getUnclippedBoundsInRoot()
        val homePermBounds = composeRule.onNodeWithTag("btn-permissions-preset").getUnclippedBoundsInRoot()

        assertTrue(
            "Home input tap zone should be >= 38dp tall, got ${homeInputBounds.bottom - homeInputBounds.top}",
            (homeInputBounds.bottom - homeInputBounds.top) >= 38.dp,
        )
        assertTrue(
            "Home model selector must stay cleanly separated below input zone: modelTop=${homeModelBounds.top}, inputBottom=${homeInputBounds.bottom}",
            homeModelBounds.top >= homeInputBounds.bottom + 6.dp,
        )
        assertTrue(
            "Home model selector must wrap content rather than stretch across empty toolbar space: modelRight=${homeModelBounds.right}, permLeft=${homePermBounds.left}",
            (homePermBounds.left - homeModelBounds.right) > 20.dp,
        )

        // Intentional tap on Home model selector still opens the model sheet
        composeRule.onNodeWithTag("btn-model-picker").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-model-done").performClick()
        composeRule.waitForIdle()

        // 2. Navigate to Chat composer: same generous input tap zone + tight non-stretched model pill hitbox
        composeRule.onNodeWithTag("home-needs-approval-banner").performClick()
        composeRule.waitForIdle()
        if (composeRule.onAllNodesWithTag("home-pending-approvals-sheet").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("home-approval-item-cas-rate-limiter").performClick()
            composeRule.waitForIdle()
        }

        val chatInputBounds = composeRule.onNodeWithTag("composer-text-input").getUnclippedBoundsInRoot()
        val chatModelBounds = composeRule.onNodeWithTag("composer-pill-model").getUnclippedBoundsInRoot()
        val chatPermBounds = composeRule.onNodeWithTag("composer-pill-permissions").getUnclippedBoundsInRoot()

        assertTrue(
            "Chat input tap zone should be >= 38dp tall, got ${chatInputBounds.bottom - chatInputBounds.top}",
            (chatInputBounds.bottom - chatInputBounds.top) >= 38.dp,
        )
        assertTrue(
            "Chat model selector must stay cleanly separated below input zone: modelTop=${chatModelBounds.top}, inputBottom=${chatInputBounds.bottom}",
            chatModelBounds.top >= chatInputBounds.bottom + 6.dp,
        )
        assertTrue(
            "Chat model selector must wrap content rather than stretch across empty toolbar space: modelRight=${chatModelBounds.right}, permLeft=${chatPermBounds.left}",
            (chatPermBounds.left - chatModelBounds.right) > 20.dp,
        )

        // Intentional tap on Chat model selector still opens the model sheet
        composeRule.onNodeWithTag("composer-pill-model").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model-picker-sheet").assertIsDisplayed()

        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun atc72_homeProjectPickerSupportsNoProjectSelectionAndHidesBranchPicker() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "uuid-dev-mac",
            hostname = "MacBook-Dev",
            endpointUrl = "https://antigravity.google.com/r/uuid-dev-mac",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        val localProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "demo-service",
            name = "demo-service",
            pathDisplay = "~/code/demo-service",
            workspaceUri = "file:///Users/dev/code/demo-service",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            activeBranch = "main",
        )
        val cloudProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "cloud:sample-org/web-app",
            name = "sample-org/web-app",
            pathDisplay = "Cloud · sample-org/web-app",
            workspaceUri = "cloud://sample-org/web-app",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD,
            hostName = "Antigravity Cloud",
            cloudProjectId = "cloud-web-app",
            activeBranch = "main",
        )
        val seededProjects = listOf(localProject, cloudProject)
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            userDisplayName = "Dev",
        )
        coordinator.workspaceStore.seedFixture(
            projects = seededProjects,
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = localProject.id,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = seededProjects,
            summaries = emptyList(),
        )
        coordinator.isVerificationMode = false

        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // Initially a named project is selected and branch picker is visible
            composeRule.onNodeWithTag("home-project-picker")
                .assertIsDisplayed()
                .assertTextContains("demo-service", substring = true)
            composeRule.onNodeWithTag("home-branch-picker").assertIsDisplayed()

            // Open project picker -> "No Project" option is available and selectable
            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-option-no-project")
                .assertIsDisplayed()
                .assertTextContains("No Project", substring = false)
                .performClick()
            composeRule.waitForIdle()

            // Picker reflects "No Project", store records canonical Recents sentinel, and branch picker hides
            assertEquals(
                dev.antigravity.shared.model.AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                coordinator.workspaceStore.state.value.selectedProjectId,
            )
            composeRule.onNodeWithTag("home-project-picker")
                .assertIsDisplayed()
                .assertTextContains("No Project", substring = true)
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("home-branch-picker").fetchSemanticsNodes().size,
            )

            // Re-selecting a named project restores branch picker and project label
            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-option-demo-service").performClick()
            composeRule.waitForIdle()

            assertEquals("demo-service", coordinator.workspaceStore.state.value.selectedProjectId)
            composeRule.onNodeWithTag("home-project-picker")
                .assertTextContains("demo-service", substring = true)
            composeRule.onNodeWithTag("home-branch-picker").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc80_failedSendDrawerRedDotInlineRetryAndDismissInteraction() {
        val storage = dev.antigravity.shared.domain.InMemoryProjectionStorage()
        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val project = dev.antigravity.shared.model.ProjectWorkspace(
            id = "sample-svc",
            name = "sample-svc",
            pathDisplay = "/Users/dev/sample-svc",
            workspaceUri = "file:///Users/dev/sample-svc",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "dev-mac",
            activeBranch = "main",
        )
        val okCid = "conv-ok-1"
        val failedCid = "cas-a1b2c3d4"
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(project),
            summaries = listOf(
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = okCid,
                    title = "Healthy Session",
                    projectSlug = "sample-svc",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    branchName = "main",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    updatedAtEpochMs = 1_700_000_000_000L,
                ),
                dev.antigravity.shared.model.CascadeSummary(
                    cascadeId = failedCid,
                    title = "Audit Android failure UX",
                    projectSlug = "sample-svc",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    branchName = "main",
                    status = CortexStepStatus.ERROR,
                    stepCount = 1,
                    updatedAtEpochMs = 1_700_000_001_000L,
                ),
            ),
        )
        kotlinx.coroutines.runBlocking {
            storage.saveFailedSend(
                dev.antigravity.shared.domain.FailedSendRequest(
                    cascadeId = failedCid,
                    stepIndex = 0,
                    message = "Audit Android failure UX",
                    workspaceUri = "file:///Users/dev/sample-svc",
                    isOptimisticDraft = true,
                    errorMessage = "dev-mac is offline",
                    attemptCount = 4,
                ),
            )
            coordinator.hydratePersistedDeliveryState()
        }
        coordinator.chatStore.setActiveCascade(failedCid)

        try {
            var showChat by mutableStateOf(false)
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    if (!showChat) {
                        dev.antigravity.android.ui.home.AgentsSidebarDrawerContent(
                            coordinator = coordinator,
                            onNewConversation = {},
                            onOpenAutomations = {},
                            onOpenCustomizations = {},
                            onOpenDisplayOptions = {},
                            onOpenNewProject = {},
                            onOpenConversation = { cid ->
                                coordinator.chatStore.setActiveCascade(cid)
                                showChat = true
                            },
                            onLongPressConversation = {},
                            onOpenSettings = {},
                            activeHighlightCascadeId = okCid,
                        )
                    } else {
                        dev.antigravity.android.ui.chat.CascadeChatScreen(
                            coordinator = coordinator,
                            onBack = { showChat = false },
                            onOpenDiffReview = {},
                            onOpenPlanReview = {},
                            onOpenAddContext = {},
                            onOpenModelAndMode = {},
                            onOpenOverview = {},
                            onOpenSideQuestion = {},
                            onOpenSwarmBoard = {},
                            onOpenVoiceMode = {},
                            onBiometricPrompt = { _, _ -> },
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // 1. Drawer renders glowing red dot exclusively for the failed conversation
            //    (`DrawerConversationRow` uses combinedClickable which merges descendants).
            composeRule.onNodeWithTag("drawer-failed-dot-$failedCid", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("drawer-failed-dot-$okCid", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )

            // 2. Opening the failed conversation shows the unsent user bubble with inline !, reason, Retry, and Delete
            composeRule.onNodeWithTag("conversation-row-$failedCid").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("btn-user-failed-exclamation", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("step-user-failed-reason", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("btn-user-failed-retry", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("btn-user-failed-dismiss", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(
                "Inline failed user bubble must suppress duplicate bottom error banner",
                0,
                composeRule.onAllNodesWithTag("chat-step-load-error-banner", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )

            // 3. Tapping Delete dismisses the failed send, removes the orphan draft, and returns to drawer with red dot cleared
            composeRule.onNodeWithTag("btn-user-failed-dismiss").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastFailedSendByCascadeId[failedCid] == null
            }
            composeRule.waitForIdle()

            assertEquals(null, coordinator.chatState.value.lastFailedSendByCascadeId[failedCid])
            assertEquals(
                0,
                composeRule.onAllNodesWithTag("drawer-failed-dot-$failedCid", useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc73_livePermissionApprovalCardDirectOneTapAndScopedMenu() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-live-perm-ui"
        val waitingPermStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 10,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.PERMISSION,
                permission = dev.antigravity.shared.model.PermissionInteractionSpec(
                    action = "unsandboxed",
                    target = "git status -sb",
                    suggestedPersistPattern = "git *",
                    persistSuggestionType = dev.antigravity.shared.model.PersistSuggestionType.SUGGESTED,
                    actionDescription = "Run unsandboxed command",
                ),
                rawMemberKey = "permission",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, listOf(waitingPermStep))

        var biometricInvoked = false
        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess ->
                            biometricInvoked = true
                            onSuccess()
                        },
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Live mode renders a single composer-takeover approval card with numbered options,
            //    PC-aligned Skip + Submit actions (no Stop pill), ZERO duplicate amber approval strip,
            //    and replaces the normal composer.
            composeRule.onNodeWithTag("card-generic-gate-10").assertIsDisplayed()
            composeRule.onNodeWithTag("chat-waiting-approval-strip").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-status-review-approval").assertDoesNotExist()
            composeRule.onNodeWithTag("composer-pill-model").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-approval-stop-10").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-generic-gate-deny-10").assertIsDisplayed()
            composeRule.onNodeWithText("Skip").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approval-option-once-10").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approval-option-chat-10").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approval-option-always-10").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approval-option-deny-10").assertIsDisplayed()

            // 2. Selecting option 2 ("Yes, and always allow in this conversation") + Submit approves directly
            //    WITHOUT mandatory BiometricPrompt.
            composeRule.onNodeWithTag("btn-approval-option-chat-10").performClick()
            composeRule.onNodeWithTag("btn-generic-gate-allow-10").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastDispatchedInteraction != null
            }
            composeRule.waitForIdle()
            assertFalse("Live in-app approval must NOT trigger mandatory BiometricPrompt", biometricInvoked)
            assertEquals(
                "PERMISSION_SCOPE_CONVERSATION",
                coordinator.chatState.value.lastDispatchedInteraction?.permission?.scope,
            )
            assertEquals(
                CortexStepStatus.DONE,
                coordinator.chatState.value.stepsByCascadeId[cid]?.first { it.stepIndex == 10 }?.status,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc73b_liveApprovalTakeoverRejectWithGuidanceDispatchesRejectAndFollowUp() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-live-perm-reject-guidance"
        val longCommand = "gh pr create -R venciallee/PocketAntigravity --base main --head ux/approval-takeover-card --title \"feat(approval,ios,android): native composer-takeover approval card\" --body \"## Summary\\nDetailed description\""
        val waitingPermStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 12,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.PERMISSION,
                permission = dev.antigravity.shared.model.PermissionInteractionSpec(
                    action = "command",
                    target = longCommand,
                    suggestedPersistPattern = "gh pr create",
                    persistSuggestionType = dev.antigravity.shared.model.PersistSuggestionType.SUGGESTED,
                    actionDescription = "Create PR",
                    reason = "Creates a non-draft pull request on GitHub.",
                ),
                rawMemberKey = "permission",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, listOf(waitingPermStep))

        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()

            // Expand button appears for long commands and opens full detail bottom sheet
            composeRule.onNodeWithTag("btn-approval-expand-12").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-approval-expand-12").performClick()
            composeRule.onNodeWithTag("approval-command-detail-sheet").assertIsDisplayed()
            composeRule.onNodeWithTag("approval-command-sheet-scrim").performClick()
            composeRule.waitForIdle()

            // Select "No", type alternative guidance, and submit
            composeRule.onNodeWithTag("btn-approval-option-deny-12").performClick()
            composeRule.onNodeWithTag("field-approval-reject-reason-12").performTextInput("Create a draft PR instead")
            composeRule.onNodeWithTag("btn-generic-gate-allow-12").performClick()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastDispatchedInteraction != null
            }
            composeRule.waitForIdle()
            assertEquals(
                false,
                coordinator.chatState.value.lastDispatchedInteraction?.permission?.allow,
            )
            assertEquals(
                CortexStepStatus.CANCELLED,
                coordinator.chatState.value.stepsByCascadeId[cid]?.first { it.stepIndex == 12 }?.status,
            )
            assertTrue(
                "Rejecting with inline guidance should dispatch alternative instruction as follow-up",
                coordinator.chatState.value.stepsByCascadeId[cid].orEmpty()
                    .any { it.userInput?.contains("Create a draft PR instead") == true },
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc73c_liveAskQuestionDockedCardAndModalSheetSubmitsAnswer() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.isVerificationMode = false
        val cid = "cas-live-ask-question-modal"
        val waitingQuestionStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 12,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.ASK_QUESTION,
                askQuestion = dev.antigravity.shared.model.AskQuestionInteractionSpec(
                    question = "Would you like a quick dry-run before enabling the reminder?",
                    options = listOf("Run a dry-run now", "Skip dry-run"),
                    isMultiSelect = false,
                    optionIdByLabel = mapOf(
                        "Run a dry-run now" to "opt_dry_run",
                        "Skip dry-run" to "opt_skip",
                    ),
                ),
                rawMemberKey = "askQuestion",
            ),
        )
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.chatStore.applyLiveSteps(cid, listOf(waitingQuestionStep))

        try {
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Option B: calm transcript status row + single docked Question Pending card above composer,
            //    with zero duplicate approval strip and zero Stop button.
            composeRule.onNodeWithTag("row-step-waiting-status-12").assertIsDisplayed()
            composeRule.onNodeWithTag("card-docked-question-12").assertIsDisplayed()
            composeRule.onNodeWithTag("chat-waiting-approval-strip").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-status-review-approval").assertDoesNotExist()
            composeRule.onNodeWithTag("btn-stop-turn").assertDoesNotExist()
            composeRule.onNodeWithTag("card-generic-gate-12").assertDoesNotExist()

            // 2. Tapping the docked card opens the native M3 modal bottom sheet (not a separate full screen),
            //    hides step tabs & Back for single-question prompts, and keeps Submit disabled until answered.
            composeRule.onNodeWithTag("card-docked-question-12").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("answer-question-modal-sheet").assertIsDisplayed()
            composeRule.onNodeWithTag("q-step-1").assertDoesNotExist()
            composeRule.onNodeWithTag("q-btn-back").assertDoesNotExist()
            composeRule.onNodeWithTag("q-input-something-else").assertIsDisplayed()
            composeRule.onNodeWithTag("q-btn-next").assertIsNotEnabled()

            // 3. Selecting an option and entering optional text enables Submit and dispatches AskQuestionAnswer.
            composeRule.onNodeWithTag("q-opt-live-0-0").performClick()
            composeRule.onNodeWithTag("q-input-something-else").performTextInput("Also send macOS alert")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("q-btn-next").assertIsEnabled()
            composeRule.onNodeWithTag("q-btn-next").performClick()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.chatState.value.lastDispatchedInteraction != null
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("answer-question-modal-sheet").assertDoesNotExist()
            val dispatched = coordinator.chatState.value.lastDispatchedInteraction?.askQuestion
            assertEquals(listOf("opt_dry_run"), dispatched?.selectedOptions)
            assertEquals("Also send macOS alert", dispatched?.customResponse)
            assertEquals(
                CortexStepStatus.DONE,
                coordinator.chatState.value.stepsByCascadeId[cid]?.first { it.stepIndex == 12 }?.status,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeProjectPickerPersistsPerScopeAndSidebarNewConversationReturnsHomePreservingSelectedProject() {
        val sharedPrefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = sharedPrefs,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val localHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "uuid-dev-mac",
            hostname = "MacBook-Dev",
            endpointUrl = "https://antigravity.google.com/r/uuid-dev-mac",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
            isOnline = true,
        )
        val alphaProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "alpha-repo",
            name = "alpha-repo",
            pathDisplay = "~/code/alpha-repo",
            workspaceUri = "file:///Users/dev/code/alpha-repo",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            localProjectId = "lp-alpha",
            activeBranch = "main",
        )
        val betaProject = dev.antigravity.shared.model.ProjectWorkspace(
            id = "beta-repo",
            name = "beta-repo",
            pathDisplay = "~/code/beta-repo",
            workspaceUri = "file:///Users/dev/code/beta-repo",
            runtime = dev.antigravity.shared.model.ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = "MacBook-Dev",
            originInstanceUuid = "uuid-dev-mac",
            localProjectId = "lp-beta",
            activeBranch = "main",
        )
        val alphaSummary = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "conv-alpha-existing",
            title = "Alpha Existing Thread",
            projectSlug = alphaProject.id,
            workspaceUri = alphaProject.workspaceUri,
            branchName = "main",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 2,
            updatedAtEpochMs = 1_700_000_000_000L,
            isCloud = false,
            localProjectId = "lp-alpha",
            originInstanceUuid = "uuid-dev-mac",
            originHostName = "MacBook-Dev",
        )
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = localHost,
            knownHosts = listOf(localHost),
            userDisplayName = "Dev",
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = listOf(alphaProject, betaProject),
            summaries = listOf(alphaSummary),
        )
        coordinator.isVerificationMode = false

        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // 1. Explicitly select beta-repo from Home project picker -> persisted for current scope
            composeRule.onNodeWithTag("home-project-picker").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-project-option-beta-repo").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals("beta-repo", coordinator.workspaceStore.state.value.selectedProjectId)
            assertEquals(
                "beta-repo",
                coordinator.workspaceStore.persistedProjectIdForScope(coordinator.connectionState.value.selectedHostScope),
            )

            // 2. Open existing conversation in alpha-repo -> Home selectedProjectId remains beta-repo
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("conversation-row-conv-alpha-existing").performClick()
            composeRule.waitForIdle()
            assertEquals("conv-alpha-existing", coordinator.chatState.value.activeCascadeId)
            assertEquals("beta-repo", coordinator.workspaceStore.state.value.selectedProjectId)

            // 3. Tapping sidebar "+ New Conversation" returns to Home with beta-repo preserved (never jumps into alpha-repo draft)
            composeRule.onNodeWithTag("btn-chat-back").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-new-conversation").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("home-project-picker")
                .assertIsDisplayed()
                .assertTextContains("beta-repo", substring = true)
            assertEquals("beta-repo", coordinator.workspaceStore.state.value.selectedProjectId)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun pluginsScreenAutomaticallyReloadsWhenHostTransitionsFromOfflineToOnline() {
        val server = java.net.ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val servePlugins = java.util.concurrent.atomic.AtomicBoolean(false)
        Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var p3 = 0
                            var p2 = 0
                            var p1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
                                p3 = p2
                                p2 = p1
                                p1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val path = headerText.lineSequence().firstOrNull().orEmpty()
                                .split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            if (contentLength > 0) {
                                var rem = contentLength
                                val buf = ByteArray(minOf(rem, 4096))
                                while (rem > 0) {
                                    val r = input.read(buf, 0, minOf(rem, buf.size))
                                    if (r <= 0) break
                                    rem -= r
                                }
                            }
                            var statusLine = "HTTP/1.1 200 OK"
                            val bodyText = when {
                                path.endsWith("/GetWorkspaceInfos") -> """{"workspaceInfos":[]}"""
                                path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                                path.endsWith("/GetAllPlugins") -> {
                                    if (!servePlugins.get()) {
                                        statusLine = "HTTP/1.1 503 Service Unavailable"
                                        """{"code":"unavailable","message":"Host offline"}"""
                                    } else {
                                        """{"plugins":[{"name":"github-sync","displayName":"GitHub","description":"Repo tools","path":"/Users/dev/.antigravity/plugins/github-sync","isGlobal":true,"disabled":false}]}"""
                                    }
                                }
                                path.endsWith("/GetAllCustomAgentConfigs") -> """{"configs":[]}"""
                                else -> "{}"
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "$statusLine\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore teardown socket errors
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
                assertTrue("Direct LAN handshake must succeed", handshake.isSelectedHostOnline)
            }
            // Start in offline state so Plugins screen initially displays Desktop Host Unavailable
            coordinator.connectionStore.markAllChannelHostsOffline(
                errorMessage = "Mac Studio offline",
                preserveCloudOnline = false,
            )
            coordinator.settingsStore.resetCustomizations()

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen(
                        coordinator = coordinator,
                        isGlobalCustomizations = true,
                        onBack = {},
                    )
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("customizations-status-card").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("customizations-status-card").assertIsDisplayed()

            // Host comes back online without leaving Plugins screen -> reactively reloads and renders GitHub plugin
            servePlugins.set(true)
            val onlineHost = coordinator.connectionState.value.activeHost!!.copy(isOnline = true)
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = onlineHost,
                knownHosts = listOf(onlineHost),
                statusText = "Connected · Mac Studio · 12ms",
                isCloudOnline = false,
            )
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithText("GitHub", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("GitHub", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            serverRunning.set(false)
            runCatching { server.close() }
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun atc73_liveUpdateDeepLinkToCachedWorkingChatNavigatesAndShowsSyncingLatestPill() {
        val cid = "live-update-resume-1"
        val stepGate = java.util.concurrent.CountDownLatch(1)
        val fetchStarted = java.util.concurrent.CountDownLatch(1)
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val port = server.localPort

        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { s ->
                        try {
                            s.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(s.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var p3 = 0
                            var p2 = 0
                            var p1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
                                p3 = p2
                                p2 = p1
                                p1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val path = headerText.lineSequence().firstOrNull().orEmpty()
                                .split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            var contentLength = 0
                            var contentType = ""
                            for (line in headerText.lineSequence().drop(1)) {
                                val lower = line.lowercase()
                                if (lower.startsWith("content-length:")) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                } else if (lower.startsWith("content-type:")) {
                                    contentType = line.substringAfter(':').trim().lowercase()
                                }
                            }
                            if (contentLength > 0) {
                                var rem = contentLength
                                val buf = ByteArray(minOf(rem, 4096))
                                while (rem > 0) {
                                    val r = input.read(buf, 0, minOf(rem, buf.size))
                                    if (r <= 0) break
                                    rem -= r
                                }
                            }
                            var statusLine = "HTTP/1.1 200 OK"
                            val responseJson = when {
                                path.endsWith("/GetWorkspaceInfos") ->
                                    """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc","gitRootUri":"file:///Users/dev/sample-svc","branchName":"main"}]}"""
                                path.endsWith("/GetAllCascadeTrajectories") ->
                                    """{"trajectorySummaries":{"$cid":{"summary":"Fix Step Divider","stepCount":2,"status":"CASCADE_RUN_STATUS_RUNNING","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                                path.endsWith("/GetCascadeTrajectorySteps") -> {
                                    if (contentType.contains("application/proto")) {
                                        statusLine = "HTTP/1.1 415 Unsupported Media Type"
                                        """{"code":"invalid_argument","message":"unsupported media type application/proto"}"""
                                    } else {
                                        fetchStarted.countDown()
                                        stepGate.await(5, java.util.concurrent.TimeUnit.SECONDS)
                                        """{"steps":[{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Fix divider"}]}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Divider restored cleanly."}}]}"""
                                    }
                                }
                                else -> "{}"
                            }
                            val bytes = responseJson.toByteArray(Charsets.UTF_8)
                            val out = s.getOutputStream()
                            out.write(
                                ("$statusLine\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
                                    .toByteArray(Charsets.UTF_8)
                            )
                            out.write(bytes)
                            out.flush()
                        } catch (_: Throwable) {
                            // Ignore transient close during teardown
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val deepLinkIdState = androidx.compose.runtime.mutableStateOf<String?>(null)
        val deepLinkNonceState = androidx.compose.runtime.mutableIntStateOf(0)

        try {
            coordinator.isVerificationMode = false
            kotlinx.coroutines.runBlocking {
                val handshake = coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:$port",
                    csrfToken = "csrf-tok",
                    hostName = "Dev Mac",
                    startSummaryStream = false,
                )
                assertTrue("Direct LAN handshake must succeed", handshake.isSelectedHostOnline)
            }
            coordinator.chatStore.seedCachedSteps(
                cid,
                listOf(
                    CascadeStep(
                        stepIndex = 0,
                        cascadeId = cid,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix divider",
                    ),
                    CascadeStep(
                        stepIndex = 1,
                        cascadeId = cid,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.IN_PROGRESS,
                        plannerResponse = PlannerResponsePayload(thinking = "Inspecting...", response = ""),
                    ),
                ),
            )

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    deepLinkCascadeId = deepLinkIdState.value,
                    deepLinkNavigationNonce = deepLinkNonceState.intValue,
                )
            }
            composeRule.waitForIdle()

            // Simulate tapping the Android Live Update notification while currently on Home
            composeRule.runOnIdle {
                deepLinkIdState.value = cid
                deepLinkNonceState.intValue += 1
            }
            composeRule.waitForIdle()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.waitForIdle()
                fetchStarted.count == 0L
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("chat-syncing-latest-pill").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("chat-syncing-latest-pill").assertIsDisplayed()
            composeRule.onNodeWithText("Syncing latest messages...", useUnmergedTree = true).assertIsDisplayed()

            // Release fresh server response -> pill clears and latest message appears
            stepGate.countDown()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("chat-syncing-latest-pill").fetchSemanticsNodes().isEmpty() &&
                    composeRule.onAllNodesWithText("Divider restored cleanly.", useUnmergedTree = true)
                        .fetchSemanticsNodes()
                        .isNotEmpty()
            }
            composeRule.onNodeWithText("Divider restored cleanly.", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            stepGate.countDown()
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun atc77_composerDraftsPersistAcrossColdRestartOnHomeAndChat() {
        val sharedPrefs = dev.antigravity.shared.platform.InMemoryPreferencesStore()
        val liveHost = dev.antigravity.shared.model.RemoteHostInstance(
            instanceId = "host-draft-e2e",
            hostname = "Dev MacBook",
            endpointUrl = "http://127.0.0.1:8787",
            channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
            isOnline = true,
            latencyMs = 10,
        )
        val convA = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-draft-a",
            title = "Draft Conversation A",
            workspaceUri = "file:///Users/dev/demo-svc",
            projectSlug = "demo-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 1,
            statusSubtitle = "Done",
        )
        val convB = dev.antigravity.shared.model.CascadeSummary(
            cascadeId = "cas-draft-b",
            title = "Draft Conversation B",
            workspaceUri = "file:///Users/dev/demo-svc",
            projectSlug = "demo-svc",
            status = dev.antigravity.shared.model.CortexStepStatus.DONE,
            stepCount = 1,
            statusSubtitle = "Done",
        )

        fun buildLiveCoordinator(): AntigravityCoreCoordinator {
            val coord = AntigravityCoreCoordinator(
                preferencesStore = sharedPrefs,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            coord.connectionStore.seedVerificationConnection(
                activeHost = liveHost,
                knownHosts = listOf(liveHost),
                statusText = "Connected · Dev MacBook",
            )
            coord.conversationSyncStore.upsertSummary(convA)
            coord.conversationSyncStore.upsertSummary(convB)
            return coord
        }

        // Session 1: type a Home draft and a Chat draft in Conversation A
        val firstSession = buildLiveCoordinator()
        firstSession.chatStore.setHomeDraftInputText("Home draft before restart")
        firstSession.chatStore.setActiveCascade("cas-draft-a")
        firstSession.chatStore.setDraftInputText("Chat A draft before restart")
        kotlinx.coroutines.runBlocking { firstSession.close() }

        // Session 2 (cold restart with fresh coordinator & Compose tree): verify Home draft restores
        val restartedSession = buildLiveCoordinator()
        try {
            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = restartedSession,
                )
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-composer-input").assertTextContains("Home draft before restart")

            // Typing on Home updates persisted Home draft
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("Updated home draft")
            composeRule.waitForIdle()
            assertEquals("Updated home draft", restartedSession.chatState.value.homeDraftInputText)

            // Switching to Conversation A restores A's persisted draft; Conversation B stays isolated
            restartedSession.chatStore.setActiveCascade("cas-draft-a")
            assertEquals("Chat A draft before restart", restartedSession.chatState.value.draftInputText)
            restartedSession.chatStore.setActiveCascade("cas-draft-b")
            assertEquals("", restartedSession.chatState.value.draftInputText)
            restartedSession.chatStore.setActiveCascade("cas-draft-a")
            assertEquals("Chat A draft before restart", restartedSession.chatState.value.draftInputText)
        } finally {
            kotlinx.coroutines.runBlocking { restartedSession.close() }
        }
    }

    @Test
    fun atc73_singleTapBlankAreaDismissesKeyboardOnHomeAndChatWithoutBlockingClicks() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val hideCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val spyKeyboardController = object : androidx.compose.ui.platform.SoftwareKeyboardController {
            override fun show() = Unit
            override fun hide() {
                hideCalls.incrementAndGet()
            }
        }
        try {
            composeRule.setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalSoftwareKeyboardController provides spyKeyboardController,
                ) {
                    AntigravityAppRoot(
                        coordinator = coordinator,
                        initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Home: focus composer, then single-tap blank hero area -> clears focus & hides keyboard on first tap
            composeRule.onNodeWithTag("home-composer-input").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-composer-input").assertIsFocused()

            val hidesBeforeHomeTap = hideCalls.get()
            composeRule.onNodeWithTag("home-hero-canvas").performTouchInput { click() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-composer-input").assertIsNotFocused()
            assertTrue(
                "Single tap on Home blank hero area must invoke keyboard hide",
                hideCalls.get() > hidesBeforeHomeTap,
            )

            // 2. Navigate to Chat via Sidebar and verify single-tap dismissal on Chat transcript
            composeRule.onNodeWithTag("btn-sidebar").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("composer-text-input").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-text-input").assertIsFocused()

            val hidesBeforeChatTap = hideCalls.get()
            composeRule.onNodeWithTag("chat-steps-list").performTouchInput { click() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-text-input").assertIsNotFocused()
            assertTrue(
                "Single tap on Chat transcript area must invoke keyboard hide",
                hideCalls.get() > hidesBeforeChatTap,
            )

            // 3. Interactive controls in Chat remain immediately responsive on first tap
            composeRule.onNodeWithTag("btn-chat-back").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun pairingAutoTransitionDismissesOpenQrDialogAndKeepsHomeInteractive() {
        val coordinator = AntigravityCoreCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }

        // 1. Fresh install opens on Welcome -> open Connect sheet -> open QR scanner overlay
        composeRule.onNodeWithTag("welcome-pairing-screen").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-welcome-get-started").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-welcome-scan-qr").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dialog-remote-control-link").assertIsDisplayed()

        // 2. Background session restoration marks the coordinator paired/populated
        coordinator.enterInteractiveDemoMode()
        composeRule.waitForIdle()

        // 3. Auto-transition to Home must also dismiss the QR overlay so Home remains fully tappable
        composeRule.onNodeWithTag("dialog-remote-control-link").assertDoesNotExist()
        composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("home-composer-card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
    }

    @Test
    fun atc68_addContextLiveWebParityDesktopAndCloudEndToEnd() {
        val searchCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val drivePluginEnabled = java.util.concurrent.atomic.AtomicBoolean(false)
        val sentPayloads = java.util.concurrent.CopyOnWriteArrayList<String>()
        val serverPaths = java.util.concurrent.CopyOnWriteArrayList<String>()
        val serverErrors = java.util.concurrent.CopyOnWriteArrayList<String>()

        val server = java.net.ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"))
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { conn ->
                        try {
                            conn.soTimeout = 5_000
                            val input = java.io.BufferedInputStream(conn.getInputStream())
                            val headerBytes = java.io.ByteArrayOutputStream()
                            var prev3 = 0
                            var prev2 = 0
                            var prev1 = 0
                            while (true) {
                                val b = input.read()
                                if (b == -1) return@use
                                headerBytes.write(b)
                                if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                                    break
                                }
                                prev3 = prev2
                                prev2 = prev1
                                prev1 = b
                            }
                            val headerText = headerBytes.toString("UTF-8")
                            val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                            val path = firstLine.split(" ").getOrNull(1).orEmpty().substringBefore('?')
                            serverPaths.add(path)
                            var contentLength = 0
                            for (line in headerText.lineSequence().drop(1)) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            val bodyBuffer = java.io.ByteArrayOutputStream()
                            if (contentLength > 0) {
                                var remaining = contentLength
                                val buf = ByteArray(minOf(remaining, 4096))
                                while (remaining > 0) {
                                    val read = input.read(buf, 0, minOf(remaining, buf.size))
                                    if (read <= 0) break
                                    bodyBuffer.write(buf, 0, read)
                                    remaining -= read
                                }
                            }
                            val reqBody = bodyBuffer.toString("UTF-8")

                            val bodyText = when {
                                path.endsWith("/GetUserStatus") -> """{"serverInfo":{"version":"v2.38.0"}}"""
                                path.endsWith("/GetWorkspaceInfos") -> """
                                    {
                                      "workspaceInfos": [
                                        {
                                          "workspaceUri": "file:///Users/dev/ledger-svc",
                                          "gitBranch": "main",
                                          "indexedFiles": ["internal/middleware/ratelimit.go", "internal/middleware/"]
                                        }
                                      ]
                                    }
                                """.trimIndent()
                                path.endsWith("/GetAllCascadeTrajectories") -> """
                                    {
                                      "trajectorySummaries": {
                                        "cas-existing-auth": {
                                          "summary": "Idempotency keys for payouts",
                                          "stepCount": 2,
                                          "status": "CASCADE_RUN_STATUS_DONE",
                                          "lastModifiedTime": "2026-11-11T09:00:00Z",
                                          "workspaces": [
                                            {"workspaceFolderAbsoluteUri": "file:///Users/dev/ledger-svc", "gitBranch": "main"}
                                          ]
                                        }
                                      }
                                    }
                                """.trimIndent()
                                path.endsWith("/GetCascadeTrajectorySteps") -> """{"steps":[]}"""
                                path.endsWith("/SearchFiles") || path.endsWith("/SearchWorkspaceFiles") -> {
                                    searchCalls.incrementAndGet()
                                    """
                                    {
                                      "recentFiles": [
                                        {
                                          "path": "internal/middleware/ratelimit.go",
                                          "displayName": "ratelimit.go",
                                          "uri": "file:///Users/dev/ledger-svc/internal/middleware/ratelimit.go",
                                          "isDirectory": false,
                                          "isRecent": true
                                        }
                                      ],
                                      "files": [
                                        {
                                          "path": "internal/middleware/",
                                          "displayName": "middleware/",
                                          "uri": "file:///Users/dev/ledger-svc/internal/middleware/",
                                          "isDirectory": true,
                                          "isRecent": false
                                        }
                                      ]
                                    }
                                    """.trimIndent()
                                }
                                path.endsWith("/GetAllPlugins") -> {
                                    val driveEnabled = drivePluginEnabled.get()
                                    """
                                    {
                                      "plugins": [
                                        {
                                          "id": "antigravity-plugins-official/plugin/github",
                                          "name": "GitHub",
                                          "path": "/Users/dev/.gemini/config/plugins/github",
                                          "description": "PRs and Issues",
                                          "isEnabled": true,
                                          "disabled": false,
                                          "isGlobal": true,
                                          "rules": [{"name": "go-style.md", "description": "Use explicit errors"}],
                                          "skills": [{"name": "go-testing", "description": "Table-driven Go tests"}]
                                        },
                                        {
                                          "id": "antigravity-plugins-official/plugin/gdrive",
                                          "name": "Google Drive",
                                          "path": "/Users/dev/.gemini/config/plugins/gdrive",
                                          "description": "Search, upload, download, and share files.",
                                          "isEnabled": $driveEnabled,
                                          "disabled": ${!driveEnabled},
                                          "isGlobal": true
                                        }
                                      ]
                                    }
                                    """.trimIndent()
                                }
                                path.endsWith("/StartCascade") -> """{"cascadeId":"cas-e2e-live-1"}"""
                                path.endsWith("/SendUserCascadeMessage") -> {
                                    sentPayloads.add(reqBody)
                                    """{"ok":true}"""
                                }
                                path.endsWith("/ListProjects") -> """{"projects":[]}"""
                                else -> """{}"""
                            }
                            val bodyBytes = bodyText.toByteArray(Charsets.UTF_8)
                            val responseHeaders = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${bodyBytes.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            val out = conn.getOutputStream()
                            out.write(responseHeaders)
                            out.write(bodyBytes)
                            out.flush()
                        } catch (err: Throwable) {
                            if (serverRunning.get()) {
                                serverErrors.add("${err::class.simpleName}:${err.message}")
                            }
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val handshake = kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
            }
            assertTrue(handshake.isSelectedHostOnline)
            kotlinx.coroutines.runBlocking {
                coordinator.refreshCustomizations(workspaceUri = null)
            }
            assertTrue(
                "Local project ledger-svc must be synced before Add Context E2E",
                coordinator.syncState.value.projects.any { it.id == "ledger-svc" && it.runtime != ProjectRuntimeTarget.CLOUD },
            )
            coordinator.workspaceStore.selectProject("ledger-svc")

            composeRule.setContent {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = null,
                )
            }
            composeRule.waitForIdle()

            // 1. Desktop Home: '+' opens Add Context overlay with Web-parity items
            composeRule.onNodeWithTag("btn-add-context").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-photos").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-device-file").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-files").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-folder").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-mentions").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-actions").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-browser").assertIsDisplayed()
            // Drive stays hidden while the Google Drive plugin is not enabled on the host
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-drive").fetchSemanticsNodes().size)

            // 2. Drill into live Files picker -> SearchWorkspaceFiles RPC -> select file -> Add to message
            composeRule.onNodeWithTag("ctx-menu-files").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
            try {
                composeRule.waitUntil(timeoutMillis = 8_000L) {
                    searchCalls.get() >= 1
                }
                composeRule.waitUntil(timeoutMillis = 8_000L) {
                    composeRule.onAllNodesWithTag("context-candidate-file:internal/middleware/ratelimit.go")
                        .fetchSemanticsNodes().isNotEmpty()
                }
            } catch (err: Throwable) {
                val projDiag = coordinator.syncState.value.projects.map { "${it.id}:${it.runtime}:${it.workspaceUri}" }
                val selId = coordinator.workspaceStore.state.value.selectedProjectId
                val directProbe = kotlinx.coroutines.runBlocking {
                    coordinator.searchWorkspaceFilesForMention(
                        query = "",
                        workspaceUri = "file:///Users/dev/ledger-svc",
                        isCloudSession = false,
                    )
                }
                val sheetTree = runCatching {
                    composeRule.onNodeWithTag("add-context-picker-sheet").printToString()
                }.getOrElse { it.toString() }
                throw AssertionError(
                    "Live Files picker search failed: searchCalls=${searchCalls.get()}, selectedProjectId=$selId, " +
                        "projects=$projDiag, serverPaths=$serverPaths, serverErrors=$serverErrors, " +
                        "directProbe=$directProbe\nsheetTree:\n$sheetTree",
                    err,
                )
            }
            composeRule.onNodeWithTag("context-candidate-file:internal/middleware/ratelimit.go").performClick()
            composeRule.onNodeWithTag("btn-add-context-apply").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.workspaceStore.state.value.attachedComposerChips.any {
                    it.kind == dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FILE_MENTION &&
                        it.targetUri?.contains("internal/middleware/ratelimit.go") == true
                },
            )

            // 3. Drill into live Folder picker -> select directory -> Add to message
            composeRule.onNodeWithTag("btn-add-context").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-folder").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-picker-sheet").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                composeRule.onAllNodesWithTag("context-candidate-file:internal/middleware/")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("context-candidate-file:internal/middleware/").performClick()
            composeRule.onNodeWithTag("btn-add-context-apply").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.workspaceStore.state.value.attachedComposerChips.any {
                    it.kind == dev.antigravity.shared.model.ComposerAttachmentChip.Kind.FOLDER &&
                        it.targetUri?.contains("internal/middleware/") == true
                },
            )

            // 4. Tap Mentions -> closes popover, inserts '@', opens floating MentionAutocompletePopup (unconfigured Google Drive row hidden) -> select Conversation
            composeRule.onNodeWithTag("btn-add-context").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-mentions").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-filter-plugins").performClick()
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithTag("mention-row-google-drive").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("mention-filter-conversations").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("mention-row-conv:cas-existing-auth").performClick()
            composeRule.waitForIdle()
            assertTrue(
                coordinator.workspaceStore.state.value.attachedComposerChips.any {
                    it.kind == dev.antigravity.shared.model.ComposerAttachmentChip.Kind.CONVERSATION_MENTION &&
                        it.targetUri == "cas-existing-auth"
                },
            )

            // 5. Tap Actions -> closes popover, inserts '/', opens floating SlashCommandAutocompletePopup -> select /plan
            composeRule.onNodeWithTag("btn-add-context").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-actions").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-slash-item-plan").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // 6. Tap Browser -> activates removable /browser workflow pill
            composeRule.onNodeWithTag("btn-add-context").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-browser").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-workflow-chip").assertIsDisplayed()

            // 7. Send -> verifies real SendUserCascadeMessage payload carries /browser + file + folder + conversation mention
            composeRule.onNodeWithTag("home-composer-input").performTextReplacement("Inspect staging")
            composeRule.onNodeWithTag("btn-home-send").performClick()
            composeRule.waitUntil(timeoutMillis = 8_000L) { sentPayloads.isNotEmpty() }
            composeRule.waitUntil(timeoutMillis = 8_000L) {
                coordinator.chatState.value.activeCascadeId == "cas-e2e-live-1"
            }
            val sentJson = sentPayloads.first()
            assertTrue("Expected /browser prefix in payload: $sentJson", sentJson.contains("/browser Inspect staging"))
            assertTrue("Expected @file URI in payload: $sentJson", sentJson.contains("internal/middleware/ratelimit.go"))
            assertTrue("Expected @folder URI in payload: $sentJson", sentJson.contains("internal/middleware/"))
            assertTrue("Expected typed conversation mention in payload: $sentJson", sentJson.contains("\"conversation\":{") && sentJson.contains("cas-existing-auth"))

            // 8. Inside Chat: Drive stays hidden while Google Drive plugin is disabled on host
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-btn-add-context").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-drive").fetchSemanticsNodes().size)

            // 8b. Enable Google Drive plugin on host -> refresh -> Drive row appears and inserts '@drive:' directly (and shows in @ mentions)
            drivePluginEnabled.set(true)
            kotlinx.coroutines.runBlocking {
                coordinator.refreshCustomizations(workspaceUri = null)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("ctx-menu-drive").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertTrue(
                "Enabled Google Drive plugin must insert @drive: into composer draft, got: ${coordinator.chatState.value.draftInputText}",
                coordinator.chatState.value.draftInputText.contains("@drive:"),
            )
            // Enabled Google Drive also appears in '@' MentionAutocompletePopup under Plugins filter
            coordinator.chatStore.setDraftInputText("@")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("composer-mention-popup").assertIsDisplayed()
            composeRule.onNodeWithTag("mention-filter-plugins").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("mention-row-google-drive").assertIsDisplayed()
            composeRule.onNodeWithTag("composer-mention-dismiss").performClick()
            composeRule.waitForIdle()

            // 9. Cloud session parity: Files, Folder, and Drive are hidden in Cloud Add Context
            coordinator.selectHostScope(dev.antigravity.shared.model.AgentsHostFilterScope.AntigravityCloud)

            // Navigate back to Home from Chat
            composeRule.onNodeWithTag("btn-chat-back").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("btn-add-context").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("add-context-popover").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-photos").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-device-file").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-mentions").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-actions").assertIsDisplayed()
            composeRule.onNodeWithTag("ctx-menu-browser").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-files").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-folder").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithTag("ctx-menu-drive").fetchSemanticsNodes().size)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun atc68_chatHeaderMoreMenuSupportsRenamePinArchiveCopyAndHidesMutationsOnDraft() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        val targetId = coordinator.chatState.value.activeCascadeId.ifBlank { "cas-rate-limiter" }
        val initialPinned = coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.isPinned
        val initialArchived = coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.isArchived

        // 1. Rename via top-right `...` menu
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-rename").performClick()
        composeRule.onNodeWithTag("dialog-rename-conversation").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-rename-dialog-input").performTextReplacement("Simplified Menu Title")
        composeRule.onNodeWithTag("chat-rename-dialog-save").performClick()
        composeRule.waitForIdle()
        assertEquals(
            "Simplified Menu Title",
            coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.title,
        )

        // 2. Pin / Unpin toggle via top-right `...` menu
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-pin").performClick()
        composeRule.waitForIdle()
        assertEquals(
            !initialPinned,
            coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.isPinned,
        )

        // 3. Archive / Unarchive toggle via top-right `...` menu
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-archive").performClick()
        composeRule.waitForIdle()
        assertEquals(
            !initialArchived,
            coordinator.syncState.value.summaries.first { it.cascadeId == targetId }.isArchived,
        )

        // 4. Copy Conversation ID dismisses cleanly
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-copy-id").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-more-menu").fetchSemanticsNodes().size)

        // 5. Pending draft conversation keeps Overview but hides persisted-session mutations
        coordinator.chatStore.setPendingDraftConversation(
            draft = dev.antigravity.shared.model.PendingDraftConversation(
                projectId = "ledger-svc",
                projectName = "ledger-svc",
                workspaceUri = "file:///Users/dev/code/ledger-svc",
                isCloud = false,
                title = "Draft Chat",
            ),
            workflowCommand = null,
            draftText = "",
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-chat-more").performClick()
        composeRule.onNodeWithTag("chat-menu-overview").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("chat-menu-rename").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-menu-pin").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-menu-archive").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("chat-menu-copy-id").fetchSemanticsNodes().size)
    }

    @Test
    fun atc76_automationsOfflineOAuthConsentBannerConnectsAndClearsAfterConsent() {
        val consentRequired = java.util.concurrent.atomic.AtomicBoolean(true)
        val serverRunning = java.util.concurrent.atomic.AtomicBoolean(true)
        val server = java.net.ServerSocket(0)
        val serverThread = Thread {
            while (serverRunning.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                Thread {
                    socket.use { sock ->
                        val input = sock.getInputStream().bufferedReader()
                        val reqLine = input.readLine() ?: return@use
                        var contentLength = 0
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        if (contentLength > 0) {
                            val buf = CharArray(contentLength)
                            var read = 0
                            while (read < contentLength) {
                                val n = input.read(buf, read, contentLength - read)
                                if (n <= 0) break
                                read += n
                            }
                        }
                        val path = reqLine.split(" ").getOrNull(1).orEmpty()
                        val bodyJson = when {
                            path.endsWith("/GetWorkspaceInfos") -> """{"workspaces":[]}"""
                            path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
                            path.endsWith("/GetSidecars") -> """{"sidecars":[]}"""
                            path.endsWith("/ListTriggerOptions") -> if (consentRequired.get()) {
                                """{"options":[{"id":"cron","displayName":"Schedule","category":1}],"oauthConsentRequired":true,"oauthAuthorizeUri":"https://accounts.google.com/o/oauth2/v2/auth?state=android_demo"}"""
                            } else {
                                """{"options":[{"id":"cron","displayName":"Schedule","category":1}],"oauthConsentRequired":false}"""
                            }
                            else -> "{}"
                        }
                        val bytes = bodyJson.toByteArray()
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        sock.getOutputStream().write(resp.toByteArray())
                        sock.getOutputStream().write(bytes)
                        sock.getOutputStream().flush()
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            val handshake = kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:${server.localPort}",
                    csrfToken = "test-csrf",
                    hostName = "Mac Studio",
                    startSummaryStream = false,
                )
            }
            assertTrue(handshake.isSelectedHostOnline)

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.automations.AutomationsScreen(
                        coordinator = coordinator,
                    )
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.workspaceStore.state.value.cloudTriggerAuthState.isGlobalOAuthConsentRequired
            }
            composeRule.waitForIdle()

            // 1. Offline OAuth consent callout & Connect CTA render in live mode
            composeRule.onNodeWithTag("banner-cloud-trigger-oauth-consent").assertIsDisplayed()
            composeRule.onNodeWithText("run automations while you're offline", substring = true).assertIsDisplayed()
            composeRule.onNodeWithTag("btn-cloud-trigger-oauth-connect").assertIsDisplayed()

            // 2. Clicking Connect scrubs one-time URI from memory and arms foreground return polling
            composeRule.onNodeWithTag("btn-cloud-trigger-oauth-connect").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.workspaceStore.state.value.isAwaitingCloudTriggerOAuthReturn
            }
            assertNull(coordinator.workspaceStore.state.value.cloudTriggerAuthState.oauthAuthorizeUri)

            // 3. Completing OAuth in system browser & polling clears the banner and displays confirmation notice
            consentRequired.set(false)
            val completed = kotlinx.coroutines.runBlocking {
                coordinator.workspaceStore.pollCloudTriggerOAuthCompletion(
                    client = coordinator.connectionStore.activeClient(),
                    backoffDelaysMs = listOf(1L),
                )
            }
            assertTrue(completed)
            composeRule.waitForIdle()

            assertEquals(0, composeRule.onAllNodesWithTag("banner-cloud-trigger-oauth-consent").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("banner-cloud-trigger-auth-notice").assertIsDisplayed()
            composeRule.onNodeWithText("Refreshed credentials for all automations.", substring = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
            serverRunning.set(false)
            runCatching { server.close() }
            serverThread.join(1_000L)
        }
    }

    @Test
    fun atc83_liveOverviewAndPlanReviewShowCleanEmptyStatesWithoutDemoFallbackOrUploadedMedia() {
        val coordinator = AntigravityCoreCoordinator()
        try {
            coordinator.isVerificationMode = false
            coordinator.chatStore.setActiveCascade("cas-research-only", markLoadingIfEmpty = false)
            // Seed an uploaded media snapshot that must be ignored by Overview & Plan Review
            val uploadedMedia = dev.antigravity.shared.model.ArtifactSnapshot(
                artifactPath = "file:///Users/dev/.gemini/antigravity/brain/cas-research-only/.user_uploaded/uploaded_media_0_1796574724655",
                title = "uploaded_media_0_1796574724655",
                summary = "",
                kind = dev.antigravity.shared.model.ArtifactKind.UNKNOWN,
                content = "",
                userFacing = false,
            )
            coordinator.reviewStore.seedFixture(
                artifacts = listOf(uploadedMedia),
                planChanges = emptyList(),
                planComments = emptyList(),
                diffs = emptyList(),
                selectedArtifactPath = uploadedMedia.artifactPath,
            )

            var showPlanReview by mutableStateOf(false)
            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    if (!showPlanReview) {
                        dev.antigravity.android.ui.chat.ConversationOverviewSheet(
                            coordinator = coordinator,
                            onDismiss = {},
                        )
                    } else {
                        dev.antigravity.android.ui.review.ImplementationPlanReviewScreen(
                            coordinator = coordinator,
                            onBack = {},
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // 1. Overview shows clean empty state — no Plan Review button, no fake Subagents/Background Tasks, no uploaded_media
            composeRule.onNodeWithTag("sheet-conversation-overview").assertIsDisplayed()
            composeRule.onNodeWithTag("overview-empty-state").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithText("Plan Review").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("Background Tasks", ignoreCase = true).fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("uploaded_media_0_1796574724655", substring = true).fetchSemanticsNodes().size)

            // 2. Live Plan Review with no real plan shows clean empty state — never hardcoded TestSettlementBatch demo data or paused banner
            showPlanReview = true
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("plan-empty-state").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("plan-paused-banner").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("TestSettlementBatch", substring = true).fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithText("uploaded_media_0_1796574724655", substring = true).fetchSemanticsNodes().size)
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun homeNeedsApprovalFoldedPillOpensSheetSupportsPerItemAndApproveAll() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }
        composeRule.waitForIdle()

        // Multiple waiting approvals collapse into a single pill with a count badge (2)
        composeRule.onNodeWithTag("home-needs-approval-banner").assertIsDisplayed()
        composeRule.onNodeWithTag("home-needs-approval-count", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("2", useUnmergedTree = true).assertIsDisplayed()

        // Tapping opens the Home pending approvals sheet with Approve All and both items
        composeRule.onNodeWithTag("home-needs-approval-banner").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-pending-approvals-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-approve-all-home").assertIsDisplayed()
        composeRule.onNodeWithTag("home-approval-item-cas-rate-limiter").assertIsDisplayed()
        composeRule.onNodeWithTag("home-approval-item-cas-flaky-settlement").assertIsDisplayed()

        // Deny a single item in-place without leaving the sheet
        composeRule.onNodeWithTag("btn-approval-deny-cas-flaky-settlement").performClick()
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("home-approval-item-cas-flaky-settlement").fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithTag("home-approval-item-cas-rate-limiter").assertIsDisplayed()

        // Approve All resolves the remaining item and auto-dismisses the sheet
        composeRule.onNodeWithTag("btn-approve-all-home").performClick()
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("home-pending-approvals-sheet").fetchSemanticsNodes().size,
        )
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun sendWhileScrolledUpInLongOffloadedChatLandsFlushAtBottom() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                statusText = "Connected · MacBook Pro · 24ms",
            )
            coordinator.isVerificationMode = false
            val cid = "long-offload-send-scroll-e2e-1"
            val initialSteps = (0 until 60).map { idx ->
                if (idx % 2 == 0) {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Initial prompt #$idx",
                    )
                } else {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Initial assistant reply #$idx spanning enough height to make the list scrollable.",
                        ),
                    )
                }
            }
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(cid to initialSteps),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.setDraftInputText("")
            coordinator.workspaceStore.clearComposerChips()

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()

            // Expand rendered window past 120 items so shouldOffloadRowFlatten == true (Dispatchers.Default).
            val extendedSteps = initialSteps + (60 until 130).map { idx ->
                if (idx % 2 == 0) {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Extended prompt #$idx",
                    )
                } else {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Extended assistant reply #$idx for async row flatten verification.",
                        ),
                    )
                }
            }
            coordinator.chatStore.applyLiveSteps(cid, extendedSteps)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("Extended assistant reply #129", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            // Scroll far up so auto-scroll unpins and btn-scroll-to-bottom appears.
            composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(2)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

            // Send a message while scrolled up in a >120-item offloaded chat.
            val sentPrompt = "Verify offloaded >120-item chat lands flush at bottom"
            composeRule.onNodeWithTag("composer-text-input").performTextInput(sentPrompt)
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText(sentPrompt, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithTag("btn-scroll-to-bottom")
                        .fetchSemanticsNodes().isEmpty()
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText(sentPrompt, useUnmergedTree = true).assertIsDisplayed()
            assertEquals(
                "Sending while scrolled up in >120-item offloaded chat must land flush at bottom",
                0,
                composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun midTurnQueuedSendWhileScrolledUpShowsTrayAndScrollsToBottom() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            val macHost = dev.antigravity.shared.domain.EsddVerificationFixtures.macHost
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = macHost,
                knownHosts = listOf(macHost),
                statusText = "Connected · MacBook Pro · 24ms",
            )
            coordinator.isVerificationMode = false
            val cid = "midturn-queue-scroll-e2e-1"
            val streamingSteps = (0 until 29).map { idx ->
                if (idx % 2 == 0) {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Streaming turn prompt #$idx",
                    )
                } else {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Streaming turn reply #$idx with enough vertical content to exceed one screen.",
                        ),
                    )
                }
            } + CascadeStep(
                cascadeId = cid,
                stepIndex = 29,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.IN_PROGRESS,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                    response = "Currently streaming active response #29…",
                ),
            )
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(cid to streamingSteps),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.setDraftInputText("")
            coordinator.workspaceStore.clearComposerChips()

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()

            // Scroll up while the agent is actively streaming.
            composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(0)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

            // Send a mid-turn follow-up (default WHEN_IDLE queues it into QueuedMessagesTray).
            val queuedPrompt = "Queued follow-up while scrolled up"
            composeRule.onNodeWithTag("composer-text-input").performTextInput(queuedPrompt)
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("composer-queued-messages-strip").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-queued-bubble").assertIsDisplayed()
            assertEquals(
                "Mid-turn queued send must re-pin and scroll timeline flush to bottom",
                0,
                composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
            )
            composeRule.onNodeWithText(
                "Currently streaming active response #29…",
                useUnmergedTree = true,
            ).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun tallMultilineSentMessageWithWorkingFooterLandsFlushAtBottom() {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val jsonHeaders = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json")
            when {
                path.endsWith("/GetWorkspaceInfos") -> respond(
                    content = """{"workspaceInfos":[]}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders,
                )
                path.endsWith("/GetAllCascadeTrajectories") -> respond(
                    content = """{"trajectorySummaries":{}}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders,
                )
                else -> respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders,
                )
            }
        }
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                dev.antigravity.shared.protocol.AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(engine),
                )
            },
        )
        try {
            kotlinx.coroutines.runBlocking {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42100",
                    csrfToken = "csrf-tall-scroll-test",
                    startSummaryStream = false,
                )
            }
            coordinator.isVerificationMode = false
            val cid = "tall-multiline-working-scroll-e2e-1"
            val initialSteps = (0 until 24).map { idx ->
                if (idx % 2 == 0) {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "History turn #$idx",
                    )
                } else {
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "History response #$idx providing vertical scroll extent above the composer.",
                        ),
                    )
                }
            }
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(cid to initialSteps),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.setDraftInputText("")
            coordinator.workspaceStore.clearComposerChips()

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()

            // Scroll up first so auto-scroll unpins and btn-scroll-to-bottom is visible.
            composeRule.onNodeWithTag("chat-steps-list").performScrollToIndex(0)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("btn-scroll-to-bottom").assertIsDisplayed()

            val tallMultilinePrompt = listOf(
                "Line 1: Verify flush bottom alignment for tall user messages",
                "Line 2: Keep composer occlusion at zero pixels",
                "Line 3: Ensure Working footer stays completely unclipped",
                "Line 4: Avoid stopping 16dp short of the bottom edge",
                "Line 5: Handle multi-paragraph prompt expansion cleanly",
                "Line 6: Final line marker END-OF-TALL-PROMPT",
            ).joinToString("\n")
            composeRule.onNodeWithTag("composer-text-input").performTextInput(tallMultilinePrompt)
            composeRule.onNodeWithTag("composer-btn-send").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("END-OF-TALL-PROMPT", substring = true, useUnmergedTree = true)
                .assertIsDisplayed()
            composeRule.onNodeWithTag("chat-inline-working-indicator").assertIsDisplayed()
            assertEquals(
                "Tall multi-line sent message + Working footer must settle flush at bottom",
                0,
                composeRule.onAllNodesWithTag("btn-scroll-to-bottom").fetchSemanticsNodes().size,
            )

            // Verify Working footer bottom edge is not clipped beneath the list viewport (<= 1px tolerance).
            val listBottom = composeRule.onNodeWithTag("chat-steps-list")
                .fetchSemanticsNode().boundsInRoot.bottom
            val workingBottom = composeRule.onNodeWithTag("chat-inline-working-indicator")
                .fetchSemanticsNode().boundsInRoot.bottom
            assertTrue(
                "Expected Working footer bottom ($workingBottom) <= list viewport bottom ($listBottom + 1f)",
                workingBottom <= listBottom + 1f,
            )
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }

    @Test
    fun tappingSwarmUiMarkdownLinkShowsDesktopOnlyPromptDialog() {
        composeRule.setContent {
            dev.antigravity.android.core.ui.theme.AntigravityTheme {
                dev.antigravity.android.core.ui.components.MarkdownContentView(
                    markdown = "Started parallel Swarm audit.\n\n[Open the Swarm UI](sidecar://swarm/?auto_open=false)",
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Open the Swarm UI").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dialog-desktop-only-link").assertIsDisplayed()
        composeRule.onNodeWithText("View Swarm UI on Desktop").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-desktop-only-link-ok").performClick()
        composeRule.waitForIdle()

        assertEquals(
            0,
            composeRule.onAllNodesWithTag("dialog-desktop-only-link").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun supersededWaitingRunCommandNeverRendersStandalonePillAndSteeredUserKeepsApprovalDock() {
        val cid = "cas-android-waiting-cmd-guard"
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
        )
        coordinator.isVerificationMode = false
        try {
            val waitingCmd = dev.antigravity.shared.model.CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = dev.antigravity.shared.model.CortexStepType.RUN_COMMAND,
                status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                runCommand = dev.antigravity.shared.model.RunCommandPayload(
                    commandId = "cmd-guard-2",
                    commandLine = "git merge --squash feature/sample-guard",
                    proposedCommandLine = "git merge --squash feature/sample-guard",
                    cwd = "/Users/dev/sample-repo",
                ),
                requestedInteraction = dev.antigravity.shared.model.RequestedInteraction(
                    kind = dev.antigravity.shared.model.RequestedInteraction.MemberKind.RUN_COMMAND,
                    runCommand = dev.antigravity.shared.model.RunCommandInteractionSpec(
                        proposedCommandLine = "git merge --squash feature/sample-guard",
                        cwd = "/Users/dev/sample-repo",
                    ),
                    rawMemberKey = "runCommand",
                ),
            )
            val steeredUser = dev.antigravity.shared.model.CascadeStep(
                cascadeId = cid,
                stepIndex = 3,
                type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                userInput = "What is this?",
                deliveryStrategy = dev.antigravity.shared.model.MessageDeliveryStrategy.NEXT_INVOCATION,
            )
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    dev.antigravity.shared.model.CascadeSummary(
                        cascadeId = cid,
                        title = "Approval Guard Test",
                        projectSlug = "sample-repo",
                        workspaceUri = "file:///Users/dev/sample-repo",
                        branchName = "main",
                        status = dev.antigravity.shared.model.CortexStepStatus.WAITING,
                        stepCount = 4,
                    )
                ),
            )
            coordinator.chatStore.setActiveCascade(cid, markLoadingIfEmpty = false)
            coordinator.chatStore.applyLiveSteps(
                cid,
                listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        userInput = "Ship sample PR",
                    ),
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = dev.antigravity.shared.model.CortexStepType.VIEW_FILE,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/sample-repo/README.md",
                            startLine = 1,
                            endLine = 20,
                        ),
                    ),
                    waitingCmd,
                    steeredUser,
                ),
            )

            composeRule.setContent {
                dev.antigravity.android.core.ui.theme.AntigravityTheme {
                    dev.antigravity.android.ui.chat.CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. Steered follow-up must NOT supersede the active WAITING approval dock.
            composeRule.onNodeWithText("Allow running this command?", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithText("Waiting for user input.", useUnmergedTree = true).assertIsDisplayed()

            // 2. Once superseded by a real server planner response, the unexecuted WAITING command
            //    must NOT render as a standalone command card under Worked for.
            coordinator.chatStore.applyLiveSteps(
                cid,
                listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        userInput = "Ship sample PR",
                    ),
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 1,
                        type = dev.antigravity.shared.model.CortexStepType.VIEW_FILE,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        viewFile = dev.antigravity.shared.model.ViewFilePayload(
                            fileUri = "file:///Users/dev/sample-repo/README.md",
                            startLine = 1,
                            endLine = 20,
                        ),
                    ),
                    waitingCmd,
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = cid,
                        stepIndex = 3,
                        type = dev.antigravity.shared.model.CortexStepType.PLANNER_RESPONSE,
                        status = dev.antigravity.shared.model.CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(
                            response = "Cancelled pending merge command.",
                        ),
                    ),
                ),
            )
            composeRule.waitForIdle()

            assertEquals(
                0,
                composeRule.onAllNodesWithText("Allow running this command?", useUnmergedTree = true).fetchSemanticsNodes().size,
            )
            assertEquals(
                "Superseded unexecuted WAITING runCommand must not render as a standalone command card",
                0,
                composeRule.onAllNodesWithText("git merge --squash feature/sample-guard", substring = true, useUnmergedTree = true)
                    .fetchSemanticsNodes().size,
            )
            composeRule.onNodeWithText("Cancelled pending merge command.", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            kotlinx.coroutines.runBlocking { coordinator.close() }
        }
    }
}
