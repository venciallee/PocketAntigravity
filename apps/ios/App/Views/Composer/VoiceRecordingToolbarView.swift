import SwiftUI
import AntigravityData

/// In-place Claude-inspired voice recording toolbar rendered inside `ChatComposerView`'s bottom row
/// whenever live dictation is starting, recording, or flushing trailing words for direct send.
///
/// Layout (zero vertical jump vs `unifiedComposerToolbar`):
/// `[ × Cancel & Restore ]   [ •••|||••||••• Scrolling Dot-Bar Waveform ]   [ ■ Stop ] [ → Send ]`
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
            // 1. Left: Cancel & Restore Original Draft (`×`)
            Button {
                onCancel()
            } label: {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.surfaceBadge)
                        .frame(width: 36, height: 36)
                    Image(systemName: "xmark")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                .frame(width: 36, height: AntigravityTheme.minTouchTargetPt)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(language.t("Cancel dictation", "取消语音输入"))
            .accessibilityIdentifier("composer-btn-voice-cancel")

            // 2. Center: Scrolling Dot-Bar Live Waveform
            VoiceWaveformStripView(
                samples: samples,
                isStarting: isStarting,
                isFlushing: isFinishingForSend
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

            // 3. Right: Stop-to-Edit (`■`) + Direct-Send (`→` / `⚡`)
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

/// GPU-backed `Canvas` rendering a scrolling dot-bar acoustic waveform:
/// quiet moments form crisp minimal dots (`2.4pt`), speech expands into rounded vertical bars
/// flowing smoothly right-to-left with subtle horizontal edge fade.
private struct VoiceWaveformStripView: View {
    let samples: [Float]
    let isStarting: Bool
    let isFlushing: Bool

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 20.0, paused: !isStarting)) { timeline in
            let phase = isStarting ? timeline.date.timeIntervalSinceReferenceDate * 4.2 : 0.0
            Canvas(opaque: false, colorMode: .linear, rendersAsynchronously: false) { context, size in
                guard size.width > 8, size.height > 4 else { return }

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
                    let amplitude: CGFloat
                    if isStarting {
                        let normPos = Double(idx) / Double(max(1, barCount - 1))
                        let wave = 0.5 + 0.5 * sin(phase - normPos * 5.2)
                        amplitude = CGFloat(0.05 + 0.14 * wave)
                    } else if isFlushing {
                        amplitude = 0.0
                    } else {
                        let sampleIdx = sourceStart + idx
                        let raw = sampleIdx < samples.count ? CGFloat(samples[sampleIdx]) : 0
                        amplitude = min(max(raw, 0), 1)
                    }

                    let barHeight = minDotHeight + amplitude * (maxBarHeight - minDotHeight)
                    let x = startX + CGFloat(idx) * (barWidth + actualGap)
                    let y = midY - barHeight * 0.5
                    let rect = CGRect(x: x, y: y, width: barWidth, height: barHeight)

                    let edgeFade = min(
                        min(CGFloat(idx + 1) / 4.0, CGFloat(barCount - idx) / 3.0),
                        1.0
                    )
                    let intensityOpacity: Double
                    if isFlushing {
                        intensityOpacity = 0.24
                    } else if amplitude > 0.12 {
                        intensityOpacity = 0.48 + Double(amplitude) * 0.52
                    } else {
                        intensityOpacity = 0.28
                    }
                    let finalOpacity = intensityOpacity * (0.30 + 0.70 * Double(edgeFade))

                    let path = Path(roundedRect: rect, cornerRadius: barWidth * 0.5)
                    context.fill(path, with: .color(baseColor.opacity(finalOpacity)))
                }
            }
        }
    }
}
