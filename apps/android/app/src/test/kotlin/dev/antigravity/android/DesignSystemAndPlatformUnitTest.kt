package dev.antigravity.android

import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.platform.AndroidLiveUpdateBuilder
import dev.antigravity.android.core.platform.AndroidPreferencesStore
import dev.antigravity.android.core.platform.AndroidProjectionStorage
import dev.antigravity.android.core.platform.AndroidSharePayloadParser
import dev.antigravity.android.core.platform.BiometricApprovalPolicy
import dev.antigravity.android.core.platform.LiveUpdateDismissTracker
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.ui.chat.formatPlanQuotaLabel
import dev.antigravity.android.ui.home.hostDeviceMenuGlyphColor
import dev.antigravity.android.ui.home.hostScopeMenuIconTint
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.SemanticIcon
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DesignSystemAndPlatformUnitTest {

    @Test
    fun allSemanticIconsMapToMaterialSymbolsWithoutException() {
        for (icon in SemanticIcon.entries) {
            val vector = icon.toMaterialIcon()
            assertNotNull("Missing Material icon mapping for $icon", vector)
        }
    }

    @Test
    fun concretePermissionPresetsMapToDistinctMaterialIcons() {
        assertEquals(Icons.Rounded.Visibility, AgentPermissionPreset.REQUEST_REVIEW.semanticIcon.toMaterialIcon())
        assertEquals(Icons.Rounded.Lock, AgentPermissionPreset.DEFAULT_POLICY.semanticIcon.toMaterialIcon())
        assertEquals(Icons.Rounded.VerifiedUser, AgentPermissionPreset.AUTO.semanticIcon.toMaterialIcon())
        assertEquals(Icons.Rounded.GppMaybe, AgentPermissionPreset.TURBO.semanticIcon.toMaterialIcon())
        val uniqueIcons = listOf(
            AgentPermissionPreset.REQUEST_REVIEW,
            AgentPermissionPreset.DEFAULT_POLICY,
            AgentPermissionPreset.AUTO,
            AgentPermissionPreset.TURBO,
        ).map { it.semanticIcon.toMaterialIcon() }.toSet()
        assertEquals(4, uniqueIcons.size)
    }

    @Test
    fun themeTokensPreserveLockedSemanticStatusAcrossDarkAndLight() {
        val darkObsidian = AntigravityDesignTokens.extendedColors(
            darkTheme = true,
        )
        val lightObsidian = AntigravityDesignTokens.extendedColors(
            darkTheme = false,
        )
        assertEquals(0xFF090A0D.toInt(), darkObsidian.canvasBackgroundHex)
        assertEquals(0xFF8EB4FF.toInt(), darkObsidian.accentPeriwinkleHex)
        assertEquals(0xFFF2B866.toInt(), darkObsidian.statusWaitingHex)
        assertEquals(0xFF6FD8A6.toInt(), darkObsidian.statusDoneHex)
        assertEquals(0xFFF07167.toInt(), darkObsidian.statusErrorHex)

        // Light mode maintains high-contrast WCAG AA tokens (Ion Porcelain #F3F5FA + Ion Cobalt #255CE6)
        assertEquals(0xFFF3F5FA.toInt(), lightObsidian.canvasBackgroundHex)
        assertEquals(0xFF255CE6.toInt(), lightObsidian.accentPeriwinkleHex)
        assertEquals(0xFFB86E00.toInt(), lightObsidian.statusWaitingHex)
        assertEquals(48, AntigravityDesignTokens.MIN_TOUCH_TARGET_DP)

        // Dark mode surface elevation ladder stays strictly monotonic and hairline borders stay subtle
        assertTrue(darkObsidian.canvasObsidian.red < darkObsidian.surfaceObsidian.red)
        assertTrue(darkObsidian.surfaceObsidian.red < darkObsidian.surfaceCard.red)
        assertTrue(darkObsidian.surfaceCard.red < darkObsidian.surfaceElevated.red)
        assertTrue(darkObsidian.surfaceElevated.red < darkObsidian.surfacePopover.red)
        assertTrue(darkObsidian.cardBorder.alpha <= 0.12f)
        assertTrue(darkObsidian.subtleDivider.alpha <= 0.12f)

        // Plan quota footer never duplicates trailing "Quota" / "额度"
        assertEquals(
            "Antigravity Starter Quota",
            formatPlanQuotaLabel("Antigravity Starter Quota", AppLanguage.ENGLISH),
        )
        assertEquals(
            "Google AI Pro Quota",
            formatPlanQuotaLabel("Google AI Pro", AppLanguage.ENGLISH),
        )
        assertEquals(
            "Antigravity Starter 额度",
            formatPlanQuotaLabel("Antigravity Starter Quota", AppLanguage.ZH_HANS),
        )
    }

    @Test
    fun android16LiveUpdateBuilderEnforcesPromotionAndSuppressionRules() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val running = LiveProgressSnapshot(
            cascadeId = "cas-rate-limiter",
            cascadeTitle = "Add rate limiter to /transfers",
            hostName = "MacBook Pro",
            workspaceName = "ledger-svc",
            branchName = "main",
            phase = LiveProgressPhase.RUNNING,
            currentStepIndex = 4,
            totalSteps = 7,
            activeToolAction = "go test ./internal/...",
            elapsedSeconds = 161,
            additions = 128,
            deletions = 14,
        )

        val runningSpec = AndroidLiveUpdateBuilder.buildRenderSpec(running)
        assertEquals("4/7", runningSpec.shortCriticalText)
        assertEquals(7, runningSpec.totalSegments)
        assertEquals(4, runningSpec.completedSegments)
        assertTrue(runningSpec.requestPromotedOngoing)
        assertFalse("Must never use custom RemoteViews for Android 16 promotion", runningSpec.usesCustomRemoteViews)
        assertFalse("Must never set colorized=true for Android 16 promotion", runningSpec.isColorized)

        val waiting = running.copy(
            phase = LiveProgressPhase.WAITING_APPROVAL,
            pendingApprovalCommand = "vegeta attack -rate=2000/s -duration=30s",
        )
        val waitingSpec = AndroidLiveUpdateBuilder.buildRenderSpec(waiting)
        assertEquals("Approve", waitingSpec.shortCriticalText)
        assertTrue(waitingSpec.requiresBiometricApprovalAction)
        assertTrue(waitingSpec.hasDenyAction)

        val done = running.copy(phase = LiveProgressPhase.COMPLETED)
        val doneSpec = AndroidLiveUpdateBuilder.buildRenderSpec(done)
        assertEquals("+128 -14", doneSpec.shortCriticalText)

        val doneZeroDiff = running.copy(phase = LiveProgressPhase.COMPLETED, additions = 0, deletions = 0)
        assertEquals("Done", AndroidLiveUpdateBuilder.buildRenderSpec(doneZeroDiff).shortCriticalText)

        // Open-ended single run (totalSteps == 0) and legacy 53/53 snapshot must NEVER show 53/53 or Step 53
        val openEnded = running.copy(currentStepIndex = 53, totalSteps = 0, startedAtEpochMs = 1_700_000_000_000L)
        val openEndedSpec = AndroidLiveUpdateBuilder.buildRenderSpec(openEnded)
        assertEquals("Running", openEndedSpec.shortCriticalText)
        assertEquals(7, openEndedSpec.totalSegments)

        val legacy53 = running.copy(currentStepIndex = 53, totalSteps = 53)
        val legacy53Spec = AndroidLiveUpdateBuilder.buildRenderSpec(legacy53)
        assertEquals("Running", legacy53Spec.shortCriticalText)

        // Mixed batch: 1 completed + 2 running shows clear 1/3 done ratio and real 1/3 progress segments
        val mixedBatch = openEnded.copy(runningTaskCount = 2, completedTaskCount = 1)
        val mixedSpec = AndroidLiveUpdateBuilder.buildRenderSpec(mixedBatch)
        assertEquals("1/3 done", mixedSpec.shortCriticalText)
        assertEquals(3, mixedSpec.totalSegments)
        assertEquals(1, mixedSpec.completedSegments)
        assertTrue(mixedSpec.subtitle.contains("2 running · 1 done"))

        val mixedZhSpec = AndroidLiveUpdateBuilder.buildRenderSpec(mixedBatch, isChinese = true)
        assertEquals("完成 1/3", mixedZhSpec.shortCriticalText)
        assertTrue(mixedZhSpec.subtitle.contains("进行中 2 · 已完成 1"))

        // Multiple running tasks (e.g. 13 running): always includes clear semantic status word
        val multiRunning = openEnded.copy(runningTaskCount = 13, activeToolAction = "Running")
        assertEquals("13 running", AndroidLiveUpdateBuilder.buildRenderSpec(multiRunning).shortCriticalText)
        val multiRunningZh = AndroidLiveUpdateBuilder.buildRenderSpec(multiRunning, isChinese = true)
        assertEquals("运行 13", multiRunningZh.shortCriticalText)
        assertTrue(multiRunningZh.subtitle.contains("进行中 13"))
        assertTrue(multiRunningZh.subtitle.contains("任务执行中..."))

        // Multiple waiting confirmations & multiple completed tasks (EN + ZH)
        val multiWaiting = waiting.copy(waitingTaskCount = 2, runningTaskCount = 1)
        assertEquals("2 Approve", AndroidLiveUpdateBuilder.buildRenderSpec(multiWaiting).shortCriticalText)
        assertEquals("待确认 2", AndroidLiveUpdateBuilder.buildRenderSpec(multiWaiting, isChinese = true).shortCriticalText)
        assertEquals("待确认", AndroidLiveUpdateBuilder.buildRenderSpec(waiting, isChinese = true).shortCriticalText)

        val multiDone = doneZeroDiff.copy(completedTaskCount = 3)
        assertEquals("3 done", AndroidLiveUpdateBuilder.buildRenderSpec(multiDone).shortCriticalText)
        assertEquals("完成 3", AndroidLiveUpdateBuilder.buildRenderSpec(multiDone, isChinese = true).shortCriticalText)
        assertEquals("已完成", AndroidLiveUpdateBuilder.buildRenderSpec(doneZeroDiff, isChinese = true).shortCriticalText)

        // Build real Android notification without crashing on Robolectric API 35
        // and verify it uses PocketIon's single-source monochrome status-bar icon.
        val notification = AndroidLiveUpdateBuilder.buildNotification(context, waiting)
        assertNotNull(notification)
        assertEquals(
            dev.antigravity.android.core.platform.R.drawable.ic_stat_brand,
            notification.smallIcon?.resId,
        )
        val openEndedNotification = AndroidLiveUpdateBuilder.buildNotification(context, openEnded)
        assertNotNull(openEndedNotification)
        assertFalse(
            "Running Live Update notification must not display a confusing local chronometer timer",
            openEndedNotification.extras.getBoolean(android.app.Notification.EXTRA_SHOW_CHRONOMETER, false),
        )
        assertNotNull(AndroidLiveUpdateBuilder.buildNotification(context, mixedBatch))

        // Stale snapshot stops timer/actions and shows calm task count + non-live hint (EN + ZH)
        val staleRunning = running.copy(
            startedAtEpochMs = 1_700_000_000_000L,
            lastUpdatedAtEpochMs = 1_700_000_000_000L,
        )
        val staleSpecEn = AndroidLiveUpdateBuilder.buildRenderSpec(
            staleRunning,
            isChinese = false,
            nowEpochMs = 1_700_000_000_000L + LiveProgressSnapshot.DEFAULT_STALE_TIMEOUT_MS,
        )
        assertTrue(staleSpecEn.isStale)
        assertEquals("1 task", staleSpecEn.shortCriticalText)
        assertEquals("Not live in background · Tap to check", staleSpecEn.subtitle)
        assertFalse(staleSpecEn.hasStopAction)
        assertFalse(staleSpecEn.requestPromotedOngoing)

        val staleMultiEn = AndroidLiveUpdateBuilder.buildRenderSpec(
            staleRunning.copy(isStale = true, runningTaskCount = 2, waitingTaskCount = 1),
            isChinese = false,
        )
        assertEquals("3 tasks", staleMultiEn.shortCriticalText)

        val staleSpecZh = AndroidLiveUpdateBuilder.buildRenderSpec(
            staleRunning.copy(isStale = true, runningTaskCount = 2),
            isChinese = true,
        )
        assertTrue(staleSpecZh.isStale)
        assertEquals("2 任务", staleSpecZh.shortCriticalText)
        assertEquals("后台未实时同步 · 点击查看最新进度", staleSpecZh.subtitle)
        val staleNotificationZh = AndroidLiveUpdateBuilder.buildNotification(
            context,
            staleRunning.copy(isStale = true),
            isChineseOverride = true,
        )
        assertNotNull(staleNotificationZh)
        assertEquals(
            "后台未实时同步 · 点击查看最新进度",
            staleNotificationZh.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString(),
        )

        // Active live sync interval stays strictly faster than idle full sync on both channels
        assertEquals(
            10.0,
            dev.antigravity.shared.protocol.ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                isLowPowerMode = false,
            ),
            0.001,
        )
        assertEquals(
            5.0,
            dev.antigravity.shared.protocol.ConnectionPowerPolicy.activeLiveSyncIntervalSeconds(
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.DIRECT_HOST,
                isLowPowerMode = false,
            ),
            0.001,
        )

        // Dismiss tracker suppresses re-posting for the same turn until next turn starts
        val dismissTracker = LiveUpdateDismissTracker()
        assertFalse(dismissTracker.isSuppressed("cas-rate-limiter", stepIndex = 4))
        dismissTracker.markUserDismissed("cas-rate-limiter", stepIndex = 4)
        assertTrue(dismissTracker.isSuppressed("cas-rate-limiter", stepIndex = 4))
        assertFalse(dismissTracker.isSuppressed("cas-rate-limiter", stepIndex = 5))

        // Manual cancel must suppress completion alert (matching desktop v2.22+ & iOS)
        assertFalse(
            AndroidLiveUpdateBuilder.shouldNotifyOnStatusTransition(
                previousStatus = CortexStepStatus.IN_PROGRESS,
                nextStatus = CortexStepStatus.CANCELLED,
                wasManuallyCancelled = true,
            )
        )
        assertTrue(
            AndroidLiveUpdateBuilder.shouldNotifyOnStatusTransition(
                previousStatus = CortexStepStatus.IN_PROGRESS,
                nextStatus = CortexStepStatus.WAITING,
                wasManuallyCancelled = false,
            )
        )
    }

    @Test
    fun statusAlertNotificationSpecAndActionsMatchPlatformPolicy() {
        // Standalone status alert specs & deterministic per-cascade notification IDs
        val approvalEvent = ConversationNotificationEvent(
            id = "notif-cas-1-1",
            cascadeId = "cas-approval-1",
            title = "Merge release PR",
            previousStatus = CortexStepStatus.IN_PROGRESS,
            newStatus = CortexStepStatus.WAITING,
            stepIndex = 5,
            totalSteps = 7,
            pendingActionPreview = "gh pr merge 42 --squash",
            isApproval = true,
        )
        val approvalSpecEn = AndroidLiveUpdateBuilder.buildStatusAlertSpec(approvalEvent, isChinese = false)
        assertEquals(AndroidLiveUpdateBuilder.CHANNEL_WAITING_ALERTS, approvalSpecEn.channelId)
        assertTrue(approvalSpecEn.isApproval)
        assertTrue(approvalSpecEn.requiresBiometricApprovalAction)
        assertTrue(approvalSpecEn.hasDenyAction)
        assertTrue(approvalSpecEn.body.contains("gh pr merge 42 --squash"))
        assertTrue(approvalSpecEn.notificationId >= 50_000)
        assertTrue(approvalSpecEn.notificationId != 4091)

        val approvalSpecZh = AndroidLiveUpdateBuilder.buildStatusAlertSpec(approvalEvent, isChinese = true)
        assertTrue(approvalSpecZh.body.contains("需要你确认"))

        val doneEvent = ConversationNotificationEvent(
            id = "notif-cas-2-2",
            cascadeId = "cas-done-2",
            title = "Refactor parser",
            previousStatus = CortexStepStatus.IN_PROGRESS,
            newStatus = CortexStepStatus.DONE,
            isApproval = false,
        )
        val doneAlertSpec = AndroidLiveUpdateBuilder.buildStatusAlertSpec(doneEvent, isChinese = false)
        assertEquals(AndroidLiveUpdateBuilder.CHANNEL_STATUS_ALERTS, doneAlertSpec.channelId)
        assertFalse(doneAlertSpec.requiresBiometricApprovalAction)
        assertFalse(doneAlertSpec.hasDenyAction)
        assertTrue(doneAlertSpec.notificationId != approvalSpecEn.notificationId)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val contentPi = android.app.PendingIntent.getActivity(
            context,
            1,
            Intent("test.open"),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val approvePi = android.app.PendingIntent.getActivity(
            context,
            2,
            Intent("test.approve"),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val denyPi = android.app.PendingIntent.getBroadcast(
            context,
            3,
            Intent("test.deny"),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val builtApproval = AndroidLiveUpdateBuilder.buildStatusAlertNotification(
            context = context,
            event = approvalEvent,
            contentIntent = contentPi,
            approveIntent = approvePi,
            denyIntent = denyPi,
            isChinese = false,
        )
        assertEquals(2, builtApproval.actions?.size ?: 0)
        assertEquals(
            dev.antigravity.android.core.platform.R.drawable.ic_stat_brand,
            builtApproval.smallIcon?.resId,
        )
        val builtDone = AndroidLiveUpdateBuilder.buildStatusAlertNotification(
            context = context,
            event = doneEvent,
            contentIntent = contentPi,
            approveIntent = null,
            denyIntent = null,
            isChinese = false,
        )
        assertEquals(0, builtDone.actions?.size ?: 0)
    }

    @Test
    fun biometricPolicyAndShareParserAndPlatformStoresWorkCorrectly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // High-risk interactions require biometric verification
        assertTrue(BiometricApprovalPolicy.requiresBiometric(RequestedInteraction.MemberKind.RUN_COMMAND))
        assertTrue(BiometricApprovalPolicy.requiresBiometric(RequestedInteraction.MemberKind.WORKFLOW_SCRIPT))
        assertTrue(BiometricApprovalPolicy.requiresBiometric(RequestedInteraction.MemberKind.APPROVAL_INTERACTION))
        assertFalse(BiometricApprovalPolicy.requiresBiometric(RequestedInteraction.MemberKind.ASK_QUESTION))

        // Share intent extraction (text + URL)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Production Error Stack")
            putExtra(Intent.EXTRA_TEXT, "See https://github.com/acme/ledger-svc/pull/42")
        }
        val parsedShare = AndroidSharePayloadParser.parse(context, shareIntent)
        assertNotNull(parsedShare)
        assertEquals("Production Error Stack", parsedShare!!.subject)
        assertTrue(parsedShare.text.contains("pull/42"))

        // Preferences & Projection storage round-trip
        val prefs = AndroidPreferencesStore(context, prefsName = "test_prefs_unit")
        prefs.putString("theme", "OBSIDIAN")
        assertEquals("OBSIDIAN", prefs.getString("theme"))
        prefs.putString("theme", null)
        assertNull(prefs.getString("theme"))

        val storage = AndroidProjectionStorage(context)
        storage.writeText("unit-test.json", """{"ok":true}""")
        assertEquals("""{"ok":true}""", storage.readText("unit-test.json"))
        storage.delete("unit-test.json")
        assertNull(storage.readText("unit-test.json"))
    }

    @Test
    fun cloudRelayCookieBridgeNormalizesShortDomainAndSanitizesWebViewUserAgent() {
        val urls = dev.antigravity.android.core.platform.CloudRelayCookieBridge.urlsForHost("antigravity.google")
        assertTrue(urls.contains("https://antigravity.google"))
        assertTrue(urls.contains("https://antigravity.google.com"))
        assertTrue(urls.contains("https://google.com"))

        val normalized = dev.antigravity.android.ui.pairing.normalizeRelayStartUrl("https://antigravity.google/r/test-id")
        assertEquals("https://antigravity.google.com/r/test-id", normalized)
        val normalizedSubdomain = dev.antigravity.android.ui.pairing.normalizeRelayStartUrl("https://staging.antigravity.google/r/test-id")
        assertEquals("https://staging.antigravity.google.com/r/test-id", normalizedSubdomain)
        assertTrue(dev.antigravity.android.ui.pairing.isRelayHostUrl("https://antigravity.google.com/r/test-id"))
        assertTrue(dev.antigravity.android.ui.pairing.isRelayHostUrl("https://antigravity.google/r/test-id"))
        assertFalse(dev.antigravity.android.ui.pairing.isRelayHostUrl("https://accounts.google.com/signin"))

        val captured = dev.antigravity.android.ui.pairing.CloudRelayCapturedSession(
            cookieHeader = "SAPISID=test; SID=test",
            relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            authUser = "0",
            finalUrl = "https://antigravity.google.com/r/test-id",
        )
        assertEquals(
            "https://antigravity.google.com/r/test-id",
            dev.antigravity.shared.model.RemoteHostInstance.resolveEffectiveRelayTarget(
                scannedInput = "https://antigravity.google/r/test-id",
                webViewFinalUrl = captured.finalUrl,
            ),
        )

        val sanitizedUa = dev.antigravity.android.ui.pairing.sanitizeGoogleOAuthUserAgent(
            "Mozilla/5.0 (Linux; Android 15; Pixel 9; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36",
        )
        assertFalse("WebView `; wv)` marker must be stripped for Google OAuth", sanitizedUa.contains("; wv)"))
        assertFalse(sanitizedUa.contains("Version/4.0"))
        assertTrue(sanitizedUa.contains("Chrome/131.0.0.0"))

        // Android evaluateJavascript result decoding (JSON-quoted string vs null/empty/short)
        val fakeKey = "AI" + "zaSyANDROIDWIZKEY00000000000000000000"
        assertEquals(fakeKey, dev.antigravity.android.ui.pairing.parseEvaluateJsStringResult("\"$fakeKey\""))
        assertNull(dev.antigravity.android.ui.pairing.parseEvaluateJsStringResult("null"))
        assertNull(dev.antigravity.android.ui.pairing.parseEvaluateJsStringResult("\"\""))
        assertNull(dev.antigravity.android.ui.pairing.parseEvaluateJsStringResult("\"short\""))

        // DOM inspection script covers ConfigService.API_KEY + WIZ_global_data + inline scripts,
        // excludes Firebase/Feedback third-party keys, and never hardcodes any AIza literal
        val inspectJs = dev.antigravity.android.ui.pairing.ANDROID_API_KEY_INSPECT_JS
        assertTrue(inspectJs.contains("WIZ_global_data"))
        assertTrue(inspectJs.contains("WIu0Nc"))
        assertTrue(inspectJs.contains("antigravity-relay-api-key"))
        assertTrue(inspectJs.contains("ConfigService"))
        assertTrue(inspectJs.contains("feedback_oneplatform_api_key"))
        assertTrue(inspectJs.contains("authdomain"))
        assertFalse("Inspect script must split prefix instead of hardcoding AIza literal", inspectJs.contains("AI" + "za"))

        // XHR/fetch capture hook uses strict allowlist rejecting Firebase & Feedback API keys
        val captureJs = dev.antigravity.android.ui.pairing.ANDROID_API_KEY_CAPTURE_JS
        assertTrue(captureJs.contains("isAllowedRelayFallbackUrl"))
        assertTrue(captureJs.contains("jetskiremoteagentproxyservice"))
        assertTrue(captureJs.contains("firebase"))
        assertTrue(captureJs.contains("fcmregistrations"))
        assertTrue(captureJs.contains("feedback-pa"))
        assertTrue(captureJs.contains("aicode.clients6.google.com"))

        // Effective relay target resolves WebView finalUrl and canonicalizes vanity host
        val resolved = dev.antigravity.shared.model.RemoteHostInstance.resolveEffectiveRelayTarget(
            scannedInput = "https://antigravity.google/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            webViewFinalUrl = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2?authuser=1",
        )
        assertEquals("https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2?authuser=1", resolved)
        val resolvedNoFinal = dev.antigravity.shared.model.RemoteHostInstance.resolveEffectiveRelayTarget(
            scannedInput = "https://antigravity.google/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
            webViewFinalUrl = null,
        )
        assertEquals("https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2", resolvedNoFinal)
    }

    @Test
    fun projectionStorageCachesStepsInMemoryLruAndClearsCleanly() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = AndroidProjectionStorage(context)
        val cid = "cas-lru-unit-test"
        val steps = listOf(
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Check LRU cache",
            ),
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = dev.antigravity.shared.model.CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Cached in RAM + disk"),
            ),
        )

        storage.saveSteps(cid, steps)
        val loaded = storage.loadSteps(cid)
        assertEquals(2, loaded.size)
        assertEquals("Check LRU cache", loaded[0].userInput)
        assertEquals("Cached in RAM + disk", loaded[1].plannerResponse?.response)

        storage.clearAll()
        assertTrue(storage.loadSteps(cid).isEmpty())

        // Bounded disk LRU eviction caps persisted steps_*.json files while retaining newest entries
        val boundedStorage = AndroidProjectionStorage(
            context = context,
            maxPersistedStepFiles = 4,
            maxPersistedStepsBytes = 1024L * 1024L,
        )
        boundedStorage.clearAll()
        for (idx in 1..6) {
            val lruCid = "cas-disk-lru-$idx"
            boundedStorage.saveSteps(
                lruCid,
                listOf(
                    dev.antigravity.shared.model.CascadeStep(
                        cascadeId = lruCid,
                        stepIndex = 0,
                        type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Disk LRU entry $idx",
                    ),
                ),
            )
            Thread.sleep(15L)
        }
        val projectionsDir = java.io.File(context.applicationContext.filesDir, "projections")
        val remainingStepFiles = projectionsDir.listFiles { f ->
            f.isFile && f.name.startsWith("steps_") && f.name.endsWith(".json")
        }.orEmpty()
        assertTrue(
            "Expected at most 4 persisted step files after LRU eviction, got ${remainingStepFiles.size}",
            remainingStepFiles.size <= 4,
        )
        val freshReader = AndroidProjectionStorage(context = context, maxPersistedStepFiles = 4)
        assertEquals(1, freshReader.loadSteps("cas-disk-lru-6").size)
        boundedStorage.clearAll()
    }

    @Test
    fun projectionStorageHardDiskTtlPurgesExpiredStepFilesWhilePreservingFreshOnes() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val ttlStorage = AndroidProjectionStorage(
            context = context,
            maxStepCacheAgeMs = 60_000L,
        )
        ttlStorage.clearAll()

        val expiredCid = "ttl-expired-chat"
        val freshCid = "ttl-fresh-chat"
        val expiredSteps = listOf(
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = expiredCid,
                stepIndex = 0,
                type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Old prompt",
            ),
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = expiredCid,
                stepIndex = 1,
                type = dev.antigravity.shared.model.CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Old reply"),
            ),
        )
        val freshSteps = listOf(
            dev.antigravity.shared.model.CascadeStep(
                cascadeId = freshCid,
                stepIndex = 0,
                type = dev.antigravity.shared.model.CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Fresh prompt",
            ),
        )
        ttlStorage.saveSteps(expiredCid, expiredSteps)
        ttlStorage.saveSteps(freshCid, freshSteps)

        // Backdate expired step file past the 60s hard TTL.
        val projectionsDir = java.io.File(context.applicationContext.filesDir, "projections")
        val expiredFile = java.io.File(projectionsDir, "steps_$expiredCid.json")
        assertTrue(expiredFile.exists())
        assertTrue(expiredFile.setLastModified(System.currentTimeMillis() - 120_000L))

        val freshReader = AndroidProjectionStorage(
            context = context,
            maxStepCacheAgeMs = 60_000L,
        )
        assertTrue(
            "Expired disk step cache file must be purged on load",
            freshReader.loadSteps(expiredCid).isEmpty(),
        )
        assertFalse(
            "Expired disk step cache file must be deleted from disk",
            expiredFile.exists(),
        )
        assertEquals(1, freshReader.loadSteps(freshCid).size)
        ttlStorage.clearAll()
    }

    @Test
    fun scrollOcclusionMetricsDetectsContentCoveredByComposer() {
        val thresholdPx = 48

        // Empty list is never occluded
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 0,
                lastVisibleItemIndex = -1,
                lastVisibleItemBottomPx = 0,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // Short list fitting well above composer is not occluded
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 3,
                lastVisibleItemIndex = 2,
                lastVisibleItemBottomPx = 420,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // Long list resting at the exact bottom (0px past viewportEnd - afterContentPadding) is not occluded
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 20,
                lastVisibleItemIndex = 19,
                lastVisibleItemBottomPx = 982,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // Small jitter within threshold (30px <= 48px) does not trigger spuriously
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 20,
                lastVisibleItemIndex = 19,
                lastVisibleItemBottomPx = 1012,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // Scrolling up so the last item extends > threshold below the unobscured bottom edge IS occluded
        assertTrue(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 20,
                lastVisibleItemIndex = 19,
                lastVisibleItemBottomPx = 1040,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // When newer items are completely off-screen below the composer, it is always occluded
        assertTrue(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isLazyListContentOccludedBelow(
                totalItemsCount = 20,
                lastVisibleItemIndex = 17,
                lastVisibleItemBottomPx = 960,
                viewportEndOffsetPx = 1000,
                afterContentPaddingPx = 18,
                thresholdPx = thresholdPx,
            ),
        )

        // ScrollState: unmeasured (Int.MAX_VALUE), non-scrollable (0), at bottom, and scrolled up
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = 0,
                maxValuePx = Int.MAX_VALUE,
                thresholdPx = thresholdPx,
            ),
        )
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = 0,
                maxValuePx = 0,
                thresholdPx = thresholdPx,
            ),
        )
        assertFalse(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = 800,
                maxValuePx = 800,
                thresholdPx = thresholdPx,
            ),
        )
        assertTrue(
            dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics.isScrollStateContentOccludedBelow(
                scrollValuePx = 700,
                maxValuePx = 800,
                thresholdPx = thresholdPx,
            ),
        )
    }

    @Test
    fun androidSecretStoreStripsCloudRelayTokensPurgesLegacyPlaintextAndGuardsWebViewJs() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "test_secret_hygiene_prefs"
        val rawPrefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        rawPrefs.edit().clear().commit()

        val secretStore = dev.antigravity.android.core.platform.AndroidSecretStore(
            context = context,
            prefsName = prefsName,
        )
        val relayKey = "AI" + "zaSyANDROIDSECRET0000000000000000000"
        secretStore.saveCredentials(
            dev.antigravity.shared.platform.SavedBackendCredentials(
                endpointUrlString = "https://antigravity.google.com/r/a1b2c3d4-0001-4000-8000-000000000001-v2",
                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                hostname = "MacBook Pro",
                csrfToken = "should-be-stripped",
                sessionCookie = "SAPISID=raw_secret_cookie; SID=raw_sid; _ga=drop_analytics; NID=drop_ad",
                authUser = "0",
                resolvedInstanceUuid = "a1b2c3d4-0001-4000-8000-000000000001-v2",
                relayApiKey = relayKey,
            ),
        )

        val loaded = secretStore.loadCredentials()
        assertNotNull(loaded)
        assertNull(
            "AndroidSecretStore must keep Cloud Relay cookies exclusively in CookieManager (never duplicated in Encrypted Keystore)",
            loaded!!.sessionCookie,
        )
        assertNull("AndroidSecretStore must strip csrfToken on Cloud Relay credentials", loaded.csrfToken)
        assertEquals(relayKey, loaded.relayApiKey)

        // OAuth Bearer / ya29.* tokens are completely rejected and scrubbed to null
        secretStore.saveCredentials(loaded.copy(sessionCookie = "Bearer ya29.a0AfH6SM_oauth"))
        assertNull(secretStore.loadCredentials()?.sessionCookie)

        // Verify headless renewer distinguishes interactive Google Sign-In pages from passive cookie bounces & relay pages
        assertTrue(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://accounts.google.com/v3/signin/identifier?continue=https%3A%2F%2Fantigravity.google.com",
            ),
        )
        assertTrue(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fantigravity.google.com",
            ),
        )
        assertFalse(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://accounts.google.com/CheckCookie?continue=https%3A%2F%2Fantigravity.google.com",
            ),
        )
        assertFalse(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://accounts.google.com/RotateCookiesPage?origin=https://antigravity.google.com",
            ),
        )
        assertFalse(
            dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer.isInteractiveGoogleSignInUrl(
                "https://antigravity.google.com/",
            ),
        )

        // Verify SharedPreferences NEVER contains unencrypted `v1:b64:` or raw cookie values on disk
        for ((_, rawVal) in rawPrefs.all) {
            val strVal = rawVal?.toString().orEmpty()
            assertFalse("SharedPreferences must never write v1:b64: plaintext fallback", strVal.startsWith("v1:b64:"))
            assertFalse("SharedPreferences must never contain raw SAPISID cookie", strVal.contains("raw_secret_cookie"))
        }

        // Legacy `v1:b64:` entry is migrated/purged off disk immediately upon read
        val legacyB64 = "v1:b64:" + android.util.Base64.encodeToString(
            "legacy-secret-payload".toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP,
        )
        rawPrefs.edit().putString("legacy_key", legacyB64).commit()
        assertEquals("legacy-secret-payload", secretStore.readSecret("legacy_key"))
        val postMigrateRaw = rawPrefs.getString("legacy_key", null).orEmpty()
        assertFalse("Legacy v1:b64: entry must be purged or re-encrypted on first read", postMigrateRaw.startsWith("v1:b64:"))

        // Verify ANDROID_API_KEY_CAPTURE_JS exits on non-relay hosts BEFORE setting window globals or wrapping XHR/fetch
        val captureJs = dev.antigravity.android.ui.pairing.ANDROID_API_KEY_CAPTURE_JS
        val guardIdx = captureJs.indexOf("if (!onRelayOrigin) { return; }")
        val hookFlagIdx = captureJs.indexOf("window.__agRelayApiKeyHookInstalled = true")
        val xhrWrapIdx = captureJs.indexOf("XMLHttpRequest.prototype.open =")
        val fetchWrapIdx = captureJs.indexOf("window.fetch =")
        assertTrue("Relay origin guard must exist in ANDROID_API_KEY_CAPTURE_JS", guardIdx > 0)
        assertTrue("Relay origin guard must execute before setting window globals", guardIdx < hookFlagIdx)
        assertTrue("Relay origin guard must execute before wrapping XMLHttpRequest", guardIdx < xhrWrapIdx)
        assertTrue("Relay origin guard must execute before wrapping fetch", guardIdx < fetchWrapIdx)
    }

    @Test
    fun voiceDictationControllerCancelsSessionOnUserDeleteAndNeverRestoresStaleTranscript() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = dev.antigravity.android.ui.chat.VoiceDictationController(context)
        var draft = ""

        // Simulate a shared callback like ChatComposerCard (where onDraftChange invokes handleUserDraftChanged)
        val onDraftChange: (String) -> Unit = { updated ->
            controller.handleUserDraftChanged(updated)
            draft = updated
        }

        val (gen1, sid1) = controller.simulateActiveSessionForTest(
            existingDraft = draft,
            onDraftUpdated = onDraftChange,
        )
        assertTrue(controller.isRecording)
        assertTrue(controller.hasActiveSession)

        // Programmatic partial transcript updates draft without self-cancelling via re-entrant callback
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen1,
                draftSessionId = sid1,
                transcript = "帮我查一下登录日志",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("帮我查一下登录日志", draft)
        assertTrue(controller.isRecording)

        // No-op IME callback with identical text keeps dictation active
        controller.handleUserDraftChanged("帮我查一下登录日志")
        assertTrue(controller.isRecording)

        // User deletes all text -> active dictation cancels immediately
        onDraftChange("")
        assertEquals("", draft)
        assertFalse(controller.isRecording)
        assertFalse(controller.hasActiveSession)

        // Late cumulative partial or final result from the cancelled session MUST be ignored
        assertFalse(
            controller.dispatchTranscriptUpdate(
                generation = gen1,
                draftSessionId = sid1,
                transcript = "帮我查一下登录日志 顺便看下超时",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("", draft)

        // Starting a fresh dictation session after deletion uses empty prefix and never restores old speech
        val (gen2, sid2) = controller.simulateActiveSessionForTest(
            existingDraft = draft,
            onDraftUpdated = onDraftChange,
        )
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen2,
                draftSessionId = sid2,
                transcript = "只跑一下单元测试",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("只跑一下单元测试", draft)
        controller.stopRecording()
        assertFalse(controller.hasActiveSession)
    }

    @Test
    fun voiceDictationControllerCancelRestoresPrefixWaveformShiftsAndDirectSendWorks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = dev.antigravity.android.ui.chat.VoiceDictationController(context)
        var draft = "Keep typed prefix"
        val onDraftChange: (String) -> Unit = { updated ->
            controller.handleUserDraftChanged(updated)
            draft = updated
        }

        // 1. Start session with pre-existing draft, stream partial words + RMS waveform ticks
        val (gen1, sid1) = controller.simulateActiveSessionForTest(
            existingDraft = draft,
            onDraftUpdated = onDraftChange,
        )
        assertTrue(controller.isVoiceSessionUiActive)
        controller.pushRmsDbForTest(6.0f)
        assertEquals(
            dev.antigravity.shared.model.VoiceWaveformNormalizer.DEFAULT_BAR_COUNT,
            controller.waveformSamples.size,
        )
        assertTrue(controller.waveformSamples.last() > 0.2f)
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen1,
                draftSessionId = sid1,
                transcript = "and misspoken words",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("Keep typed prefix and misspoken words", draft)

        // 2. Cancel (`×`) restores exact original prefix, resets waveform, and blocks stale updates
        controller.cancelRecordingAndRestoreDraft()
        assertEquals("Keep typed prefix", draft)
        assertFalse(controller.isVoiceSessionUiActive)
        assertFalse(controller.hasActiveSession)
        assertTrue(controller.waveformSamples.all { it == 0f })
        assertFalse(
            controller.dispatchTranscriptUpdate(
                generation = gen1,
                draftSessionId = sid1,
                transcript = "late words after cancel",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("Keep typed prefix", draft)

        // 3. Stop-to-Edit (`■`) keeps dictated text intact and collapses recording UI
        val (gen2, sid2) = controller.simulateActiveSessionForTest(
            existingDraft = draft,
            onDraftUpdated = onDraftChange,
        )
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen2,
                draftSessionId = sid2,
                transcript = "plus fix",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("Keep typed prefix plus fix", draft)
        controller.stopRecordingAndKeepDraft()
        assertFalse(controller.isRecording)
        assertFalse(controller.isVoiceSessionUiActive)
        assertEquals("Keep typed prefix plus fix", draft)

        // 4. Direct-Send (`→`) completes cleanly with the latest draft
        var sendInvokedCount = 0
        val (gen3, sid3) = controller.simulateActiveSessionForTest(
            existingDraft = "",
            onDraftUpdated = onDraftChange,
        )
        assertTrue(
            controller.dispatchTranscriptUpdate(
                generation = gen3,
                draftSessionId = sid3,
                transcript = "run unit tests",
                onUpdate = onDraftChange,
            ),
        )
        assertEquals("run unit tests", draft)
        controller.finishRecordingAndSend {
            sendInvokedCount += 1
        }
        assertEquals(1, sendInvokedCount)
        assertFalse(controller.isVoiceSessionUiActive)
        assertFalse(controller.isFinishingForSend)
    }

    @Test
    fun voiceWaveformFeedScrollsContinuouslyAndPreservesBarsForCollapse() {
        val feed = dev.antigravity.android.ui.chat.VoiceWaveformFeed(capacity = 12)
        feed.resetForNewSession(isStarting = true)
        assertEquals(1f, feed.currentStartingBlend(), 0.0001f)

        // 1. Sub-slot scroll advances smoothly at 120Hz (~8.33ms frames) while crossfading out of starting shimmer
        val baseNanos = 1_000_000_000L
        feed.pushNormalizedRms(0.85f, nowNanos = baseNanos)
        feed.advance(
            frameTimeNanos = baseNanos,
            isStarting = false,
            isRecording = true,
            isFlushing = false,
            nowNanos = baseNanos,
        )
        feed.advance(
            frameTimeNanos = baseNanos + 25_000_000L,
            isStarting = false,
            isRecording = true,
            isFlushing = false,
            nowNanos = baseNanos + 25_000_000L,
        )
        assertTrue(feed.currentScrollFraction(isRecording = true) in 0.40f..0.55f)
        assertTrue(feed.currentLiveLevel() > 0.25f)
        assertTrue(feed.currentStartingBlend() < 1f)

        // 2. Crossing 55ms commits the smoothed live level into the rightmost ring slot
        feed.advance(
            frameTimeNanos = baseNanos + 60_000_000L,
            isStarting = false,
            isRecording = true,
            isFlushing = false,
            nowNanos = baseNanos + 60_000_000L,
        )
        val committedRightmost = feed.sampleAtLogicalIndex(11)
        assertTrue("Expected committed bar > 0.35f, got $committedRightmost", committedRightmost > 0.35f)
        assertTrue(feed.currentScrollFraction(isRecording = true) < 0.2f)

        // 3. Freezing for collapse preserves active bar heights so exit spring collapses smoothly
        feed.freezeForCollapse()
        assertEquals(committedRightmost, feed.sampleAtLogicalIndex(11), 0.0001f)
        assertEquals(0f, feed.currentScrollFraction(isRecording = false), 0.0001f)

        // 4. Starting a new session resets all bars cleanly to baseline dots
        feed.resetForNewSession(isStarting = true)
        assertEquals(0f, feed.sampleAtLogicalIndex(11), 0.0001f)
        assertEquals(0f, feed.currentLiveLevel(), 0.0001f)
    }

    @Test
    fun connectionStabilityPolicyAndDiagnosticsRedactionParity() {
        val policy = dev.antigravity.shared.protocol.ConnectionPowerPolicy
        assertEquals(
            listOf(2.0, 4.0, 8.0, 16.0, 32.0, 60.0),
            (0..5).map { policy.offlineBackoffBaseDelaySeconds(it, isLowPowerMode = false) },
        )
        assertEquals(
            listOf(4.0, 8.0, 16.0, 32.0, 64.0, 120.0),
            (0..5).map { policy.offlineBackoffBaseDelaySeconds(it, isLowPowerMode = true) },
        )
        assertEquals(3_000L, policy.NETWORK_UNSATISFIED_DEBOUNCE_MS)
        assertEquals(12_000L, policy.SHORT_BACKGROUND_GRACE_MS)
        assertEquals(2_500L, policy.SOFT_OFFLINE_RECHECK_DELAY_MS)
        assertEquals(3, policy.STREAM_SHORT_POLL_DEGRADATION_THRESHOLD)

        val coordinator = dev.antigravity.shared.domain.AntigravityCoreCoordinator()
        coordinator.connectionStore.recordDiagnosticEvent(
            code = "android-diag",
            detail = "SAPISID=secret_cookie Bearer tok_abc AI" + "zaSyANDROIDSECRET0000000000000000000",
        )
        val report = coordinator.connectionDiagnosticsReport()
        assertTrue(report.contains("android-diag"))
        assertFalse(report.contains("secret_cookie"))
        assertFalse(report.contains("tok_abc"))
        assertFalse(report.contains("ANDROIDSECRET"))
        kotlinx.coroutines.runBlocking { coordinator.close() }
    }

    @Test
    fun markdownInlinePillSpacingAvoidsDoubleGapAroundFullWidthCjkPunctuation() {
        val policy = dev.antigravity.android.core.ui.components.MarkdownPillSpacingPolicy

        // Full-width punctuation with built-in trailing whitespace must NOT get extra leading kern before a pill
        for (ch in listOf('：', '，', '。', '、', '；', '）', '】', '」')) {
            assertFalse("Expected no extra leading kern after '$ch'", policy.shouldAddLeadingSpacing(ch))
        }
        // Opening brackets and normal CJK/Latin glyphs DO need leading breathing room before a pill
        for (ch in listOf('（', '【', '库', 'a', '1', '(')) {
            assertTrue("Expected leading kern after '$ch'", policy.shouldAddLeadingSpacing(ch))
        }

        // Full-width opening punctuation with built-in leading whitespace must NOT get extra trailing kern after a pill
        for (ch in listOf('（', '【', '「', '《', '“')) {
            assertFalse("Expected no extra trailing kern before '$ch'", policy.shouldAddTrailingSpacing(ch))
        }
        // Closing punctuation and normal CJK/Latin glyphs DO need trailing breathing room after a pill
        for (ch in listOf('）', '，', '。', '中', 'a', ')')) {
            assertTrue("Expected trailing kern before '$ch'", policy.shouldAddTrailingSpacing(ch))
        }
    }

    @Test
    fun hostSwitcherMenuIconsUseBrandPeriwinkleWhenSelectedAcrossThemes() {
        for (darkTheme in listOf(true, false)) {
            val colors = AntigravityDesignTokens.extendedColors(darkTheme = darkTheme)
            assertEquals(colors.accentPeriwinkle, hostScopeMenuIconTint(colors, isSelected = true))
            assertEquals(colors.inkSecondary, hostScopeMenuIconTint(colors, isSelected = false))

            assertEquals(
                colors.accentPeriwinkle.copy(alpha = 1.0f),
                hostDeviceMenuGlyphColor(colors, isOnline = true, isSelected = true),
            )
            assertEquals(
                colors.accentPeriwinkle.copy(alpha = 0.82f),
                hostDeviceMenuGlyphColor(colors, isOnline = false, isSelected = true),
            )
            assertEquals(
                colors.inkReading.copy(alpha = 0.90f),
                hostDeviceMenuGlyphColor(colors, isOnline = true, isSelected = false),
            )
            assertEquals(
                colors.inkReading.copy(alpha = 0.48f),
                hostDeviceMenuGlyphColor(colors, isOnline = false, isSelected = false),
            )
        }
    }
}
