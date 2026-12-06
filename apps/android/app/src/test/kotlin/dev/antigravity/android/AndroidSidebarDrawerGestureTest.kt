package dev.antigravity.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Interactive Compose E2E tests verifying Left Sidebar Drawer (`UE01B_SIDEBAR_DRAWER`)
 * left-to-right swipe-to-open, right-to-left swipe-to-close, tap-to-open/close animation,
 * long host pill bounds safety, device-switch repo scoping, underlying screen preservation,
 * and isolation on pushed sub-screens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class AndroidSidebarDrawerGestureTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sidebarDrawerOpensOnLeftToRightSwipeAndClosesOnRightToLeftSwipe() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-drawer").fetchSemanticsNodes().size)

        // Swipe left-to-right from the left edge on Home -> opens Sidebar Drawer
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.03f, endX = width * 0.85f, durationMillis = 220)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-new-conversation").assertIsDisplayed()

        // Swipe right-to-left on the open Sidebar Drawer -> closes cleanly back to Home
        composeRule.onRoot().performTouchInput {
            swipeLeft(startX = width * 0.72f, endX = width * 0.08f, durationMillis = 220)
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-drawer").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
    }

    @Test
    fun cascadeChatShowsBackButtonWithoutSidebarDrawerAndReturnsToHome() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        composeRule.onNodeWithTag("chat-diff-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-back").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("btn-sidebar").fetchSemanticsNodes().size)

        // Swiping left-to-right inside CascadeChat must NOT pull open the Sidebar Drawer
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.03f, endX = width * 0.85f, durationMillis = 220)
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-drawer").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("chat-diff-pill").assertIsDisplayed()

        // Tapping top-left Back button returns cleanly to New Conversation Home
        composeRule.onNodeWithTag("btn-chat-back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed()
    }

    @Test
    fun pushedRulesAndSkillsDoesNotOpenSidebarOnLeftSwipe() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.RULES_AND_SKILLS,
            )
        }

        composeRule.onNodeWithTag("rules-token-budget-card").assertIsDisplayed()
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.03f, endX = width * 0.85f, durationMillis = 220)
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-drawer").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("rules-token-budget-card").assertIsDisplayed()
    }

    @Test
    fun longHostNameDoesNotOverlapTopBarButtonsAndTapOpensAndClosesDrawer() {
        val longHostName = "devstation-mac-mini-local-swift-vapor"
        val miniHost = RemoteHostInstance(
            instanceId = "uuid-macmini",
            hostname = longHostName,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/uuid-macmini",
            isOnline = true,
        )
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = miniHost,
            knownHosts = listOf(miniHost),
            userDisplayName = "Vencial",
        )
        coordinator.selectHostScope(AgentsHostFilterScope.LocalHost(miniHost.instanceId, longHostName))

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        val sidebarNode = composeRule.onNodeWithTag("btn-sidebar").assertIsDisplayed()
        val pillNode = composeRule.onNodeWithTag("host-switcher-pill").assertIsDisplayed()
        val searchNode = composeRule.onNodeWithTag("btn-search").assertIsDisplayed()

        val sidebarBounds = sidebarNode.getUnclippedBoundsInRoot()
        val pillBounds = pillNode.getUnclippedBoundsInRoot()
        val searchBounds = searchNode.getUnclippedBoundsInRoot()

        assertTrue(
            "Long host pill (${pillBounds.left}) must not overlap left sidebar button (${sidebarBounds.right})",
            sidebarBounds.right <= pillBounds.left + 1.dp,
        )
        assertTrue(
            "Long host pill (${pillBounds.right}) must not overlap right search button (${searchBounds.left})",
            pillBounds.right <= searchBounds.left + 1.dp,
        )

        // Tap top-left button -> opens drawer smoothly, tap scrim -> closes back to 0 drawer nodes
        sidebarNode.performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()

        composeRule.onNodeWithTag("sidebar-scrim").performTouchInput {
            click(Offset(width * 0.92f, height * 0.5f))
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-drawer").fetchSemanticsNodes().size)
    }

    @Test
    fun switchingHostScopeUpdatesHomeRepoPickerAndSidebarProjects() {
        val mbpHost = RemoteHostInstance(
            instanceId = "uuid-mbp",
            hostname = "MacBook Pro",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/uuid-mbp",
            isOnline = true,
        )
        val miniHost = RemoteHostInstance(
            instanceId = "uuid-macmini",
            hostname = "devstation-mac-mini-local-swift-vapor",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/uuid-macmini",
            isOnline = true,
        )
        val mbpProject = ProjectWorkspace(
            id = "mbp-ios-app",
            name = "mbp-ios-app",
            pathDisplay = "~/mbp-ios-app",
            workspaceUri = "file:///Users/mbp/mbp-ios-app",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = mbpHost.hostname,
            originInstanceUuid = mbpHost.instanceId,
        )
        val miniProject = ProjectWorkspace(
            id = "vapor-backend",
            name = "vapor-backend",
            pathDisplay = "~/vapor-backend",
            workspaceUri = "file:///Users/mini/vapor-backend",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = miniHost.hostname,
            originInstanceUuid = miniHost.instanceId,
        )
        val cloudProject = ProjectWorkspace(
            id = "cloud-pocket",
            name = "venciallee/PocketAntigravity",
            pathDisplay = "Cloud · venciallee/PocketAntigravity",
            workspaceUri = "cloud://venciallee/PocketAntigravity",
            runtime = ProjectRuntimeTarget.CLOUD,
            hostName = "Cloud",
            cloudProjectId = "cloud-pocket",
        )
        val allProjects = listOf(mbpProject, miniProject, cloudProject)
        val summaries = listOf(
            CascadeSummary(
                cascadeId = "cas-mbp",
                title = "MBP Task",
                projectSlug = mbpProject.id,
                workspaceUri = mbpProject.workspaceUri,
                status = CortexStepStatus.DONE,
                stepCount = 2,
                originInstanceUuid = mbpHost.instanceId,
                originHostName = mbpHost.hostname,
            ),
            CascadeSummary(
                cascadeId = "cas-mini",
                title = "Mini Vapor Task",
                projectSlug = miniProject.id,
                workspaceUri = miniProject.workspaceUri,
                status = CortexStepStatus.DONE,
                stepCount = 3,
                originInstanceUuid = miniHost.instanceId,
                originHostName = miniHost.hostname,
            ),
        )

        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = mbpHost,
            knownHosts = listOf(mbpHost, miniHost),
            userDisplayName = "Vencial",
        )
        coordinator.workspaceStore.seedFixture(
            projects = allProjects,
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = mbpProject.id,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = allProjects,
            summaries = summaries,
        )
        coordinator.selectHostScope(AgentsHostFilterScope.LocalHost(mbpHost.instanceId, mbpHost.hostname))

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        // Initially scoped to MacBook Pro -> repo picker displays mbp-ios-app
        composeRule.onNodeWithTag("home-project-picker").assertTextContains("mbp-ios-app", substring = true)

        // Switch to Mac mini via top Host Switcher menu -> verify menu labels, selection state, and repo picker switch
        composeRule.onNodeWithTag("host-switcher-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-option-all")
            .assertIsDisplayed()
            .assertIsNotSelected()
            .assertTextContains("All Hosts (Cloud & Local)", substring = false)
        composeRule.onNodeWithTag("host-option-cloud")
            .assertIsDisplayed()
            .assertIsNotSelected()
            .assertTextContains("Antigravity (Cloud)", substring = false)
        composeRule.onNodeWithTag("host-option-uuid-mbp")
            .assertIsDisplayed()
            .assertIsSelected()
        composeRule.onNodeWithTag("host-option-uuid-macmini")
            .assertIsDisplayed()
            .assertIsNotSelected()
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Host & Pairing Settings", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithTag("host-option-uuid-macmini").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-project-picker").assertTextContains("vapor-backend", substring = true)
        composeRule.onNodeWithTag("home-project-picker").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-project-option-vapor-backend").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("home-project-option-mbp-ios-app").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("home-project-option-cloud-pocket").fetchSemanticsNodes().size)
        // Select vapor-backend to close repo dropdown cleanly
        composeRule.onNodeWithTag("home-project-option-vapor-backend").performClick()
        composeRule.waitForIdle()

        // Sidebar drawer must also scope to Mac mini projects/conversations
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("project-header-vapor-backend").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("project-header-mbp-ios-app").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("sidebar-scrim").performTouchInput {
            click(Offset(width * 0.92f, height * 0.5f))
        }
        composeRule.waitForIdle()

        // Switch to Antigravity Cloud -> verify Mac mini is selected before switch, then repo picker updates to cloud project
        composeRule.onNodeWithTag("host-switcher-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-option-uuid-macmini").assertIsSelected()
        composeRule.onNodeWithTag("host-option-uuid-mbp").assertIsNotSelected()
        composeRule.onNodeWithTag("host-option-cloud").assertIsNotSelected().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-project-picker")
            .assertTextContains("venciallee/PocketAntigravity", substring = true)
        composeRule.onNodeWithTag("host-switcher-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-option-cloud").assertIsSelected()
        composeRule.onNodeWithTag("host-option-uuid-macmini").assertIsNotSelected()
        composeRule.onNodeWithTag("host-option-all").assertIsNotSelected().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-switcher-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host-option-all").assertIsSelected()
        composeRule.onNodeWithTag("host-option-cloud").assertIsNotSelected()
    }

    @Test
    fun pushedSettingsShowsMaterialBackButtonIsolatesDrawerAndReturnsToOrigin() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.AGENTS_HOME,
            )
        }

        // 1. Open Settings from Sidebar Drawer -> verify Material 3 Back button >= 48dp & drawer-swipe isolation
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer-settings").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-customizations-screen").assertIsDisplayed()
        val settingsBack = composeRule.onNodeWithTag("btn-settings-back").assertIsDisplayed()
        val backBounds = settingsBack.getUnclippedBoundsInRoot()
        assertTrue(
            "Material 3 settings back button width must be >= 48dp (was ${backBounds.right - backBounds.left})",
            (backBounds.right - backBounds.left) >= 48.dp - 0.5.dp,
        )
        assertTrue(
            "Material 3 settings back button height must be >= 48dp (was ${backBounds.bottom - backBounds.top})",
            (backBounds.bottom - backBounds.top) >= 48.dp - 0.5.dp,
        )

        // Swiping left-to-right inside pushed Settings must NOT pull open the Sidebar Drawer
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.03f, endX = width * 0.85f, durationMillis = 220)
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar-drawer").fetchSemanticsNodes().size)

        // Tapping Back returns cleanly to Agents Home
        settingsBack.performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()

        // 2. Open Settings from inside CascadeChat Permissions overlay -> Back must return to CascadeChat
        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("conversation-row-cas-rate-limiter").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-chat-back").assertIsDisplayed()

        composeRule.onNodeWithTag("composer-pill-permissions").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("preset-settings-footer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings-customizations-screen").assertIsDisplayed()

        composeRule.onNodeWithTag("btn-settings-back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-chat-back").assertIsDisplayed()
    }

    @Test
    fun longDrawerConversationListStaysRenderedWhileScrollingAndPreloadingSteps() {
        val host = RemoteHostInstance(
            instanceId = "uuid-dev-host",
            hostname = "Dev Workstation",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/uuid-dev-host",
            isOnline = true,
        )
        val projectA = ProjectWorkspace(
            id = "sample-svc",
            name = "sample-svc",
            pathDisplay = "~/code/sample-svc",
            workspaceUri = "file:///Users/dev/code/sample-svc",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = host.hostname,
            originInstanceUuid = host.instanceId,
        )
        val projectB = ProjectWorkspace(
            id = "demo-web",
            name = "demo-web",
            pathDisplay = "~/code/demo-web",
            workspaceUri = "file:///Users/dev/code/demo-web",
            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
            hostName = host.hostname,
            originInstanceUuid = host.instanceId,
        )
        val allProjects = listOf(projectA, projectB)
        val summaries = buildList {
            for (i in 1..25) {
                add(
                    CascadeSummary(
                        cascadeId = "conv-svc-$i",
                        title = "Service Task #$i",
                        projectSlug = projectA.id,
                        workspaceUri = projectA.workspaceUri,
                        status = CortexStepStatus.DONE,
                        stepCount = 3,
                        updatedAtEpochMs = 1_760_000_000_000L - (i * 60_000L),
                        originInstanceUuid = host.instanceId,
                        originHostName = host.hostname,
                    ),
                )
            }
            for (i in 1..20) {
                add(
                    CascadeSummary(
                        cascadeId = "conv-web-$i",
                        title = "Web Task #$i",
                        projectSlug = projectB.id,
                        workspaceUri = projectB.workspaceUri,
                        status = CortexStepStatus.DONE,
                        stepCount = 2,
                        updatedAtEpochMs = 1_750_000_000_000L - (i * 60_000L),
                        originInstanceUuid = host.instanceId,
                        originHostName = host.hostname,
                    ),
                )
            }
            for (i in 1..10) {
                add(
                    CascadeSummary(
                        cascadeId = "conv-recent-$i",
                        title = "Recent Standalone #$i",
                        projectSlug = "outside-of-project",
                        workspaceUri = "",
                        status = CortexStepStatus.DONE,
                        stepCount = 1,
                        updatedAtEpochMs = 1_740_000_000_000L - (i * 60_000L),
                        originInstanceUuid = host.instanceId,
                        originHostName = host.hostname,
                    ),
                )
            }
        }

        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.connectionStore.seedVerificationConnection(
            activeHost = host,
            knownHosts = listOf(host),
            userDisplayName = "Dev",
        )
        coordinator.workspaceStore.seedFixture(
            projects = allProjects,
            automations = emptyList(),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
            selectedProjectId = projectA.id,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = allProjects,
            summaries = summaries,
        )

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = null,
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-sidebar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar-drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("conversation-row-conv-svc-1").assertIsDisplayed()

        // Scroll deep down while concurrently mutating chatStore steps (simulating background preloads)
        repeat(4) { pass ->
            val preloadId = "conv-svc-${pass + 1}"
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(
                    preloadId to listOf(
                        CascadeStep(
                            cascadeId = preloadId,
                            stepIndex = 0,
                            type = CortexStepType.USER_INPUT,
                            status = CortexStepStatus.DONE,
                            userInput = "Preloaded step $pass",
                        ),
                    ),
                ),
                questions = emptyList(),
            )
            composeRule.onNodeWithTag("sidebar-drawer").performTouchInput {
                swipeUp(startY = height * 0.78f, endY = height * 0.22f, durationMillis = 160)
            }
            composeRule.waitForIdle()
        }

        // Drawer must remain populated (never blank) and tail items remain reachable
        composeRule.onNodeWithTag("drawer-settings").assertIsDisplayed()
        val visibleRows = summaries.count { summary ->
            composeRule.onAllNodesWithTag("conversation-row-${summary.cascadeId}")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertTrue(
            "Expected drawer to keep visible conversation rows rendered while scrolling, found $visibleRows",
            visibleRows > 0,
        )
    }
}
