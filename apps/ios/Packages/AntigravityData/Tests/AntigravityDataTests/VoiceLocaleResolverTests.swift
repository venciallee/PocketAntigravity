import XCTest
@testable import AntigravityData

final class VoiceLocaleResolverTests: XCTestCase {
    private let iosSupportedLocales: Set<String> = [
        "en_US",
        "en_GB",
        "en_CN",
        "zh_CN",
        "zh_TW",
        "zh_HK",
        "ja_JP",
        "ko_KR",
    ]

    func testChinesePhoneWithEnglishBundleLocaleCurrentResolvesToZhCN() {
        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["zh-Hans-CN", "en-US"],
            activeKeyboardLanguage: nil,
            fallbackLocaleTag: "en_CN"
        )
        XCTAssertEqual(candidates.first, "zh-CN")
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: candidates, supportedLocaleTags: iosSupportedLocales),
            "zh_CN"
        )
    }

    func testChinesePhoneWithUsRegionResolvesToZhCN() {
        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["zh-Hans-US", "en-US"],
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(candidates.first, "zh-CN")
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: candidates, supportedLocaleTags: iosSupportedLocales),
            "zh_CN"
        )
    }

    func testTraditionalChineseVariantsResolveToTaiwanAndHongKong() {
        let twCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["zh-Hant-TW", "en-US"],
            fallbackLocaleTag: "en_TW"
        )
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: twCandidates, supportedLocaleTags: iosSupportedLocales),
            "zh_TW"
        )

        let hkCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["zh-Hant-HK", "en-US"],
            fallbackLocaleTag: "en_HK"
        )
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: hkCandidates, supportedLocaleTags: iosSupportedLocales),
            "zh_HK"
        )
    }

    func testEnglishPhoneWithChineseInAppLanguageResolvesToZhCN() {
        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .zhHans,
            systemPreferredLanguages: ["en-US"],
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(candidates.first, "zh-CN")
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: candidates, supportedLocaleTags: iosSupportedLocales),
            "zh_CN"
        )
    }

    func testEnglishPhoneWithChineseKeyboardActiveResolvesToZhCN() {
        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["en-US", "zh-Hans-CN"],
            activeKeyboardLanguage: "zh-Hans",
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(candidates.first, "zh-CN")
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: candidates, supportedLocaleTags: iosSupportedLocales),
            "zh_CN"
        )
    }

    func testChinesePhoneWithTemporaryEnglishKeyboardStillResolvesToZhCN() {
        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["zh-Hans-CN", "en-US"],
            activeKeyboardLanguage: "en-US",
            fallbackLocaleTag: "en_CN"
        )
        XCTAssertEqual(candidates.first, "zh-CN")
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: candidates, supportedLocaleTags: iosSupportedLocales),
            "zh_CN"
        )
    }

    func testExplicitPreferenceOverridesSystemAndAppLanguage() {
        let enCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .enUS,
            appLanguage: .zhHans,
            systemPreferredLanguages: ["zh-Hans-CN"],
            activeKeyboardLanguage: "zh-Hans",
            fallbackLocaleTag: "zh_CN"
        )
        XCTAssertEqual(enCandidates.first, "en-US")
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: enCandidates, supportedLocaleTags: iosSupportedLocales),
            "en_US"
        )

        let zhCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .zhCN,
            appLanguage: .english,
            systemPreferredLanguages: ["en-US"],
            activeKeyboardLanguage: "en-US",
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(zhCandidates.first, "zh-CN")
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: zhCandidates, supportedLocaleTags: iosSupportedLocales),
            "zh_CN"
        )
    }

    func testPrimaryLanguageFallbackAndResilientDecoding() throws {
        let jaCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["ja-US"]
        )
        XCTAssertEqual(
            VoiceLocaleResolver.resolveBestLocaleTag(candidates: jaCandidates, supportedLocaleTags: iosSupportedLocales),
            "ja_JP"
        )

        let decodedUnknown = try JSONDecoder().decode(VoiceDictationLanguage.self, from: Data("\"future-locale-v9\"".utf8))
        XCTAssertEqual(decodedUnknown, .auto)

        XCTAssertEqual(VoiceLocaleResolver.shortDisplayLabel(forLocaleTag: "zh_CN"), "中文")
        XCTAssertEqual(VoiceLocaleResolver.shortDisplayLabel(forLocaleTag: "zh-TW"), "繁體")
        XCTAssertEqual(VoiceLocaleResolver.shortDisplayLabel(forLocaleTag: "zh-HK"), "粵語")
        XCTAssertEqual(VoiceLocaleResolver.shortDisplayLabel(forLocaleTag: "en-US"), "EN")
    }

    func testEnglishOsBilingualUserWithInstalledChineseKeyboardPrefersChineseFirst() {
        // Unfocused TextField (activeKeyboardLanguage == nil), English OS + English App UI,
        // but Chinese keyboard is installed -> bilingual user should default to zh-CN (handles
        // Chinese & CN+EN code-switching) with en-US right behind for auto-fallback.
        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["en-US"],
            activeKeyboardLanguage: nil,
            installedKeyboardLanguages: ["en-US", "zh-Hans"],
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(candidates.first, "zh-CN")
        XCTAssertEqual(
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates: candidates),
            ["zh-CN", "en-US"]
        )
    }

    func testEnglishOsUserWithSecondaryChineseSystemLanguagePrefersChineseFirst() {
        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["en-US", "zh-Hans-CN"],
            activeKeyboardLanguage: nil,
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(candidates.first, "zh-CN")
        XCTAssertEqual(
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates: candidates),
            ["zh-CN", "en-US"]
        )
    }

    func testPureEnglishUserRemainsEnglishFirstWithOptionalBilingualFallback() {
        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["en-US"],
            activeKeyboardLanguage: nil,
            installedKeyboardLanguages: ["en-US"],
            contextTextHint: "Fix the authentication timeout in the relay client",
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(candidates.first, "en-US")
        XCTAssertEqual(
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates: candidates, includeBilingualFallback: false),
            ["en-US"]
        )
        XCTAssertEqual(
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates: candidates, includeBilingualFallback: true),
            ["en-US", "zh-CN"]
        )
    }

    func testConversationContextHintAndLastDetectedLocaleGuideAutoSelection() {
        // Pure English OS device inside a Chinese conversation immediately picks zh-CN
        let zhContextCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["en-US"],
            installedKeyboardLanguages: ["en-US"],
            contextTextHint: "帮我排查一下登录超时的问题",
            lastDetectedLocaleTag: "en-US",
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(zhContextCandidates.first, "zh-CN")

        // Bilingual device that just spoke pure English in an English conversation stays on en-US
        // while keeping zh-CN as immediate alternate
        let enFollowUpCandidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: .auto,
            appLanguage: .english,
            systemPreferredLanguages: ["en-US", "zh-Hans-CN"],
            installedKeyboardLanguages: ["en-US", "zh-Hans"],
            contextTextHint: "Please refactor the retry queue and add unit tests",
            lastDetectedLocaleTag: "en-US",
            fallbackLocaleTag: "en_US"
        )
        XCTAssertEqual(enFollowUpCandidates.first, "en-US")
        XCTAssertEqual(
            VoiceLocaleResolver.buildAutoDetectionAllowedLocales(candidates: enFollowUpCandidates),
            ["en-US", "zh-CN"]
        )
    }

    func testAutoDetectProbeTriggersAndWinnerSelection() {
        // 1. High-confidence English never triggers unnecessary probe
        let fluentEnglish = VoiceTranscriptCandidate(
            localeTag: "en-US",
            text: "Please refactor the voice recognizer to detect languages automatically.",
            averageConfidence: 0.92,
            hasPopulatedConfidence: true
        )
        XCTAssertFalse(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary: fluentEnglish,
                alternateLocaleTag: "zh-CN",
                activeSpeechDurationMs: 2200,
                isFinal: true
            )
        )

        // 2. Active speech with empty transcript triggers live switch at >= 1600ms
        let emptyPrimary = VoiceTranscriptCandidate(localeTag: "en-US", text: "")
        XCTAssertFalse(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary: emptyPrimary,
                alternateLocaleTag: "zh-CN",
                activeSpeechDurationMs: 900,
                isFinal: false
            )
        )
        XCTAssertTrue(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary: emptyPrimary,
                alternateLocaleTag: "zh-CN",
                activeSpeechDurationMs: 1700,
                isFinal: false
            )
        )

        // 3. Low-confidence English phonetic gibberish when speaking Chinese triggers probe & zh-CN wins
        let garbledEn = VoiceTranscriptCandidate(
            localeTag: "en-US",
            text: "knee how bang washy shot",
            averageConfidence: 0.41,
            hasPopulatedConfidence: true
        )
        let crispZh = VoiceTranscriptCandidate(
            localeTag: "zh-CN",
            text: "你好帮我修一下",
            averageConfidence: 0.91,
            hasPopulatedConfidence: true
        )
        XCTAssertTrue(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary: garbledEn,
                alternateLocaleTag: "zh-CN",
                activeSpeechDurationMs: 1500,
                isFinal: true
            )
        )
        let zhWinner = VoiceLocaleResolver.chooseBetterAutoDetectTranscript(
            primary: garbledEn,
            alternate: crispZh
        )
        XCTAssertEqual(zhWinner, crispZh)

        // 4. zh-CN recognizer outputting pure English sentence triggers en-US probe & en-US wins
        let zhRecognizedEn = VoiceTranscriptCandidate(
            localeTag: "zh-CN",
            text: "please refactor the authentication middleware",
            averageConfidence: 0.79,
            hasPopulatedConfidence: true
        )
        let enRefined = VoiceTranscriptCandidate(
            localeTag: "en-US",
            text: "Please refactor the authentication middleware.",
            averageConfidence: 0.93,
            hasPopulatedConfidence: true
        )
        XCTAssertTrue(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary: zhRecognizedEn,
                alternateLocaleTag: "en-US",
                activeSpeechDurationMs: 2100,
                isFinal: true
            )
        )
        let enWinner = VoiceLocaleResolver.chooseBetterAutoDetectTranscript(
            primary: zhRecognizedEn,
            alternate: enRefined
        )
        XCTAssertEqual(enWinner, enRefined)

        // 5. Mixed Chinese-English high-confidence under zh-CN stays zh-CN without probing
        let mixedCnEn = VoiceTranscriptCandidate(
            localeTag: "zh-CN",
            text: "帮我重构一下 VoiceInputManager 的冷启动逻辑",
            averageConfidence: 0.89,
            hasPopulatedConfidence: true
        )
        XCTAssertFalse(
            VoiceLocaleResolver.shouldProbeAlternateLocale(
                primary: mixedCnEn,
                alternateLocaleTag: "en-US",
                activeSpeechDurationMs: 2400,
                isFinal: true
            )
        )

        // 6. Text script inference handles CJK, English, Japanese, Korean, and neutral short strings
        XCTAssertEqual(VoiceLocaleResolver.inferLocaleTag(fromText: "帮我修一下 bug"), "zh-CN")
        XCTAssertEqual(VoiceLocaleResolver.inferLocaleTag(fromText: "Fix the timeout in relay client"), "en-US")
        XCTAssertEqual(VoiceLocaleResolver.inferLocaleTag(fromText: "こんにちは世界"), "ja-JP")
        XCTAssertEqual(VoiceLocaleResolver.inferLocaleTag(fromText: "안녕하세요 테스트"), "ko-KR")
        XCTAssertNil(VoiceLocaleResolver.inferLocaleTag(fromText: "ok"))
    }

    func testDraftSessionDropsStaleTranscriptAfterUserDeletesAndStartsCleanNextSession() {
        var session = VoiceDictationDraftSession()

        // 1. First dictation session writes partial transcript
        let s1 = session.beginSession(existingDraft: "")
        XCTAssertEqual(session.applyTranscript(sessionId: s1, transcript: "帮我查一下日志"), "帮我查一下日志")
        XCTAssertTrue(session.isActive)

        // Matching programmatic SwiftUI onChange echo must NOT cancel the session
        XCTAssertFalse(session.handleDraftChanged("帮我查一下日志"))
        XCTAssertTrue(session.isActive)

        // 2. User deletes dictated text -> session cancels immediately
        XCTAssertTrue(session.handleDraftChanged(""))
        XCTAssertFalse(session.isActive)

        // 3. Delayed cumulative partial, final flush, or offline alternate probe from s1 MUST be dropped
        XCTAssertNil(session.applyTranscript(sessionId: s1, transcript: "帮我查一下日志 新的内容"))
        XCTAssertNil(session.applyTranscript(sessionId: s1, transcript: "帮我查一下日志。"))

        // 4. New dictation session starts cleanly from empty draft without restoring old transcript
        let s2 = session.beginSession(existingDraft: "")
        XCTAssertEqual(session.applyTranscript(sessionId: s2, transcript: "重跑一下单元测试"), "重跑一下单元测试")
        session.finishSession(sessionId: s2)
        XCTAssertFalse(session.isActive)
    }

    func testDraftSessionPreservesPrefixUntilUserEditsAndSupportsMidSessionLanguageSwitch() {
        var session = VoiceDictationDraftSession()

        let s1 = session.beginSession(existingDraft: "Fix bug")
        XCTAssertEqual(session.applyTranscript(sessionId: s1, transcript: "knee how"), "Fix bug knee how")
        XCTAssertFalse(session.handleDraftChanged("Fix bug knee how"))

        // Mid-session live language switch replaces garbled transcript while keeping prefix
        session.resetLiveTranscript(sessionId: s1)
        XCTAssertEqual(session.applyTranscript(sessionId: s1, transcript: "你好"), "Fix bug 你好")
        XCTAssertFalse(session.handleDraftChanged("Fix bug 你好"))

        // Partial user deletion cancels session and blocks late finalization callback
        XCTAssertTrue(session.handleDraftChanged("Fix bug"))
        XCTAssertNil(session.applyTranscript(sessionId: s1, transcript: "你好世界"))

        // Next session appends only new speech onto the remaining prefix
        let s2 = session.beginSession(existingDraft: "Fix bug")
        XCTAssertEqual(session.applyTranscript(sessionId: s2, transcript: "in login"), "Fix bug in login")
    }

    func testDraftSessionCancelAndRestoreRevertsOnlyCurrentUtteranceAndBlocksStaleCallbacks() {
        var session = VoiceDictationDraftSession()

        // 1. No active session -> returns nil
        XCTAssertNil(session.cancelAndRestoreDraft())

        // 2. Empty prefix -> cancel restores empty string and blocks stale callbacks
        let s1 = session.beginSession(existingDraft: "")
        XCTAssertEqual(session.applyTranscript(sessionId: s1, transcript: "帮我排查超时"), "帮我排查超时")
        XCTAssertEqual(session.cancelAndRestoreDraft(), "")
        XCTAssertFalse(session.isActive)
        XCTAssertNil(session.applyTranscript(sessionId: s1, transcript: "帮我排查超时 还有日志"))
        XCTAssertNil(session.cancelAndRestoreDraft())

        // 3. Existing typed prefix -> cancel discards spoken suffix and preserves typed prefix verbatim
        let s2 = session.beginSession(existingDraft: "Check auth.swift")
        XCTAssertEqual(
            session.applyTranscript(sessionId: s2, transcript: "and shorten timeout"),
            "Check auth.swift and shorten timeout"
        )
        XCTAssertEqual(session.cancelAndRestoreDraft(), "Check auth.swift")
        XCTAssertFalse(session.isActive)
        XCTAssertNil(session.applyTranscript(sessionId: s2, transcript: "late trailing words"))
    }

    func testVoiceWaveformNormalizerMapsRmsAndDbSmoothlyAndMaintainsRollingHistory() {
        // Silence & non-finite inputs snap cleanly to quiet baseline dots (0)
        XCTAssertEqual(VoiceWaveformNormalizer.normalizeLinearRms(0.0), 0)
        XCTAssertEqual(VoiceWaveformNormalizer.normalizeLinearRms(0.002), 0)
        XCTAssertEqual(VoiceWaveformNormalizer.normalizeLinearRms(.nan), 0)
        XCTAssertEqual(VoiceWaveformNormalizer.normalizeAndroidRmsDb(-2.0), 0)
        XCTAssertEqual(VoiceWaveformNormalizer.normalizeAndroidRmsDb(.nan), 0)

        // Speech levels scale monotonically within (0, 1]
        let softLinear = VoiceWaveformNormalizer.normalizeLinearRms(0.025)
        let loudLinear = VoiceWaveformNormalizer.normalizeLinearRms(0.25)
        XCTAssertGreaterThan(softLinear, 0.15)
        XCTAssertLessThan(softLinear, 0.75)
        XCTAssertGreaterThan(loudLinear, softLinear)
        XCTAssertLessThanOrEqual(loudLinear, 1.0)

        let softDb = VoiceWaveformNormalizer.normalizeAndroidRmsDb(3.5)
        let loudDb = VoiceWaveformNormalizer.normalizeAndroidRmsDb(10.5)
        XCTAssertGreaterThan(softDb, 0.2)
        XCTAssertLessThan(softDb, 0.7)
        XCTAssertEqual(loudDb, 1.0)

        // Fast attack / smooth release + zero snap
        let attacked = VoiceWaveformNormalizer.smoothLevel(previous: 0, incoming: 0.8)
        XCTAssertGreaterThanOrEqual(attacked, 0.5)
        let released = VoiceWaveformNormalizer.smoothLevel(previous: 0.8, incoming: 0)
        XCTAssertGreaterThan(released, 0.4)
        XCTAssertLessThan(released, 0.6)
        XCTAssertEqual(VoiceWaveformNormalizer.smoothLevel(previous: 0.02, incoming: 0), 0)

        // Rolling history stays pinned to defaultBarCount and shifts left-to-right
        let initial = VoiceWaveformNormalizer.initialSamples()
        XCTAssertEqual(initial.count, VoiceWaveformNormalizer.defaultBarCount)
        XCTAssertTrue(initial.allSatisfy { $0 == 0 })
        let step1 = VoiceWaveformNormalizer.appendSample(to: initial, sample: 0.72)
        XCTAssertEqual(step1.count, VoiceWaveformNormalizer.defaultBarCount)
        XCTAssertEqual(step1.last, 0.72)
        let step2 = VoiceWaveformNormalizer.appendSample(to: step1, sample: 0.25)
        XCTAssertEqual(step2[step2.count - 2], 0.72)
        XCTAssertEqual(step2.last, 0.25)

        // Frame-rate-independent smoothing converges consistently across 120Hz sub-steps vs 55ms step
        var level120Hz: Float = 0
        for _ in 0..<7 {
            level120Hz = VoiceWaveformNormalizer.smoothLevelForDelta(
                previous: level120Hz,
                incoming: 0.8,
                deltaSeconds: VoiceWaveformNormalizer.stepIntervalSeconds / 7.0
            )
        }
        let levelSingleStep = VoiceWaveformNormalizer.smoothLevelForDelta(
            previous: 0,
            incoming: 0.8,
            deltaSeconds: VoiceWaveformNormalizer.stepIntervalSeconds
        )
        XCTAssertLessThan(abs(level120Hz - levelSingleStep), 0.01)
        XCTAssertEqual(VoiceWaveformNormalizer.smoothLevelForDelta(previous: 0.5, incoming: 0.9, deltaSeconds: 0), 0.5)
        XCTAssertEqual(VoiceWaveformNormalizer.smoothLevelForDelta(previous: 0.5, incoming: 0.9, deltaSeconds: .nan), 0.5)
        XCTAssertEqual(VoiceWaveformNormalizer.smoothLevelForDelta(previous: 0.01, incoming: 0, deltaSeconds: 0.016), 0)
    }
}
