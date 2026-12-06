import SwiftUI
import AntigravityData

/// Screen `W07_VOICE_INPUT`: Watch · 语音输入 (Launch-to-listen Path A voice engine with 3-state orb/wave
/// feedback — Listening / Thinking / Talking — plus audio-interruption `Resume` recovery,
/// target selector pill, live transcript, speaker TTS toggle, and Double Tap Stop/Send controls).
public struct WatchVoiceInputView: View {
    @Bindable public var store: WatchAppStore
    public var onDismiss: () -> Void

    private static let baseBarHeights: [CGFloat] = [5, 9, 17, 7, 20, 14, 17, 9, 9, 9, 6]

    public init(store: WatchAppStore, onDismiss: @escaping () -> Void) {
        self.store = store
        self.onDismiss = onDismiss
    }

    private var targetTitle: String {
        store.voiceTargetDisplayTitle
    }

    private var activePhase: WatchVoiceSessionPhase {
        store.voicePhase
    }

    private var phaseAccentColor: Color {
        switch activePhase {
        case .listening:
            return store.voiceEngine.isMuted ? WatchTheme.inkMuted : WatchTheme.accentPeriwinkle
        case .thinking:
            return WatchTheme.accentPeriwinkle
        case .speaking:
            return WatchTheme.emerald
        case .interrupted:
            return WatchTheme.amber
        case .idle:
            return WatchTheme.inkSecondary
        }
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            topBar
                .padding(.horizontal, 8)
                .padding(.top, WatchTheme.topSafeInsetCompact)

            HStack(spacing: 5) {
                Button {
                    WatchHaptics.click()
                    store.cycleVoiceTargetSession()
                } label: {
                    HStack(spacing: 4) {
                        Text("To: \(targetTitle)")
                            .font(.system(size: 11.5, weight: .regular))
                            .foregroundStyle(WatchTheme.inkSubtlePill)
                            .lineLimit(1)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 8.5, weight: .semibold))
                            .foregroundStyle(WatchTheme.inkSecondary)
                    }
                    .padding(.horizontal, 8.5)
                    .padding(.vertical, 4)
                    .background(Capsule().fill(WatchTheme.card))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("watch.voice.targetSelector")

                Spacer(minLength: 2)

                phaseBadge
            }
            .padding(.horizontal, 8)
            .padding(.top, 5)

            transcriptArea
                .padding(.horizontal, 8)
                .padding(.top, 7)

            Spacer(minLength: 4)

            stateVisualArea
                .frame(maxWidth: .infinity)
                .padding(.vertical, 3)

