import Foundation
import AntigravityData
#if canImport(os)
import os
#endif
#if canImport(Speech) && os(iOS)
import Speech
#endif

/// Native iOS Path-A Speech-to-Text engine invoked by `WatchConnectivityBridge` when Apple Watch
/// streams raw 16kHz PCM audio (or recorded audio files) for transcription.
///
/// watchOS does not expose `Speech.framework` (`SFSpeechRecognizer` / `SpeechAnalyzer`), so
/// delegating transcription to the paired iPhone gives Apple Watch full custom launch-to-listen
/// UI, real-time waveforms, and zero-cost Apple native bilingual (`zh-CN` <-> `en-US`) recognition.
public actor WatchVoiceTranscriptionService {
    public static let shared = WatchVoiceTranscriptionService()

    private static let preferredLanguageDefaultsKey = "antigravity.voice.dictationLanguage"
    private static let lastDetectedLocaleDefaultsKey = "antigravity.voice.lastDetectedLocale"

    private init() {}

    /// Transcribes a Watch Path A `WatchVoiceAudioRequest` containing 16-bit signed mono PCM audio.
    public func transcribe(_ request: WatchVoiceAudioRequest) async -> WatchVoiceTranscriptResponse {
        guard !request.pcm16MonoData.isEmpty else {
            return WatchVoiceTranscriptResponse(
                sessionId: request.sessionId,
                committedText: "",
                isFinal: true,
                detectedApprovalIntent: .none,
                errorMessage: "No speech audio captured."
            )
        }

        let wavData = Self.wrapPCM16MonoAsWAV(
            pcmData: request.pcm16MonoData,
            sampleRate: max(8_000, request.sampleRate)
        )
        let tempURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketagy-watch-\(UUID().uuidString).wav")
        do {
            try wavData.write(to: tempURL, options: .atomic)
        } catch {
            return WatchVoiceTranscriptResponse(
                sessionId: request.sessionId,
                committedText: "",
                isFinal: true,
                detectedApprovalIntent: .none,
                errorMessage: "Failed to stage Watch audio buffer."
            )
        }
        defer {
            try? FileManager.default.removeItem(at: tempURL)
        }

        return await transcribeAudioFile(
            at: tempURL,
            sessionId: request.sessionId,
            localeHint: request.localeHint,
            purpose: request.purpose
        )
    }

    /// Transcribes a staged audio file (`.wav` / `.caf` / `.m4a`) received via `WCSession.transferFile`.
    public func transcribeAudioFile(
        at fileURL: URL,
        sessionId: String,
        localeHint: String?,
        purpose: WatchVoiceCapturePurpose
    ) async -> WatchVoiceTranscriptResponse {
        #if canImport(Speech) && os(iOS)
        let status = SFSpeechRecognizer.authorizationStatus()
        guard status == .authorized else {
            let msg = status == .notDetermined
                ? "Open Pocket AGY on iPhone to enable Speech Recognition."
                : "Enable Speech Recognition for Pocket AGY in iPhone Settings."
            return WatchVoiceTranscriptResponse(
                sessionId: sessionId,
                committedText: "",
                isFinal: true,
                detectedApprovalIntent: .none,
                errorMessage: msg
            )
        }

        let locales = Self.resolveCandidateLocales(localeHint: localeHint, purpose: purpose)
        var lastError: String? = nil

        for localeId in locales {
            guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: localeId)),
                  recognizer.isAvailable else {
                continue
            }
            let outcome = await Self.recognizeFile(at: fileURL, using: recognizer)
            let cleaned = outcome.transcript.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleaned.isEmpty {
                let intent: WatchVoiceApprovalIntent = (purpose == .approvalConfirmation)
                    ? WatchVoiceApprovalParser.parseIntent(from: cleaned)
                    : .none
                if purpose == .approvalConfirmation && intent == .none && locales.count > 1 {
                    // Try alternate bilingual recognizer (e.g. zh-CN <-> en-US) before giving up on intent.
                    lastError = outcome.errorMessage
                    continue
                }
                return WatchVoiceTranscriptResponse(
                    sessionId: sessionId,
                    committedText: cleaned,
                    partialText: "",
                    isFinal: true,
                    detectedApprovalIntent: intent,
                    errorMessage: nil
                )
            }
            lastError = outcome.errorMessage
        }

        return WatchVoiceTranscriptResponse(
            sessionId: sessionId,
            committedText: "",
            partialText: "",
            isFinal: true,
            detectedApprovalIntent: .none,
            errorMessage: lastError ?? "Didn't catch that. Try speaking closer to your Watch."
        )
        #else
        return WatchVoiceTranscriptResponse(
            sessionId: sessionId,
            committedText: "",
            isFinal: true,
            detectedApprovalIntent: .none,
            errorMessage: "Speech recognition requires a paired iPhone."
        )
        #endif
    }

    /// Encodes 16-bit signed little-endian mono PCM into a standard 44-byte RIFF/WAVE container.
    public nonisolated static func wrapPCM16MonoAsWAV(pcmData: Data, sampleRate: Int) -> Data {
        let numChannels: UInt16 = 1
        let bitsPerSample: UInt16 = 16
        let byteRate = UInt32(sampleRate) * UInt32(numChannels) * UInt32(bitsPerSample / 8)
        let blockAlign = numChannels * (bitsPerSample / 8)
        let dataSize = UInt32(pcmData.count)
        let chunkSize = 36 + dataSize

        var wav = Data(capacity: 44 + pcmData.count)
        wav.append(contentsOf: [0x52, 0x49, 0x46, 0x46]) // "RIFF"
        wav.appendLittleEndian(chunkSize)
        wav.append(contentsOf: [0x57, 0x41, 0x56, 0x45]) // "WAVE"
        wav.append(contentsOf: [0x66, 0x6D, 0x74, 0x20]) // "fmt "
        wav.appendLittleEndian(UInt32(16))               // Subchunk1Size (PCM)
        wav.appendLittleEndian(UInt16(1))                // AudioFormat (PCM)
        wav.appendLittleEndian(numChannels)
        wav.appendLittleEndian(UInt32(sampleRate))
        wav.appendLittleEndian(byteRate)
        wav.appendLittleEndian(blockAlign)
        wav.appendLittleEndian(bitsPerSample)
        wav.append(contentsOf: [0x64, 0x61, 0x74, 0x61]) // "data"
        wav.appendLittleEndian(dataSize)
        wav.append(pcmData)
        return wav
    }

    #if canImport(Speech) && os(iOS)
    private nonisolated static func resolveCandidateLocales(
        localeHint: String?,
        purpose: WatchVoiceCapturePurpose
    ) -> [String] {
        var candidates: [String] = []
        if let hint = localeHint?.trimmingCharacters(in: .whitespacesAndNewlines), !hint.isEmpty {
            candidates.append(contentsOf: VoiceLocaleResolver.normalizeSpeechLocaleTags(hint))
        }
        if let saved = UserDefaults.standard.string(forKey: preferredLanguageDefaultsKey),
           saved != VoiceDictationLanguage.auto.rawValue {
            candidates.append(contentsOf: VoiceLocaleResolver.normalizeSpeechLocaleTags(saved))
        }
        if let last = UserDefaults.standard.string(forKey: lastDetectedLocaleDefaultsKey), !last.isEmpty {
            candidates.append(contentsOf: VoiceLocaleResolver.normalizeSpeechLocaleTags(last))
        }
        for preferred in Locale.preferredLanguages.prefix(3) {
            candidates.append(contentsOf: VoiceLocaleResolver.normalizeSpeechLocaleTags(preferred))
        }
        if purpose == .approvalConfirmation {
            candidates.append("en-US")
            candidates.append("zh-CN")
        } else {
            candidates.append("en-US")
            candidates.append("zh-CN")
        }

        let supported = Set(SFSpeechRecognizer.supportedLocales().map(\.identifier))
        var seen = Set<String>()
        var resolved: [String] = []
        for tag in candidates {
            if let matched = supported.first(where: { $0.caseInsensitiveCompare(tag) == .orderedSame }),
               seen.insert(matched).inserted {
                resolved.append(matched)
            }
        }
        if resolved.isEmpty, let fallback = SFSpeechRecognizer()?.locale.identifier {
            resolved.append(fallback)
        }
        return Array(resolved.prefix(2))
    }

    private struct RecognitionOutcome: Sendable {
        let transcript: String
        let errorMessage: String?
    }

    private nonisolated static func recognizeFile(
        at url: URL,
        using recognizer: SFSpeechRecognizer
    ) async -> RecognitionOutcome {
        await withCheckedContinuation { continuation in
            let request = SFSpeechURLRecognitionRequest(url: url)
            request.shouldReportPartialResults = false
            request.addsPunctuation = true

            final class ResumeGuard: @unchecked Sendable {
                private let lock = NSLock()
                private var isFinished = false
                private var taskBox: SFSpeechRecognitionTask?
                private let continuation: CheckedContinuation<RecognitionOutcome, Never>

                init(_ continuation: CheckedContinuation<RecognitionOutcome, Never>) {
                    self.continuation = continuation
                }

                func attach(_ task: SFSpeechRecognitionTask) {
                    lock.lock()
                    self.taskBox = task
                    lock.unlock()
                }

                func finish(_ outcome: RecognitionOutcome) {
                    lock.lock()
                    if isFinished {
                        lock.unlock()
                        return
                    }
                    isFinished = true
                    let taskToCancel = self.taskBox
                    self.taskBox = nil
                    lock.unlock()
                    taskToCancel?.cancel()
                    continuation.resume(returning: outcome)
                }
            }

            let guardBox = ResumeGuard(continuation)
            let recognitionTask = recognizer.recognitionTask(with: request) { result, error in
                if let result {
                    let text = result.bestTranscription.formattedString
                    if result.isFinal {
                        guardBox.finish(RecognitionOutcome(transcript: text, errorMessage: nil))
                    }
                } else if let error {
                    guardBox.finish(RecognitionOutcome(transcript: "", errorMessage: error.localizedDescription))
                }
            }
            guardBox.attach(recognitionTask)

            // Safety timeout so Watch UI never hangs indefinitely in Thinking state.
            DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + 8.0) {
                guardBox.finish(RecognitionOutcome(transcript: "", errorMessage: "Speech transcription timed out."))
            }
        }
    }
    #endif
}

private extension Data {
    mutating func appendLittleEndian<T: FixedWidthInteger>(_ value: T) {
        var le = value.littleEndian
        Swift.withUnsafeBytes(of: &le) { bytes in
            append(contentsOf: bytes)
        }
    }
}
