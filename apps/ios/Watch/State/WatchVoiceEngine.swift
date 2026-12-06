import Foundation
import Observation
import CoreGraphics
import AntigravityData
#if canImport(os)
import os
#endif
#if canImport(AVFoundation)
import AVFoundation
#endif
#if os(watchOS)
import WatchKit
#endif

/// Thread-safe bounded 16-bit mono PCM capture buffer for Watch Path A audio capture.
private final class WatchPCM16Buffer: @unchecked Sendable {
    private let lock = OSAllocatedUnfairLock(initialState: Storage())

    private struct Storage {
        var bytes = Data()
        var hasDetectedSpeech = false
        var lastSpeechAt: TimeInterval = 0
        var startedAt: TimeInterval = 0
    }

    let maxByteCount: Int

    init(maxByteCount: Int = 256_000) {
        self.maxByteCount = maxByteCount
    }

    func reset() {
        let now = Date().timeIntervalSinceReferenceDate
        lock.withLock { storage in
            storage.bytes.removeAll(keepingCapacity: true)
            storage.hasDetectedSpeech = false
            storage.lastSpeechAt = now
            storage.startedAt = now
        }
    }

    func append(_ data: Data, rmsLevel: Float) -> (hasSpeech: Bool, silenceDuration: TimeInterval, totalDuration: TimeInterval) {
        let now = Date().timeIntervalSinceReferenceDate
        return lock.withLock { storage in
            let remaining = max(0, maxByteCount - storage.bytes.count)
            if remaining > 0 {
                storage.bytes.append(data.prefix(remaining))
            }
            if rmsLevel > 0.045 {
                storage.hasDetectedSpeech = true
                storage.lastSpeechAt = now
            }
            return (
                storage.hasDetectedSpeech,
                now - storage.lastSpeechAt,
                now - storage.startedAt
            )
        }
    }

    func drain() -> Data {
        lock.withLock { storage in
            let copy = storage.bytes
            storage.bytes.removeAll(keepingCapacity: false)
            return copy
        }
    }
}

#if canImport(AVFoundation)
private final class WatchSpeechDelegateProxy: NSObject, AVSpeechSynthesizerDelegate, @unchecked Sendable {
    var onFinished: (@MainActor () -> Void)?

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        let callback = onFinished
        Task { @MainActor in
            callback?()
        }
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        let callback = onFinished
        Task { @MainActor in
            callback?()
        }
    }
}

private final class WatchAudioObserverBox: @unchecked Sendable {
    private let lock = NSLock()
    private var tokens: [NSObjectProtocol] = []

    func add(_ token: NSObjectProtocol) {
        lock.lock()
        tokens.append(token)
        lock.unlock()
    }

    func removeAll() {
        lock.lock()
        let copy = tokens
        tokens.removeAll()
        lock.unlock()
        for token in copy {
            NotificationCenter.default.removeObserver(token)
        }
    }

    deinit {
        removeAll()
    }
}
#endif

/// Native watchOS Path A audio engine providing:
/// - **Launch-to-listen microphone capture** (`AVAudioEngine`, 8kHz Int16 mono PCM for fast `WCSession` delivery),
/// - **Live normalized 11-bar waveform metering**,
/// - **Native watchOS TTS summary playback** (`AVSpeechSynthesizer` routed to Watch speaker or AirPods),
/// - **System audio interruption handling (`AVAudioSession.interruptionNotification`) with explicit `Resume` recovery**,
/// - **Automatic fallback to native watchOS dictation (`presentTextInputController`) when iPhone is unreachable**.
@MainActor
@Observable
public final class WatchVoiceEngine {
    public nonisolated static let voiceFeedbackDefaultsKey = "pocketagy.watch.voice_feedback_enabled.v1"
    public nonisolated static let defaultSampleRate: Int = 8_000
    public nonisolated static let inlineMessageByteLimit: Int = 48_000

