package dev.antigravity.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import dev.antigravity.android.core.ui.motion.InteractiveImeMath
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class InteractiveImeDismissalTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun interactiveImeMathInterpolatesProgressAndDragProportionally() {
        // Progress mapping: 0f -> shown (800px), 0.25f -> 600px, 0.5f -> 400px, 1f -> hidden (0px)
        assertEquals(800, InteractiveImeMath.bottomInsetForProgress(0, 800, 0f))
        assertEquals(600, InteractiveImeMath.bottomInsetForProgress(0, 800, 0.25f))
        assertEquals(400, InteractiveImeMath.bottomInsetForProgress(0, 800, 0.5f))
        assertEquals(0, InteractiveImeMath.bottomInsetForProgress(0, 800, 1f))
        // Clamps out-of-range progress cleanly
        assertEquals(800, InteractiveImeMath.bottomInsetForProgress(0, 800, -0.4f))
        assertEquals(0, InteractiveImeMath.bottomInsetForProgress(0, 800, 1.5f))

        // Vertical drag mapping: downward drag reduces bottom inset 1:1, upward drag restores it
        assertEquals(650, InteractiveImeMath.bottomInsetAfterDrag(800, 0, 800, dragDownDeltaPx = 150f))
        assertEquals(720, InteractiveImeMath.bottomInsetAfterDrag(650, 0, 800, dragDownDeltaPx = -70f))
        assertEquals(0, InteractiveImeMath.bottomInsetAfterDrag(100, 0, 800, dragDownDeltaPx = 300f))
        assertEquals(800, InteractiveImeMath.bottomInsetAfterDrag(750, 0, 800, dragDownDeltaPx = -200f))

        // Collapse fraction & commit heuristics
        assertEquals(0f, InteractiveImeMath.collapseFraction(800, 0, 800), 0.001f)
        assertEquals(0.5f, InteractiveImeMath.collapseFraction(400, 0, 800), 0.001f)
        assertEquals(1f, InteractiveImeMath.collapseFraction(0, 0, 800), 0.001f)

        assertTrue(InteractiveImeMath.shouldCommitDismiss(collapseFraction = 0.35f, downwardVelocityPxPerSec = 0f))
        assertTrue(InteractiveImeMath.shouldCommitDismiss(collapseFraction = 0.10f, downwardVelocityPxPerSec = 500f))
        assertFalse(InteractiveImeMath.shouldCommitDismiss(collapseFraction = 0.20f, downwardVelocityPxPerSec = 0f))
        assertFalse(InteractiveImeMath.shouldCommitDismiss(collapseFraction = 0.60f, downwardVelocityPxPerSec = -500f))
    }

    @Test
    fun exitingChatViaBackButtonDismissesKeyboardAndReturnsHome() {
        val fakeKeyboard = RecordingSoftwareKeyboardController()
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()

        composeRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides fakeKeyboard) {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
                )
            }
        }

        composeRule.onNodeWithTag("chat-steps-list").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-text-input").performClick()
        composeRule.waitForIdle()

        val hideCountBeforeExit = fakeKeyboard.hideCount
        composeRule.onNodeWithTag("btn-chat-back").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        assertTrue(
            "Tapping chat back button must hide software keyboard",
            fakeKeyboard.hideCount > hideCountBeforeExit,
        )
    }

    @Test
    fun exitingChatViaSystemBackDismissesKeyboardAndReturnsHome() {
        val fakeKeyboard = RecordingSoftwareKeyboardController()
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()

        composeRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides fakeKeyboard) {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
                )
            }
        }

        composeRule.onNodeWithTag("chat-steps-list").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-text-input").performClick()
        composeRule.waitForIdle()

        val hideCountBeforeBack = fakeKeyboard.hideCount
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home-greeting").assertIsDisplayed()
        assertTrue(
            "System back navigation from chat must hide software keyboard",
            fakeKeyboard.hideCount > hideCountBeforeBack,
        )
    }

    @Test
    fun chatListSupportsInteractiveScrollDragWithoutCrash() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()

        composeRule.setContent {
            AntigravityAppRoot(
                coordinator = coordinator,
                initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER,
            )
        }

        composeRule.onNodeWithTag("chat-steps-list").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-steps-list").performTouchInput {
            swipeDown(startY = height * 0.25f, endY = height * 0.85f, durationMillis = 180)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-steps-list").assertIsDisplayed()
    }

    private class RecordingSoftwareKeyboardController : SoftwareKeyboardController {
        var showCount: Int = 0
        var hideCount: Int = 0

        override fun show() {
            showCount += 1
        }

        override fun hide() {
            hideCount += 1
        }
    }
}
