import SwiftUI
import AntigravityData

/// Standalone Claude-inspired voice recording toolbar retained for reuse/previews.
/// `ChatComposerView` uses `VoiceWaveformStripView` directly inside its persistent shared-anchor
/// morphing toolbar so `+ ⇄ ×`, `mic ⇄ ■`, and pinned `→` transition with interruptible iOS springs.
public struct VoiceRecordingToolbarView: View {
    public let samples: [Float]
    public let isStarting: Bool
    public let isFinishingForSend: Bool
    public let canSend: Bool
    public let isMidTurnSteer: Bool
    public let language: AppLanguage
    public let onCancel: () -> Void
    public let onStopToEdit: () -> Void
    public let onDirectSend: () -> Void

    public init(
        samples: [Float],
        isStarting: Bool,
        isFinishingForSend: Bool,
        canSend: Bool,
        isMidTurnSteer: Bool,
        language: AppLanguage,
        onCancel: @escaping () -> Void,
        onStopToEdit: @escaping () -> Void,
        onDirectSend: @escaping () -> Void
    ) {
        self.samples = samples
        self.isStarting = isStarting
        self.isFinishingForSend = isFinishingForSend
        self.canSend = canSend
        self.isMidTurnSteer = isMidTurnSteer
        self.language = language
        self.onCancel = onCancel
        self.onStopToEdit = onStopToEdit
        self.onDirectSend = onDirectSend
    }

    private var isSendEnabled: Bool {
        canSend && !isFinishingForSend
    }

    private var sendBackground: Color {
        (canSend || isFinishingForSend)
            ? AntigravityTheme.accentPeriwinkle
            : AntigravityTheme.surfacePopover
    }

    private var sendForeground: Color {
        (canSend || isFinishingForSend)
            ? AntigravityTheme.inkOnPrimaryCTA
            : AntigravityTheme.inkSecondary
    }