    public var phase: WatchVoiceSessionPhase = .idle
    public var isMuted: Bool = false
    public var isVoiceFeedbackEnabled: Bool {
        didSet {
            UserDefaults.standard.set(isVoiceFeedbackEnabled, forKey: Self.voiceFeedbackDefaultsKey)
            if !isVoiceFeedbackEnabled {
                stopSpeaking()
            }
        }
    }
    public var waveformLevels: [CGFloat] = [0.25, 0.45, 0.80, 0.35, 0.95, 0.65, 0.80, 0.45, 0.45, 0.45, 0.30]
    private let meterLock = OSAllocatedUnfairLock(
        initialState: [CGFloat]([0.25, 0.45, 0.80, 0.35, 0.95, 0.65, 0.80, 0.45, 0.45, 0.45, 0.30])
    )
    private let mutedFlagLock = OSAllocatedUnfairLock(initialState: false)
    public var interruptedFromPhase: WatchVoiceSessionPhase? = nil
    public var statusHint: String? = nil
    public var lastSpokenText: String? = nil

    public var onAutoCaptureReady: (@MainActor (Data, WatchVoiceCapturePurpose) -> Void)? = nil
    public var onFallbackDictationRequested: (@MainActor () -> Void)? = nil

    private var activeCapturePurpose: WatchVoiceCapturePurpose = .dictatePrompt
    private var captureBuffer = WatchPCM16Buffer()
    private var autoFinalizeTriggered: Bool = false

    #if canImport(AVFoundation)
    private var audioEngine: AVAudioEngine?
    private var hasInstalledTap: Bool = false
    private let speechSynthesizer = AVSpeechSynthesizer()
    private let speechDelegate = WatchSpeechDelegateProxy()
    private let observerBox = WatchAudioObserverBox()
    private var speechCompletionHandler: (@MainActor () -> Void)? = nil
    #endif

    public init() {
        if UserDefaults.standard.object(forKey: Self.voiceFeedbackDefaultsKey) == nil {
            self.isVoiceFeedbackEnabled = true
        } else {
            self.isVoiceFeedbackEnabled = UserDefaults.standard.bool(forKey: Self.voiceFeedbackDefaultsKey)
        }
        #if canImport(AVFoundation)
        self.speechSynthesizer.delegate = self.speechDelegate
        self.speechDelegate.onFinished = { [weak self] in
            guard let self else { return }
            let completion = self.speechCompletionHandler
            self.speechCompletionHandler = nil
            if self.phase == .speaking {
                self.phase = .idle
            }
            completion?()
        }
        installAudioInterruptionObserver()
        #endif
    }

    // MARK: - Launch-to-Listen Capture

    public func startListening(
        purpose: WatchVoiceCapturePurpose = .dictatePrompt,
        isVerificationMode: Bool = false,
        canStreamToPhone: Bool = true
    ) {
        activeCapturePurpose = purpose
        interruptedFromPhase = nil
        statusHint = nil
        isMuted = false
        mutedFlagLock.withLock { $0 = false }
        autoFinalizeTriggered = false

        if isVerificationMode {
            phase = .listening
            return
        }

        stopSpeaking()

        guard canStreamToPhone else {
            phase = .idle
            statusHint = "iPhone offline · using Watch dictation"
            onFallbackDictationRequested?()
            return
        }

        #if canImport(AVFoundation) && os(watchOS)
        Task { @MainActor [weak self] in
            guard let self else { return }
            let permitted = await Self.requestMicrophonePermission()
            guard permitted else {
                self.phase = .idle
                self.statusHint = "Enable Microphone for Pocket AGY"
                self.onFallbackDictationRequested?()
                return
            }
            self.beginAudioEngineCapture(purpose: purpose)
        }
        #else
        phase = .listening
        #endif
    }

