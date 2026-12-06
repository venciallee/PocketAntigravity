package dev.antigravity.shared.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceLocaleResolverTest {
    private val iosSupportedLocales = setOf(
        "en_US",
        "en_GB",
        "en_CN",
        "zh_CN",
        "zh_TW",
        "zh_HK",
        "ja_JP",
        "ko_KR",
    )

    @Test
    fun chinesePhoneWithEnglishBundleLocaleCurrentResolvesToZhCN() {
        val candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("zh-Hans-CN", "en-US"),
            activeKeyboardLanguage = null,
            fallbackLocaleTag = "en_CN",
        )
        assertEquals("zh-CN", candidates.first())
        assertEquals("zh_CN", VoiceLocaleResolver.resolveBestLocaleTag(candidates, iosSupportedLocales))
    }

    @Test
    fun chinesePhoneWithUsRegionResolvesToZhCN() {
        val candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("zh-Hans-US", "en-US"),
            fallbackLocaleTag = "en_US",
        )
        assertEquals("zh-CN", candidates.first())
        assertEquals("zh_CN", VoiceLocaleResolver.resolveBestLocaleTag(candidates, iosSupportedLocales))
    }

    @Test
    fun traditionalChineseVariantsResolveToTaiwanAndHongKong() {
        val twCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("zh-Hant-TW", "en-US"),
            fallbackLocaleTag = "en_TW",
        )
        assertEquals("zh_TW", VoiceLocaleResolver.resolveBestLocaleTag(twCandidates, iosSupportedLocales))

        val hkCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("zh-Hant-HK", "en-US"),
            fallbackLocaleTag = "en_HK",
        )
        assertEquals("zh_HK", VoiceLocaleResolver.resolveBestLocaleTag(hkCandidates, iosSupportedLocales))
    }

    @Test
    fun englishPhoneWithChineseInAppLanguageResolvesToZhCN() {
        val candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ZH_HANS,
            systemPreferredLanguages = listOf("en-US"),
            fallbackLocaleTag = "en_US",
        )
        assertEquals("zh-CN", candidates.first())
        assertEquals("zh_CN", VoiceLocaleResolver.resolveBestLocaleTag(candidates, iosSupportedLocales))
    }

    @Test
    fun englishPhoneWithChineseKeyboardActiveResolvesToZhCN() {
        val candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("en-US", "zh-Hans-CN"),
            activeKeyboardLanguage = "zh-Hans",
            fallbackLocaleTag = "en_US",
        )
        assertEquals("zh-CN", candidates.first())
        assertEquals("zh_CN", VoiceLocaleResolver.resolveBestLocaleTag(candidates, iosSupportedLocales))
    }

    @Test
    fun chinesePhoneWithTemporaryEnglishKeyboardStillResolvesToZhCN() {
        val candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("zh-Hans-CN", "en-US"),
            activeKeyboardLanguage = "en-US",
            fallbackLocaleTag = "en_CN",
        )
        assertEquals("zh-CN", candidates.first())
        assertEquals("zh_CN", VoiceLocaleResolver.resolveBestLocaleTag(candidates, iosSupportedLocales))
    }

    @Test
    fun explicitPreferenceOverridesSystemAndAppLanguage() {
        val enCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.EN_US,
            appLanguage = AppLanguage.ZH_HANS,
            systemPreferredLanguages = listOf("zh-Hans-CN"),
            activeKeyboardLanguage = "zh-Hans",
            fallbackLocaleTag = "zh_CN",
        )
        assertEquals("en-US", enCandidates.first())
        assertEquals("en_US", VoiceLocaleResolver.resolveBestLocaleTag(enCandidates, iosSupportedLocales))

        val zhCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.ZH_CN,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("en-US"),
            activeKeyboardLanguage = "en-US",
            fallbackLocaleTag = "en_US",
        )
        assertEquals("zh-CN", zhCandidates.first())
        assertEquals("zh_CN", VoiceLocaleResolver.resolveBestLocaleTag(zhCandidates, iosSupportedLocales))
    }

    @Test
    fun primaryLanguageFallbackAndResilientEnumSerialization() {
        val jaCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("ja-US"),
        )
        assertEquals("ja_JP", VoiceLocaleResolver.resolveBestLocaleTag(jaCandidates, iosSupportedLocales))

        val json = Json { ignoreUnknownKeys = true }
        val encoded = json.encodeToString(VoiceDictationLanguage.ZH_CN)
        assertEquals(VoiceDictationLanguage.ZH_CN, json.decodeFromString<VoiceDictationLanguage>(encoded))
        assertEquals(VoiceDictationLanguage.AUTO, json.decodeFromString<VoiceDictationLanguage>("\"future-locale-v9\""))

        assertEquals("中文", VoiceLocaleResolver.shortDisplayLabelForLocale("zh_CN"))
        assertEquals("繁體", VoiceLocaleResolver.shortDisplayLabelForLocale("zh-TW"))
        assertEquals("粵語", VoiceLocaleResolver.shortDisplayLabelForLocale("zh-HK"))
        assertEquals("EN", VoiceLocaleResolver.shortDisplayLabelForLocale("en-US"))
    }

    @Test
    fun englishOsBilingualUserWithInstalledChineseKeyboardPrefersChineseFirst() {
        val candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("en-US"),
            activeKeyboardLanguage = null,
            installedKeyboardLanguages = listOf("en-US", "zh-Hans"),
            fallbackLocaleTag = "en_US",
        )
        assertEquals("zh-CN", candidates.first())
        assertEquals(
            listOf("zh-CN", "en-US"),
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates),
        )
    }

    @Test
    fun englishOsUserWithSecondaryChineseSystemLanguagePrefersChineseFirst() {
        val candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("en-US", "zh-Hans-CN"),
            activeKeyboardLanguage = null,
            fallbackLocaleTag = "en_US",
        )
        assertEquals("zh-CN", candidates.first())
        assertEquals(
            listOf("zh-CN", "en-US"),
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates),
        )
    }

    @Test
    fun pureEnglishUserRemainsEnglishFirstWithOptionalBilingualFallback() {
        val candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("en-US"),
            activeKeyboardLanguage = null,
            installedKeyboardLanguages = listOf("en-US"),
            contextTextHint = "Fix the authentication timeout in the relay client",
            fallbackLocaleTag = "en_US",
        )
        assertEquals("en-US", candidates.first())
        assertEquals(
            listOf("en-US"),
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates, includeBilingualFallback = false),
        )
        assertEquals(
            listOf("en-US", "zh-CN"),
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates, includeBilingualFallback = true),
        )
    }

    @Test
    fun conversationContextHintAndLastDetectedLocaleGuideAutoSelection() {
        val zhContextCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("en-US"),
            installedKeyboardLanguages = listOf("en-US"),
            contextTextHint = "帮我排查一下登录超时的问题",
            lastDetectedLocaleTag = "en-US",
            fallbackLocaleTag = "en_US",
        )
        assertEquals("zh-CN", zhContextCandidates.first())

        val enFollowUpCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference = VoiceDictationLanguage.AUTO,
            appLanguage = AppLanguage.ENGLISH,
            systemPreferredLanguages = listOf("en-US", "zh-Hans-CN"),
            installedKeyboardLanguages = listOf("en-US", "zh-Hans"),
            contextTextHint = "Please refactor the retry queue and add unit tests",
            lastDetectedLocaleTag = "en-US",
            fallbackLocaleTag = "en_US",
        )
        assertEquals("en-US", enFollowUpCandidates.first())
        assertEquals(
            listOf("en-US", "zh-CN"),
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(enFollowUpCandidates),
        )
    }

    @Test
    fun autoDetectProbeTriggersAndWinnerSelection() {
        val fluentEnglish = VoiceTranscriptCandidate(
            localeTag = "en-US",
            text = "Please refactor the voice recognizer to detect languages automatically.",
            averageConfidence = 0.92,
            hasPopulatedConfidence = true,
        )
        assertFalse(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary = fluentEnglish,
                alternateLocaleTag = "zh-CN",
                activeSpeechDurationMs = 2200,
                isFinal = true,
            ),
        )

        val emptyPrimary = VoiceTranscriptCandidate(localeTag = "en-US", text = "")
        assertFalse(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary = emptyPrimary,
                alternateLocaleTag = "zh-CN",
                activeSpeechDurationMs = 900,
                isFinal = false,
            ),
        )
        assertTrue(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary = emptyPrimary,
                alternateLocaleTag = "zh-CN",
                activeSpeechDurationMs = 1700,
                isFinal = false,
            ),
        )

        val garbledEn = VoiceTranscriptCandidate(
            localeTag = "en-US",
            text = "knee how bang washy shot",
            averageConfidence = 0.41,
            hasPopulatedConfidence = true,
        )
        val crispZh = VoiceTranscriptCandidate(
            localeTag = "zh-CN",
            text = "你好帮我修一下",
            averageConfidence = 0.91,
            hasPopulatedConfidence = true,
        )
        assertTrue(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary = garbledEn,
                alternateLocaleTag = "zh-CN",
                activeSpeechDurationMs = 1500,
                isFinal = true,
            ),
        )
        assertEquals(
            crispZh,
            VoiceLocaleResolver.chooseBetterAutoDetectTranscript(garbledEn, crispZh),
        )

        val zhRecognizedEn = VoiceTranscriptCandidate(
            localeTag = "zh-CN",
            text = "please refactor the authentication middleware",
            averageConfidence = 0.79,
            hasPopulatedConfidence = true,
        )
        val enRefined = VoiceTranscriptCandidate(
            localeTag = "en-US",
            text = "Please refactor the authentication middleware.",
            averageConfidence = 0.93,
            hasPopulatedConfidence = true,
        )
        assertTrue(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary = zhRecognizedEn,
                alternateLocaleTag = "en-US",
                activeSpeechDurationMs = 2100,
                isFinal = true,
            ),
        )
        assertEquals(
            enRefined,
            VoiceLocaleResolver.chooseBetterAutoDetectTranscript(zhRecognizedEn, enRefined),
        )

        val mixedCnEn = VoiceTranscriptCandidate(
            localeTag = "zh-CN",
            text = "帮我重构一下 VoiceInputManager 的冷启动逻辑",
            averageConfidence = 0.89,
            hasPopulatedConfidence = true,
        )
        assertFalse(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary = mixedCnEn,
                alternateLocaleTag = "en-US",
                activeSpeechDurationMs = 2400,
                isFinal = true,
            ),
        )

        assertEquals("zh-CN", VoiceLocaleResolver.inferLocaleTagFromText("帮我修一下 bug"))
        assertEquals("en-US", VoiceLocaleResolver.inferLocaleTagFromText("Fix the timeout in relay client"))
        assertEquals("ja-JP", VoiceLocaleResolver.inferLocaleTagFromText("こんにちは世界"))
        assertEquals("ko-KR", VoiceLocaleResolver.inferLocaleTagFromText("안녕하세요 테스트"))
        assertNull(VoiceLocaleResolver.inferLocaleTagFromText("ok"))
    }

    @Test
    fun draftSessionDropsStaleTranscriptAfterUserDeletesAndStartsCleanNextSession() {
        val session = VoiceDictationDraftSession()

        // 1. First dictation session writes partial transcript
        val s1 = session.beginSession(existingDraft = "")
        val firstDraft = session.applyTranscript(sessionId = s1, transcript = "帮我查一下日志")
        assertEquals("帮我查一下日志", firstDraft)
        assertTrue(session.isActive)

        // Programmatic echo of the same draft must NOT cancel the session
        assertFalse(session.handleDraftChanged("帮我查一下日志"))
        assertTrue(session.isActive)

        // 2. User deletes the dictated text -> session cancels immediately
        assertTrue(session.handleDraftChanged(""))
        assertFalse(session.isActive)

        // 3. Delayed cumulative partial, final, or alternate-language probe from s1 MUST be dropped
        assertNull(session.applyTranscript(sessionId = s1, transcript = "帮我查一下日志 新的内容"))
        assertNull(session.applyTranscript(sessionId = s1, transcript = "帮我查一下日志。"))

        // 4. New dictation session starts cleanly from empty draft without copying old history
        val s2 = session.beginSession(existingDraft = "")
        assertEquals("重跑一下单元测试", session.applyTranscript(sessionId = s2, transcript = "重跑一下单元测试"))
        session.finishSession(s2)
        assertFalse(session.isActive)
    }

    @Test
    fun draftSessionPreservesPrefixUntilUserEditsAndSupportsMidSessionLanguageSwitch() {
        val session = VoiceDictationDraftSession()

        val s1 = session.beginSession(existingDraft = "Fix bug")
        assertEquals("Fix bug knee how", session.applyTranscript(sessionId = s1, transcript = "knee how"))
        assertFalse(session.handleDraftChanged("Fix bug knee how"))

        // Mid-session alternate-language switch replaces garbled transcript cleanly while keeping prefix
        session.resetLiveTranscript(s1)
        assertEquals("Fix bug 你好", session.applyTranscript(sessionId = s1, transcript = "你好"))
        assertFalse(session.handleDraftChanged("Fix bug 你好"))

        // Partial user deletion cancels session and blocks stale flush
        assertTrue(session.handleDraftChanged("Fix bug"))
        assertNull(session.applyTranscript(sessionId = s1, transcript = "你好世界"))

        // Next session appends only new speech onto the remaining prefix
        val s2 = session.beginSession(existingDraft = "Fix bug")
        assertEquals("Fix bug in login", session.applyTranscript(sessionId = s2, transcript = "in login"))
    }

    @Test
    fun draftSessionCancelAndRestoreRevertsOnlyCurrentUtteranceAndBlocksStaleCallbacks() {
        val session = VoiceDictationDraftSession()

        // 1. No active session -> returns null
        assertNull(session.cancelAndRestoreDraft())

        // 2. Empty prefix -> cancel restores empty string and drops delayed callbacks
        val s1 = session.beginSession(existingDraft = "")
        assertEquals("帮我排查超时", session.applyTranscript(sessionId = s1, transcript = "帮我排查超时"))
        assertEquals("", session.cancelAndRestoreDraft())
        assertFalse(session.isActive)
        assertNull(session.applyTranscript(sessionId = s1, transcript = "帮我排查超时 还有日志"))
        assertNull(session.cancelAndRestoreDraft())

        // 3. Existing typed prefix -> cancel discards spoken suffix and preserves typed prefix verbatim
        val s2 = session.beginSession(existingDraft = "Check auth.swift")
        assertEquals(
            "Check auth.swift and shorten timeout",
            session.applyTranscript(sessionId = s2, transcript = "and shorten timeout"),
        )
        assertEquals("Check auth.swift", session.cancelAndRestoreDraft())
        assertFalse(session.isActive)
        assertNull(session.applyTranscript(sessionId = s2, transcript = "late trailing words"))
    }

    @Test
    fun voiceWaveformNormalizerMapsRmsAndDbSmoothlyAndMaintainsRollingHistory() {
        // Silence & non-finite inputs snap cleanly to quiet baseline dots (0f)
        assertEquals(0f, VoiceWaveformNormalizer.normalizeLinearRms(0.0))
        assertEquals(0f, VoiceWaveformNormalizer.normalizeLinearRms(0.002))
        assertEquals(0f, VoiceWaveformNormalizer.normalizeLinearRms(Double.NaN))
        assertEquals(0f, VoiceWaveformNormalizer.normalizeAndroidRmsDb(-2f))
        assertEquals(0f, VoiceWaveformNormalizer.normalizeAndroidRmsDb(Float.NaN))

        // Speech levels scale monotonically within (0f, 1f]
        val softLinear = VoiceWaveformNormalizer.normalizeLinearRms(0.025)
        val loudLinear = VoiceWaveformNormalizer.normalizeLinearRms(0.25)
        assertTrue(softLinear in 0.15f..0.75f, "Expected moderate softLinear=$softLinear")
        assertTrue(loudLinear > softLinear && loudLinear <= 1f, "Expected loudLinear=$loudLinear > $softLinear")

        val softDb = VoiceWaveformNormalizer.normalizeAndroidRmsDb(3.5f)
        val loudDb = VoiceWaveformNormalizer.normalizeAndroidRmsDb(10.5f)
        assertTrue(softDb in 0.2f..0.7f, "Expected moderate softDb=$softDb")
        assertEquals(1f, loudDb)

        // Smoothing attacks quickly and releases smoothly with clean zero snap
        val attacked = VoiceWaveformNormalizer.smoothLevel(previous = 0f, incoming = 0.8f)
        assertTrue(attacked >= 0.5f, "Attack should respond quickly: $attacked")
        val released = VoiceWaveformNormalizer.smoothLevel(previous = 0.8f, incoming = 0f)
        assertTrue(released in 0.4f..0.6f, "Release should decay smoothly: $released")
        assertEquals(0f, VoiceWaveformNormalizer.smoothLevel(previous = 0.02f, incoming = 0f))

        // Rolling history stays pinned to DEFAULT_BAR_COUNT and shifts left-to-right
        val initial = VoiceWaveformNormalizer.initialSamples()
        assertEquals(VoiceWaveformNormalizer.DEFAULT_BAR_COUNT, initial.size)
        assertTrue(initial.all { it == 0f })
        val step1 = VoiceWaveformNormalizer.appendSample(initial, 0.72f)
        assertEquals(VoiceWaveformNormalizer.DEFAULT_BAR_COUNT, step1.size)
        assertEquals(0.72f, step1.last())
        val step2 = VoiceWaveformNormalizer.appendSample(step1, 0.25f)
        assertEquals(0.72f, step2[step2.size - 2])
        assertEquals(0.25f, step2.last())

        // Frame-rate-independent smoothing converges consistently across 120Hz sub-steps vs 55ms step
        var level120Hz = 0f
        repeat(7) {
            level120Hz = VoiceWaveformNormalizer.smoothLevelForDelta(
                previous = level120Hz,
                incoming = 0.8f,
                deltaSeconds = VoiceWaveformNormalizer.STEP_INTERVAL_SECONDS / 7.0,
            )
        }
        val levelSingleStep = VoiceWaveformNormalizer.smoothLevelForDelta(
            previous = 0f,
            incoming = 0.8f,
            deltaSeconds = VoiceWaveformNormalizer.STEP_INTERVAL_SECONDS,
        )
        assertTrue(
            kotlin.math.abs(level120Hz - levelSingleStep) < 0.01f,
            "120Hz sub-stepping ($level120Hz) should match single-step ($levelSingleStep)",
        )
        assertEquals(0.5f, VoiceWaveformNormalizer.smoothLevelForDelta(0.5f, 0.9f, 0.0))
        assertEquals(0.5f, VoiceWaveformNormalizer.smoothLevelForDelta(0.5f, 0.9f, Double.NaN))
        assertEquals(0f, VoiceWaveformNormalizer.smoothLevelForDelta(0.01f, 0f, 0.016))
    }
}