            if activePhase == .interrupted {
                interruptedHint
                    .padding(.bottom, 5)
            } else {
                Text(subtitleHintText)
                    .font(.system(size: 11, weight: .regular))
                    .foregroundStyle(WatchTheme.inkMuted)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity)
                    .padding(.top, 2)
                    .padding(.bottom, 7)
            }

            bottomControlsBar
                .padding(.horizontal, 8)
                .padding(.bottom, WatchTheme.bottomBezelInset)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(WatchTheme.canvas.ignoresSafeArea())
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .toolbar(.hidden, for: .automatic)
    }

    private var topBar: some View {
        HStack {
            WatchCircleChromeButton(
                systemName: "xmark",
                accessibilityId: "watch.voice.close",
                action: {
                    onDismiss()
                }
            )
            Spacer()
            HStack(spacing: 5) {
                WatchCircleChromeButton(
                    systemName: store.voiceEngine.isMuted ? "mic.slash" : "mic",
                    foreground: store.voiceEngine.isMuted ? WatchTheme.coralRed : WatchTheme.inkPrimary,
                    background: WatchTheme.topChromeCircle,
                    diameter: 26,
                    iconSize: 11,
                    accessibilityId: "watch.voice.muteButton",
                    action: {
                        store.toggleVoiceMute()
                    }
                )
                WatchCircleChromeButton(
                    systemName: store.voiceEngine.isVoiceFeedbackEnabled ? "speaker.wave.2" : "speaker.slash",
                    foreground: store.voiceEngine.isVoiceFeedbackEnabled ? WatchTheme.accentPeriwinkle : WatchTheme.inkMuted,
                    background: WatchTheme.topChromeCircle,
                    diameter: 26,
                    iconSize: 11,
                    accessibilityId: "watch.voice.speakerToggle",
                    action: {
                        store.toggleVoiceFeedback()
                    }
                )
            }
        }
    }

    private var phaseBadge: some View {
        HStack(spacing: 4) {
            Circle()
                .fill(phaseAccentColor)
                .frame(width: 5.5, height: 5.5)
            Text(activePhase.displayLabel)
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(phaseAccentColor)
                .lineLimit(1)
        }
        .padding(.horizontal, 6.5)
        .padding(.vertical, 3.5)
        .background(Capsule().fill(WatchTheme.card))
        .accessibilityIdentifier("watch.voice.phaseBadge")
    }

    private var subtitleHintText: String {
        if let hint = store.voiceEngine.statusHint, !hint.isEmpty {
            return hint
        }
        switch activePhase {
        case .listening:
            return "Double tap to send"
        case .thinking:
            return "Transcribing on iPhone…"
        case .speaking:
            return "Speaking summary…"
        case .interrupted:
            return "Audio paused"
        case .idle:
            return "Double tap to send"
        }
    }

    private var interruptedHint: some View {
        Text(store.voiceEngine.statusHint ?? "Paused by audio interruption")
            .font(.system(size: 10.8, weight: .medium))
            .foregroundStyle(WatchTheme.amber)
            .lineLimit(1)
            .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private var transcriptArea: some View {
        if store.isVerificationMode || !store.combinedVoiceDraftText.isEmpty {
            (
                Text(store.voiceCommittedText)
                    .foregroundStyle(WatchTheme.inkPrimary)
                + Text(store.voicePartialWord)
                    .foregroundStyle(WatchTheme.inkMuted)
            )
            .font(.system(size: 14.2, weight: .bold))
            .lineSpacing(1.5)
            .lineLimit(3)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityIdentifier("watch.voice.transcript")
        } else if activePhase == .listening || activePhase == .thinking {
            Button {
                WatchHaptics.click()
                store.launchNativeWatchDictationFallback()
            } label: {
                VStack(alignment: .leading, spacing: 3) {
                    Text(activePhase == .thinking ? "Transcribing speech…" : "Speak your instruction…")
                        .font(.system(size: 14.2, weight: .bold))
                        .foregroundStyle(WatchTheme.inkPrimary)
                        .lineLimit(2)
                    Text("Tap for Watch keyboard / Scribble")
                        .font(.system(size: 10.5, weight: .regular))
                        .foregroundStyle(WatchTheme.inkSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("watch.voice.transcript")
        } else {
            TextField(
                "Tap to dictate…",
                text: Binding(
                    get: { store.voiceCommittedText },
                    set: { newValue in
                        store.voiceCommittedText = newValue
                        store.voicePartialWord = ""
                    }
                )
            )
            .font(.system(size: 14.2, weight: .semibold))
            .foregroundStyle(WatchTheme.inkPrimary)
            .accessibilityIdentifier("watch.voice.dictationField")
        }
    }

    @ViewBuilder
    private var stateVisualArea: some View {
        switch activePhase {
        case .thinking:
            HStack(spacing: 8) {
                WatchRunningArcView(size: 16, lineWidth: 2.2, isAnimated: !store.isVerificationMode)
                Text("Thinking")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.accentPeriwinkle)
            }
            .frame(height: 22)
        case .speaking:
            TimelineView(.animation(minimumInterval: 1.0 / 30.0, paused: store.isVerificationMode)) { context in
                let t = store.isVerificationMode ? 0.0 : context.date.timeIntervalSinceReferenceDate * 4.0
                waveformCanvas(phase: store.isVerificationMode ? nil : t, levels: nil, color: WatchTheme.emerald)
            }
        case .interrupted:
            HStack(spacing: 5) {
                Image(systemName: "pause.circle.fill")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(WatchTheme.amber)
                Text("Paused")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.amber)
            }
            .frame(height: 22)
        case .listening:
            if !store.isVerificationMode {
                TimelineView(.animation(minimumInterval: 1.0 / 30.0, paused: store.voiceEngine.isMuted)) { context in
                    let t = context.date.timeIntervalSinceReferenceDate * 4.5
                    let liveLevels = store.voiceEngine.latestWaveformLevelsSnapshot()
                    waveformCanvas(
                        phase: t,
                        levels: liveLevels,
                        color: store.voiceEngine.isMuted ? WatchTheme.inkMuted : WatchTheme.accentPeriwinkle,
                        isMuted: store.voiceEngine.isMuted
                    )
                }
            } else {
                waveformCanvas(phase: nil, levels: nil, color: WatchTheme.accentPeriwinkle)
            }
        case .idle:
            waveformCanvas(phase: nil, levels: nil, color: WatchTheme.accentPeriwinkle)
        }
    }

    private func waveformCanvas(
        phase: Double?,
        levels: [CGFloat]?,
        color: Color,
        isMuted: Bool = false
    ) -> some View {
        Canvas { context, size in
            let barCount = Self.baseBarHeights.count
            guard barCount > 0 else { return }
            let barWidth: CGFloat = 3.0
            let spacing: CGFloat = 3.5
            let totalWidth = CGFloat(barCount) * barWidth + CGFloat(max(0, barCount - 1)) * spacing
            let startX = (size.width - totalWidth) * 0.5
            let midY = size.height * 0.5

            for (idx, baseH) in Self.baseBarHeights.enumerated() {
                let height: CGFloat
                if isMuted {
                    height = 4
                } else if let phase, let levels {
                    let meter = idx < levels.count ? levels[idx] : 0.45
                    let wave = 0.65 + 0.35 * abs(sin(phase + Double(idx) * 0.65))
                    height = max(4, min(22, max(baseH * 0.55, 22 * meter) * wave))
                } else if let phase {
                    let wave = 0.65 + 0.45 * abs(sin(phase + Double(idx) * 0.65))
                    height = max(4, min(22, baseH * wave))
                } else {
                    height = baseH
                }

                let x = startX + CGFloat(idx) * (barWidth + spacing)
                let y = midY - height * 0.5
                let rect = CGRect(x: x, y: y, width: barWidth, height: height)
                context.fill(Path(roundedRect: rect, cornerRadius: barWidth * 0.5), with: .color(color))
            }
        }
        .frame(height: 22)
    }

    private var bottomControlsBar: some View {
        HStack(spacing: 8) {
            Button {
                store.toggleVoiceCaptureOrStop()
            } label: {
                Group {
                    if activePhase == .listening || store.isVoiceListening {
                        RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                            .fill(WatchTheme.inkPrimary)
                            .frame(width: 11, height: 11)
                    } else {
                        Image(systemName: "mic.fill")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(WatchTheme.inkPrimary)
                    }
                }
                .frame(width: WatchTheme.bottomControlHeight, height: WatchTheme.bottomControlHeight)
                .background(Circle().fill(WatchTheme.elevatedButton))
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("watch.voice.stopButton")

            if activePhase == .interrupted {
                Button {
                    store.resumeVoiceSession()
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "play.fill")
                            .font(.system(size: 12, weight: .bold))
                        Text("Resume")
                            .font(.system(size: 14, weight: .bold))
                    }
                    .foregroundStyle(WatchTheme.inkOnAmber)
                    .frame(maxWidth: .infinity)
                    .frame(height: WatchTheme.bottomControlHeight)
                    .background(Capsule().fill(WatchTheme.amber))
                }
                .buttonStyle(.plain)
                .watchPrimaryDoubleTap()
                .accessibilityIdentifier("watch.voice.resumeButton")
            } else {
                Button {
                    store.submitVoiceReply()
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "arrow.up")
                            .font(.system(size: 13.5, weight: .bold))
                        Text("Send")
                            .font(.system(size: 14.5, weight: .bold))
                    }
                    .foregroundStyle(WatchTheme.inkOnPeriwinkle)
                    .frame(maxWidth: .infinity)
                    .frame(height: WatchTheme.bottomControlHeight)
                    .background(Capsule().fill(WatchTheme.accentPeriwinkle))
                }
                .buttonStyle(.plain)
                .watchPrimaryDoubleTap()
                .accessibilityIdentifier("watch.voice.sendButton")
            }
        }
    }
}