    public func toggleMute() {
        isMuted.toggle()
        let muted = isMuted
        mutedFlagLock.withLock { $0 = muted }
        if muted && phase == .listening {
            let flat = Array(repeating: CGFloat(0.2), count: 11)
            waveformLevels = flat
            meterLock.withLock { $0 = flat }
            statusHint = "Microphone muted"
        } else if !muted && phase == .listening {
            statusHint = nil
        }
    }

    /// Thread-safe snapshot of the live 11-bar waveform levels for smooth 30fps `Canvas` rendering
    /// without invalidating SwiftUI `@Observable` view trees on every CoreAudio buffer.
    public nonisolated func latestWaveformLevelsSnapshot() -> [CGFloat] {
        meterLock.withLock { $0 }
    }

    /// Stops live microphone capture and returns the captured 8kHz mono Int16 PCM payload.
    public func stopCaptureAndCollectPCM() -> Data {
        #if canImport(AVFoundation) && os(watchOS)
        tearDownAudioEngine()
        #endif
        let pcm = captureBuffer.drain()
        if phase == .listening {
            phase = pcm.isEmpty ? .idle : .thinking
        }
        return pcm
    }

    public func cancelAll() {
        #if canImport(AVFoundation) && os(watchOS)
        tearDownAudioEngine()
        #endif
        stopSpeaking()
        _ = captureBuffer.drain()
        interruptedFromPhase = nil
        statusHint = nil
        phase = .idle
    }

    // MARK: - Audio Interruption & Explicit Resume

    public func simulateInterruption(from priorPhase: WatchVoiceSessionPhase = .listening) {
        #if canImport(AVFoundation) && os(watchOS)
        tearDownAudioEngine()
        #endif
        interruptedFromPhase = priorPhase
        phase = .interrupted
        statusHint = "Paused by audio interruption"
    }

    public func resumeAfterInterruption(
        isVerificationMode: Bool = false,
        canStreamToPhone: Bool = true
    ) {
        let targetPhase = interruptedFromPhase ?? .listening
        interruptedFromPhase = nil
        statusHint = nil
        switch targetPhase {
        case .speaking:
            if let text = lastSpokenText, !text.isEmpty {
                speakSummary(text, isVerificationMode: isVerificationMode)
            } else {
                phase = .idle
            }
        case .listening, .thinking, .interrupted, .idle:
            startListening(
                purpose: activeCapturePurpose,
                isVerificationMode: isVerificationMode,
                canStreamToPhone: canStreamToPhone
            )
        }
    }

    // MARK: - Native watchOS AVSpeechSynthesizer Playback

    public func speakSummary(
        _ text: String,
        isVerificationMode: Bool = false,
        completion: (@MainActor () -> Void)? = nil
    ) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, isVoiceFeedbackEnabled else {
            completion?()
            return
        }
        lastSpokenText = trimmed
        if isVerificationMode {
            phase = .speaking
            completion?()
            return
        }