    public var body: some View {
        HStack(spacing: 8) {
            Button {
                onCancel()
            } label: {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.surfaceBadge)
                        .frame(width: 36, height: 36)
                    Image(systemName: "plus")
                        .font(.system(size: 16.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .rotationEffect(.degrees(45))
                }
                .frame(width: 36, height: AntigravityTheme.minTouchTargetPt)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(language.t("Cancel dictation", "取消语音输入"))
            .accessibilityIdentifier("composer-btn-voice-cancel")

            VoiceWaveformStripView(
                samples: samples,
                isStarting: isStarting,
                isFlushing: isFinishingForSend,
                revealProgress: 1.0
            )
            .frame(maxWidth: .infinity)
            .frame(height: 30)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(
                isStarting
                    ? language.t("Starting microphone", "正在启动麦克风")
                    : (isFinishingForSend
                        ? language.t("Finalizing speech", "正在收尾语音")
                        : language.t("Listening to voice input", "正在聆听语音输入"))
            )
            .accessibilityIdentifier("composer-voice-waveform")

            HStack(spacing: 6) {
                Button {
                    onStopToEdit()
                } label: {
                    ZStack {
                        Circle()
                            .fill(AntigravityTheme.surfaceBadge)
                            .frame(width: 36, height: 36)
                        RoundedRectangle(cornerRadius: 2.5, style: .continuous)
                            .fill(AntigravityTheme.inkReading)
                            .frame(width: 10.5, height: 10.5)
                    }
                    .opacity(isFinishingForSend ? 0.45 : 1.0)
                    .frame(width: 36, height: AntigravityTheme.minTouchTargetPt)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(isFinishingForSend)
                .accessibilityLabel(language.t("Stop dictation and edit", "停止收音并编辑"))
                .accessibilityIdentifier("composer-btn-voice-stop")

                Button {
                    onDirectSend()
                } label: {
                    ZStack {
                        Circle()
                            .fill(sendBackground)
                            .frame(width: 36, height: 36)

                        if isFinishingForSend {
                            ProgressView()
                                .controlSize(.small)
                                .tint(AntigravityTheme.inkOnPrimaryCTA)
                        } else {
                            Image(systemName: isMidTurnSteer ? "bolt.fill" : "arrow.right")
                                .font(.system(size: isMidTurnSteer ? 14.5 : 15.5, weight: .bold))
                                .foregroundStyle(sendForeground)
                        }
                    }
                    .frame(width: 36, height: AntigravityTheme.minTouchTargetPt)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(!isSendEnabled)
                .animation(.snappy(duration: 0.18), value: canSend)
                .animation(.snappy(duration: 0.18), value: isFinishingForSend)
                .accessibilityLabel(
                    isMidTurnSteer
                        ? language.t("Finish dictation and steer agent", "完成语音并立即引导代理")
                        : language.t("Finish dictation and send", "完成语音并发送")
                )
                .accessibilityIdentifier("composer-btn-voice-send")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-voice-recording-bar")
    }
}

/// GPU-backed `Animatable` `Canvas` rendering a scrolling dot-bar acoustic waveform with
/// iOS-native right-to-left staggered dot unfurl (`revealProgress: 0 -> 1`) and smooth vertical
/// bar collapse + gather back toward the mic slot (`revealProgress: 1 -> 0`).
nonisolated public struct VoiceWaveformStripView: View, Animatable {
    public let samples: [Float]
    public let isStarting: Bool
    public let isFlushing: Bool
    public var revealProgress: CGFloat

    public var animatableData: CGFloat {
        get { revealProgress }
        set { revealProgress = newValue }
    }

    public init(
        samples: [Float],
        isStarting: Bool,
        isFlushing: Bool,
        revealProgress: CGFloat = 1.0
    ) {
        self.samples = samples
        self.isStarting = isStarting
        self.isFlushing = isFlushing
        self.revealProgress = revealProgress
    }

    @MainActor
    public var body: some View {
        let clampedReveal = min(max(revealProgress, 0), 1)
        TimelineView(.animation(minimumInterval: 1.0 / 20.0, paused: !isStarting || clampedReveal <= 0.01)) { timeline in
            let phase = isStarting ? timeline.date.timeIntervalSinceReferenceDate * 4.2 : 0.0
            Canvas(opaque: false, colorMode: .linear, rendersAsynchronously: false) { context, size in
                guard clampedReveal > 0.005, size.width > 8, size.height > 4 else { return }

                let barWidth: CGFloat = 2.4
                let minSpacing: CGFloat = 3.0
                let slotWidth = barWidth + minSpacing
                let maxFitCount = max(8, Int((size.width + minSpacing) / slotWidth))
                let barCount = min(max(samples.count, VoiceWaveformNormalizer.defaultBarCount), maxFitCount)
                guard barCount > 0 else { return }

                let actualGap: CGFloat = barCount > 1
                    ? (size.width - CGFloat(barCount) * barWidth) / CGFloat(barCount - 1)
                    : 0
                let totalWidth = CGFloat(barCount) * barWidth + CGFloat(max(0, barCount - 1)) * actualGap
                let startX = (size.width - totalWidth) * 0.5
                let midY = size.height * 0.5
                let minDotHeight: CGFloat = 2.4
                let maxBarHeight = max(minDotHeight + 2, min(22.0, size.height - 4.0))

                let sourceStart = max(0, samples.count - barCount)
                let baseColor = AntigravityTheme.inkReading

                for idx in 0..<barCount {
                    // Right-to-left stagger emanating from the Mic/Stop anchor slot
                    let distFromMic = CGFloat(barCount - 1 - idx) / CGFloat(max(1, barCount - 1))
                    let delay = distFromMic * 0.36
                    let localReveal = min(max((clampedReveal - delay) / (1.0 - delay), 0), 1)
                    guard localReveal > 0.01 else { continue }

                    let baseAmplitude: CGFloat
                    if isStarting {
                        let normPos = Double(idx) / Double(max(1, barCount - 1))
                        let wave = 0.5 + 0.5 * sin(phase - normPos * 5.2)
                        baseAmplitude = CGFloat(0.05 + 0.14 * wave)
                    } else if isFlushing {
                        baseAmplitude = 0.0
                    } else {
                        let sampleIdx = sourceStart + idx
                        let raw = sampleIdx < samples.count ? CGFloat(samples[sampleIdx]) : 0
                        baseAmplitude = min(max(raw, 0), 1)
                    }

                    // Active bars flatten smoothly toward baseline dots before dots gather away
                    let shapedAmplitude = baseAmplitude * pow(localReveal, 1.35)
                    let barHeight = max(
                        1.5,
                        (minDotHeight + shapedAmplitude * (maxBarHeight - minDotHeight)) * (0.35 + 0.65 * localReveal)
                    )
                    let driftX = (1.0 - localReveal) * 8.0
                    let x = startX + CGFloat(idx) * (barWidth + actualGap) + driftX
                    let y = midY - barHeight * 0.5
                    let rect = CGRect(x: x, y: y, width: barWidth, height: barHeight)

                    let edgeFade = min(
                        min(CGFloat(idx + 1) / 4.0, CGFloat(barCount - idx) / 3.0),
                        1.0
                    )
                    let intensityOpacity: Double
                    if isFlushing {
                        intensityOpacity = 0.24
                    } else if shapedAmplitude > 0.12 {
                        intensityOpacity = 0.48 + Double(shapedAmplitude) * 0.52
                    } else {
                        intensityOpacity = 0.28
                    }
                    let finalOpacity = intensityOpacity * (0.30 + 0.70 * Double(edgeFade)) * Double(localReveal)

                    let path = Path(roundedRect: rect, cornerRadius: barWidth * 0.5)
                    context.fill(path, with: .color(baseColor.opacity(finalOpacity)))
                }
            }
        }
    }
}