        #if canImport(AVFoundation)
        stopSpeaking()
        #if os(watchOS)
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .default, options: [.duckOthers])
            try session.setActive(true)
        } catch {
            // Non-fatal: AVSpeechSynthesizer still attempts system output route.
        }
        #endif
        let utterance = AVSpeechUtterance(string: trimmed)
        let languageTag = Self.containsCJK(trimmed) ? "zh-CN" : "en-US"
        utterance.voice = AVSpeechSynthesisVoice(language: languageTag)
        utterance.rate = min(AVSpeechUtteranceMaximumSpeechRate, AVSpeechUtteranceDefaultSpeechRate * 1.04)
        speechCompletionHandler = completion
        phase = .speaking
        speechSynthesizer.speak(utterance)
        #else
        completion?()
        #endif
    }

    public func stopSpeaking() {
        #if canImport(AVFoundation)
        speechCompletionHandler = nil
        if speechSynthesizer.isSpeaking || speechSynthesizer.isPaused {
            speechSynthesizer.stopSpeaking(at: .immediate)
        }
        #endif
        if phase == .speaking {
            phase = .idle
        }
    }

    // MARK: - Native watchOS System Dictation Fallback (Zero Extra Tap)

    public func presentSystemDictation(
        suggestions: [String] = [],
        completion: @escaping @MainActor (String?) -> Void
    ) {
        #if os(watchOS)
        guard let controller = WKApplication.shared().visibleInterfaceController else {
            completion(nil)
            return
        }
        controller.presentTextInputController(
            withSuggestions: suggestions.isEmpty ? nil : suggestions,
            allowedInputMode: .plain
        ) { results in
            let text = (results as? [String])?.first?.trimmingCharacters(in: .whitespacesAndNewlines)
            Task { @MainActor in
                completion(text?.isEmpty == false ? text : nil)
            }
        }
        #else
        completion(nil)
        #endif
    }

    // MARK: - Private AVAudioEngine & Interruption Plumbing

    #if canImport(AVFoundation) && os(watchOS)
    private nonisolated static func requestMicrophonePermission() async -> Bool {
        switch AVAudioApplication.shared.recordPermission {
        case .granted:
            return true
        case .denied:
            return false
        case .undetermined:
            return await AVAudioApplication.requestRecordPermission()
        @unknown default:
            return false
        }
    }

    private func beginAudioEngineCapture(purpose: WatchVoiceCapturePurpose) {
        tearDownAudioEngine()
        captureBuffer.reset()

        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playAndRecord, mode: .default, options: [.duckOthers])
            try session.setActive(true)

            let engine = AVAudioEngine()
            let inputNode = engine.inputNode
            let inputFormat = inputNode.outputFormat(forBus: 0)
            guard inputFormat.sampleRate > 0, inputFormat.channelCount > 0 else {
                phase = .idle
                statusHint = "Microphone unavailable · using dictation"
                onFallbackDictationRequested?()
                return
            }

            let targetFormat = AVAudioFormat(
                commonFormat: .pcmFormatInt16,
                sampleRate: Double(Self.defaultSampleRate),
                channels: 1,
                interleaved: true
            )
            let converter = targetFormat.flatMap { AVAudioConverter(from: inputFormat, to: $0) }
            let bufferRef = captureBuffer
            let maxSilenceSec: TimeInterval = (purpose == .approvalConfirmation) ? 1.05 : 1.85
            let maxDurationSec: TimeInterval = (purpose == .approvalConfirmation) ? 4.2 : 10.0

            let meterLockRef = meterLock
            let mutedLockRef = mutedFlagLock
            Self.installPCMInputTap(
                on: inputNode,
                inputFormat: inputFormat,
                targetFormat: targetFormat,
                converter: converter
            ) { [weak self] pcmChunk, rms in
                guard !pcmChunk.isEmpty else { return }
                let stats = bufferRef.append(pcmChunk, rmsLevel: rms)
                let mutedNow = mutedLockRef.withLock { $0 }
                if !mutedNow {
                    Self.pushWaveformMeterLocked(rms: CGFloat(rms), into: meterLockRef)
                }
                let shouldAutoFinish = (stats.hasSpeech && stats.silenceDuration >= maxSilenceSec)
                    || stats.totalDuration >= maxDurationSec
                if shouldAutoFinish {
                    Task { @MainActor [weak self] in
                        guard let self, self.phase == .listening, !self.isMuted, !self.autoFinalizeTriggered else {
                            return
                        }
                        self.autoFinalizeTriggered = true
                        let pcm = self.stopCaptureAndCollectPCM()
                        if !pcm.isEmpty {
                            self.onAutoCaptureReady?(pcm, purpose)
                        }
                    }
                }
            }

            engine.prepare()
            try engine.start()
            self.audioEngine = engine
            self.hasInstalledTap = true
            self.phase = .listening
        } catch {
            tearDownAudioEngine()
            phase = .idle
            statusHint = "Audio start failed · using dictation"
            onFallbackDictationRequested?()
        }
    }

    private func tearDownAudioEngine() {
        if let engine = audioEngine {
            if hasInstalledTap {
                engine.inputNode.removeTap(onBus: 0)
                hasInstalledTap = false
            }
            if engine.isRunning {
                engine.stop()
            }
        }
        audioEngine = nil
    }

    private nonisolated static func installPCMInputTap(
        on inputNode: AVAudioInputNode,
        inputFormat: AVAudioFormat,
        targetFormat: AVAudioFormat?,
        converter: AVAudioConverter?,
        onChunk: @escaping @Sendable (Data, Float) -> Void
    ) {
        inputNode.installTap(onBus: 0, bufferSize: 1024, format: inputFormat) { buffer, _ in
            let rms = computeRMS(buffer: buffer)
            let pcmData: Data
            if let targetFormat, let converter,
               let converted = convertToPCM16Mono(buffer: buffer, targetFormat: targetFormat, converter: converter) {
                pcmData = converted
            } else {
                pcmData = fallbackDownsampleToPCM16Mono(buffer: buffer, targetRate: Double(Self.defaultSampleRate))
            }
            onChunk(pcmData, rms)
        }
    }

    private nonisolated static func computeRMS(buffer: AVAudioPCMBuffer) -> Float {
        let frameLength = Int(buffer.frameLength)
        guard frameLength > 0, let channelData = buffer.floatChannelData?[0] else { return 0 }
        var sum: Float = 0
        for idx in 0..<frameLength {
            let sample = channelData[idx]
            sum += sample * sample
        }
        return sqrt(sum / Float(frameLength))
    }

    private nonisolated static func convertToPCM16Mono(
        buffer: AVAudioPCMBuffer,
        targetFormat: AVAudioFormat,
        converter: AVAudioConverter
    ) -> Data? {
        let ratio = targetFormat.sampleRate / max(1.0, buffer.format.sampleRate)
        let outFrames = AVAudioFrameCount(max(1, Int(ceil(Double(buffer.frameLength) * ratio)) + 16))
        guard let outBuffer = AVAudioPCMBuffer(pcmFormat: targetFormat, frameCapacity: outFrames) else {
            return nil
        }

        final class InputConsumedFlag: @unchecked Sendable {
            var consumed = false
        }
        let flag = InputConsumedFlag()
        var error: NSError?
        let status = converter.convert(to: outBuffer, error: &error) { _, outStatus in
            if flag.consumed {
                outStatus.pointee = .noDataNow
                return nil
            }
            flag.consumed = true
            outStatus.pointee = .haveData
            return buffer
        }
        guard status != .error, error == nil,
              outBuffer.frameLength > 0,
              let int16Ptr = outBuffer.int16ChannelData?[0] else {
            return nil
        }
        return Data(bytes: int16Ptr, count: Int(outBuffer.frameLength) * MemoryLayout<Int16>.size)
    }

    private nonisolated static func fallbackDownsampleToPCM16Mono(
        buffer: AVAudioPCMBuffer,
        targetRate: Double
    ) -> Data {
        let frameLength = Int(buffer.frameLength)
        guard frameLength > 0, let floatData = buffer.floatChannelData?[0] else { return Data() }
        let step = max(1, Int((buffer.format.sampleRate / max(1.0, targetRate)).rounded()))
        var samples: [Int16] = []
        samples.reserveCapacity(frameLength / step + 1)
        var idx = 0
        while idx < frameLength {
            let clamped = max(-1.0, min(1.0, floatData[idx]))
            samples.append(Int16(clamped * Float(Int16.max)))
            idx += step
        }
        return samples.withUnsafeBytes { Data($0) }
    }
    #endif

    #if canImport(AVFoundation)
    private func installAudioInterruptionObserver() {
        #if os(watchOS)
        let token = NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: AVAudioSession.sharedInstance(),
            queue: nil
        ) { [weak self] notification in
            let typeRaw = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
            let optionsRaw = notification.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt
            Task { @MainActor [weak self] in
                guard let self, let typeRaw,
                      let type = AVAudioSession.InterruptionType(rawValue: typeRaw) else { return }
                switch type {
                case .began:
                    if self.phase == .listening || self.phase == .speaking {
                        self.interruptedFromPhase = self.phase
                        self.tearDownAudioEngine()
                        if self.speechSynthesizer.isSpeaking {
                            self.speechSynthesizer.pauseSpeaking(at: .immediate)
                        }
                        self.phase = .interrupted
                        self.statusHint = "Paused by audio interruption"
                    }
                case .ended:
                    let options = AVAudioSession.InterruptionOptions(rawValue: optionsRaw ?? 0)
                    if options.contains(.shouldResume), self.phase == .interrupted {
                        self.resumeAfterInterruption(isVerificationMode: false, canStreamToPhone: true)
                    } else if self.phase == .interrupted {
                        self.statusHint = "Tap Resume to continue"
                    }
                @unknown default:
                    break
                }
            }
        }
        observerBox.add(token)
        #endif
    }
    #endif

    private nonisolated static func pushWaveformMeterLocked(
        rms: CGFloat,
        into lock: OSAllocatedUnfairLock<[CGFloat]>
    ) {
        let normalized = max(0.18, min(1.0, rms * 5.2))
        lock.withLock { levels in
            guard levels.count == 11 else { return }
            let previous = levels[levels.count - 1]
            let smoothed = normalized >= previous
                ? (previous * 0.35 + normalized * 0.65)
                : (previous * 0.65 + normalized * 0.35)
            levels.removeFirst()
            levels.append(smoothed)
        }
    }

    private nonisolated static func containsCJK(_ text: String) -> Bool {
        for scalar in text.unicodeScalars {
            if (0x4E00...0x9FFF).contains(scalar.value) || (0x3400...0x4DBF).contains(scalar.value) {
                return true
            }
        }
        return false
    }

    /// Encodes captured 8kHz mono PCM16 into a temporary `.wav` file for `WCSession.transferFile`.
    public nonisolated static func writeTempWAVFile(pcmData: Data, sampleRate: Int = WatchVoiceEngine.defaultSampleRate) -> URL? {
        let numChannels: UInt16 = 1
        let bitsPerSample: UInt16 = 16
        let byteRate = UInt32(sampleRate) * UInt32(numChannels) * UInt32(bitsPerSample / 8)
        let blockAlign = numChannels * (bitsPerSample / 8)
        let dataSize = UInt32(pcmData.count)
        let chunkSize = 36 + dataSize

        var wav = Data(capacity: 44 + pcmData.count)
        wav.append(contentsOf: [0x52, 0x49, 0x46, 0x46])
        var leChunk = chunkSize.littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &leChunk) { Array($0) })
        wav.append(contentsOf: [0x57, 0x41, 0x56, 0x45, 0x66, 0x6D, 0x74, 0x20])
        var subchunk1 = UInt32(16).littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &subchunk1) { Array($0) })
        var audioFormat = UInt16(1).littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &audioFormat) { Array($0) })
        var ch = numChannels.littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &ch) { Array($0) })
        var sr = UInt32(sampleRate).littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &sr) { Array($0) })
        var br = byteRate.littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &br) { Array($0) })
        var ba = blockAlign.littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &ba) { Array($0) })
        var bps = bitsPerSample.littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &bps) { Array($0) })
        wav.append(contentsOf: [0x64, 0x61, 0x74, 0x61])
        var ds = dataSize.littleEndian
        wav.append(contentsOf: Swift.withUnsafeBytes(of: &ds) { Array($0) })
        wav.append(pcmData)

        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketagy-watch-tx-\(UUID().uuidString).wav")
        do {
            try wav.write(to: url, options: .atomic)
            return url
        } catch {
            return nil
        }
    }
}
