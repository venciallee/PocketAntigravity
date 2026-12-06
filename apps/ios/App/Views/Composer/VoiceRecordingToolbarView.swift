import SwiftUI
import AntigravityData
#if canImport(os)
import os
#endif

/// Lock-protected, non-observable live acoustic waveform feed shared between `VoiceInputManager`'s
/// CoreAudio tap and `VoiceWaveformStripView`'s display-synced `Canvas`.
///
/// Keeping live amplitude history out of `@Observable` avoids re-evaluating `ChatComposerView.body`
/// on every audio tick, while advancing a fixed-timestep ring buffer directly on display VSync
/// produces zero-allocation 60/120fps continuous scrolling with zero timer drift.
public final class VoiceWaveformFeed: @unchecked Sendable {
    private struct InputState {
        var liveNormalized: Float = 0
        var stepPeakNormalized: Float = 0
        var lastInputUptime: TimeInterval = 0
        var isAcceptingInput: Bool = false
    }

    private struct RenderState {
        var ring: [Float]
        var head: Int = 0
        var liveLevel: Float = 0
        var scrollAccumulator: Double = 0
        var lastFrameTimestamp: Double? = nil
        var startingBlend: Double = 0

        init(capacity: Int) {
            self.ring = Array(repeating: 0, count: max(1, capacity))
        }
    }

    public struct FrameSnapshot: Sendable {
        public let scrollFraction: CGFloat
        public let liveLevel: CGFloat
        public let startingBlend: CGFloat
        public let historyCount: Int
        fileprivate let ring: [Float]
        fileprivate let head: Int

        public func sample(atLogicalIndex index: Int) -> Float {
            guard !ring.isEmpty, index >= 0, index < ring.count else { return 0 }
            let physical = (head + index) % ring.count
            return ring[physical]
        }
    }

    private let capacity: Int
    private let inputLock: OSAllocatedUnfairLock<InputState>
    private let renderLock: OSAllocatedUnfairLock<RenderState>

    public init(capacity: Int = VoiceWaveformNormalizer.defaultBarCount) {
        let safeCap = max(8, capacity)
        self.capacity = safeCap
        self.inputLock = OSAllocatedUnfairLock(initialState: InputState())
        self.renderLock = OSAllocatedUnfairLock(initialState: RenderState(capacity: safeCap))
    }

    /// Resets the ring buffer and envelope state at the start of a new dictation session.
    public func resetForNewSession(isStarting: Bool = true) {
        inputLock.withLock { state in
            state.liveNormalized = 0
            state.stepPeakNormalized = 0
            state.lastInputUptime = 0
            state.isAcceptingInput = true
        }
        renderLock.withLock { state in
            for idx in state.ring.indices {
                state.ring[idx] = 0
            }
            state.head = 0
            state.liveLevel = 0
            state.scrollAccumulator = 0
            state.lastFrameTimestamp = nil
            state.startingBlend = isStarting ? 1.0 : 0.0
        }
    }

    /// Freezes the current visual bar heights when stopping/cancelling so the exit spring
    /// (`revealProgress: 1 -> 0`) smoothly collapses active bars down into baseline dots instead
    /// of snapping flat on Frame 0.
    public func freezeForCollapse() {
        inputLock.withLock { state in
            state.liveNormalized = 0
            state.stepPeakNormalized = 0
            state.isAcceptingInput = false
        }
        renderLock.withLock { state in
            state.lastFrameTimestamp = nil
        }
    }

    /// Pushes linear PCM RMS from the realtime CoreAudio tap without touching `@MainActor`.
    public func pushLinearRms(_ rms: Double) {
        let normalized = VoiceWaveformNormalizer.normalizeLinearRms(rms)
        let nowUptime = ProcessInfo.processInfo.systemUptime
        inputLock.withLock { state in
            guard state.isAcceptingInput else { return }
            state.liveNormalized = normalized
            if normalized > state.stepPeakNormalized {
                state.stepPeakNormalized = normalized
            }
            state.lastInputUptime = nowUptime
        }
    }

    /// Advances the continuous scrolling conveyor on display VSync and returns an immutable snapshot
    /// for the `Canvas` draw pass.
    public func advance(
        at timestamp: Double,
        isStarting: Bool,
        isRecording: Bool,
        isFlushing: Bool,
        reduceMotion: Bool
    ) -> FrameSnapshot {
        let nowUptime = ProcessInfo.processInfo.systemUptime
        let stepInterval = VoiceWaveformNormalizer.stepIntervalSeconds

        let incomingTarget: Float = inputLock.withLock { state in
            guard state.isAcceptingInput, isRecording, !isFlushing else { return 0 }
            let age = nowUptime - state.lastInputUptime
            if state.lastInputUptime <= 0 || age > 0.16 {
                return 0
            }
            return max(state.liveNormalized, state.stepPeakNormalized)
        }

        let (snapshot, didCommitStep): (FrameSnapshot, Bool) = renderLock.withLock { state in
            var committedStep = false
            let dt: Double
            if let prev = state.lastFrameTimestamp {
                dt = min(max(timestamp - prev, 0), 0.1)
            } else {
                dt = 0
            }
            state.lastFrameTimestamp = timestamp

            let targetBlend = isStarting ? 1.0 : 0.0
            if dt > 0 {
                let blendRate = dt / 0.18
                if state.startingBlend < targetBlend {
                    state.startingBlend = min(targetBlend, state.startingBlend + blendRate)
                } else if state.startingBlend > targetBlend {
                    state.startingBlend = max(targetBlend, state.startingBlend - blendRate)
                }
            }

            if isRecording && !isFlushing {
                state.liveLevel = VoiceWaveformNormalizer.smoothLevelForDelta(
                    previous: state.liveLevel,
                    incoming: incomingTarget,
                    deltaSeconds: dt
                )
                state.scrollAccumulator += dt
                var commits = 0
                while state.scrollAccumulator >= stepInterval && commits < 4 {
                    state.scrollAccumulator -= stepInterval
                    state.ring[state.head] = state.liveLevel
                    state.head = (state.head + 1) % state.ring.count
                    committedStep = true
                    commits += 1
                }
                if state.scrollAccumulator >= stepInterval {
                    state.scrollAccumulator = state.scrollAccumulator.truncatingRemainder(dividingBy: stepInterval)
                }
            } else if isFlushing {
                state.liveLevel = VoiceWaveformNormalizer.smoothLevelForDelta(
                    previous: state.liveLevel,
                    incoming: 0,
                    deltaSeconds: dt
                )
            }

            let fraction: CGFloat = (reduceMotion || !isRecording)
                ? 0
                : CGFloat(min(max(state.scrollAccumulator / stepInterval, 0), 0.999))

            let frame = FrameSnapshot(
                scrollFraction: fraction,
                liveLevel: CGFloat(state.liveLevel),
                startingBlend: CGFloat(state.startingBlend),
                historyCount: state.ring.count,
                ring: state.ring,
                head: state.head
            )
            return (frame, committedStep)
        }

        if didCommitStep {
            inputLock.withLock { state in
                state.stepPeakNormalized = 0
            }
        }
        return snapshot
    }
}

/// Standalone Claude-inspired voice recording toolbar retained for reuse/previews.
/// `ChatComposerView` uses `VoiceWaveformStripView` directly inside its persistent shared-anchor
/// morphing toolbar so `+ ⇄ ×`, `mic ⇄ ■`, and pinned `→` transition with interruptible iOS springs.
public struct VoiceRecordingToolbarView: View {
    public let samples: [Float]
    public let feed: VoiceWaveformFeed?
    public let isStarting: Bool
    public let isRecording: Bool
    public let isFinishingForSend: Bool
    public let canSend: Bool
    public let isMidTurnSteer: Bool
    public let language: AppLanguage
    public let onCancel: () -> Void
    public let onStopToEdit: () -> Void
    public let onDirectSend: () -> Void

    public init(
        samples: [Float],
        feed: VoiceWaveformFeed? = nil,
        isStarting: Bool,
        isRecording: Bool = false,
        isFinishingForSend: Bool,
        canSend: Bool,
        isMidTurnSteer: Bool,
        language: AppLanguage,
        onCancel: @escaping () -> Void,
        onStopToEdit: @escaping () -> Void,
        onDirectSend: @escaping () -> Void
    ) {
        self.samples = samples
        self.feed = feed
        self.isStarting = isStarting
        self.isRecording = isRecording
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
                feed: feed,
                isStarting: isStarting,
                isRecording: isRecording,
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

/// GPU-backed `Animatable` `Canvas` rendering a display-synced 60/120fps scrolling dot-bar acoustic
/// waveform with right-to-left staggered dot unfurl (`revealProgress: 0 -> 1`) and smooth vertical
/// bar collapse + gather back toward the mic slot (`revealProgress: 1 -> 0`).
nonisolated public struct VoiceWaveformStripView: View, Animatable {
    public let samples: [Float]
    public let feed: VoiceWaveformFeed?
    public let isStarting: Bool
    public let isRecording: Bool
    public let isFlushing: Bool
    public var revealProgress: CGFloat

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var animatableData: CGFloat {
        get { revealProgress }
        set { revealProgress = newValue }
    }

    public init(
        samples: [Float] = [],
        feed: VoiceWaveformFeed? = nil,
        isStarting: Bool,
        isRecording: Bool = false,
        isFlushing: Bool,
        revealProgress: CGFloat = 1.0
    ) {
        self.samples = samples
        self.feed = feed
        self.isStarting = isStarting
        self.isRecording = isRecording
        self.isFlushing = isFlushing
        self.revealProgress = revealProgress
    }

    @MainActor
    public var body: some View {
        let clampedReveal = min(max(revealProgress, 0), 1)
        let shouldAnimate = clampedReveal > 0.005 && (isStarting || isRecording || isFlushing)
        TimelineView(.animation(paused: !shouldAnimate)) { timeline in
            let now = timeline.date.timeIntervalSinceReferenceDate
            let phase = now * 4.2
            Canvas { context, size in
                guard clampedReveal > 0.005, size.width > 8, size.height > 4 else { return }

                let snapshot = feed?.advance(
                    at: now,
                    isStarting: isStarting,
                    isRecording: isRecording,
                    isFlushing: isFlushing,
                    reduceMotion: reduceMotion
                )

                let barWidth: CGFloat = 2.4
                let minSpacing: CGFloat = 3.0
                let slotWidth = barWidth + minSpacing
                let maxFitCount = max(8, Int((size.width + minSpacing) / slotWidth))
                let sourceCount = snapshot?.historyCount ?? samples.count
                let barCount = min(max(sourceCount, VoiceWaveformNormalizer.defaultBarCount), maxFitCount)
                guard barCount > 0 else { return }

                let actualGap: CGFloat = barCount > 1
                    ? (size.width - CGFloat(barCount) * barWidth) / CGFloat(barCount - 1)
                    : 0
                let slotStep = barWidth + actualGap
                let totalWidth = CGFloat(barCount) * barWidth + CGFloat(max(0, barCount - 1)) * actualGap
                let startX = (size.width - totalWidth) * 0.5
                let midY = size.height * 0.5
                let minDotHeight: CGFloat = 2.4
                let maxBarHeight = max(minDotHeight + 2, min(22.0, size.height - 4.0))

                let scrollFraction = snapshot?.scrollFraction ?? 0
                let startingBlend: CGFloat = snapshot?.startingBlend ?? (isStarting ? 1.0 : 0.0)
                let sourceStart = max(0, sourceCount - barCount)
                let baseColor = AntigravityTheme.inkReading

                let drawSlotCount = (snapshot != nil && scrollFraction > 0.0005) ? (barCount + 1) : barCount
                let leftFadeWidth = max(slotStep * 3.5, 1.0)
                let rightFadeWidth = max(slotStep * 2.5, 1.0)
                let leftEdgeBound = startX - slotStep * 0.5
                let rightEdgeBound = startX + totalWidth + slotStep * 0.5

                context.clip(to: Path(CGRect(origin: .zero, size: size)))

                for slot in 0..<drawSlotCount {
                    // Right-to-left stagger emanating from the Mic/Stop anchor slot
                    let clampedLogical = CGFloat(min(slot, barCount - 1))
                    let distFromMic = CGFloat(barCount - 1) > 0
                        ? (CGFloat(barCount - 1) - clampedLogical) / CGFloat(barCount - 1)
                        : 0
                    let delay = distFromMic * 0.36
                    let localReveal = min(max((clampedReveal - delay) / (1.0 - delay), 0), 1)
                    guard localReveal > 0.01 else { continue }

                    let liveAmplitude: CGFloat
                    if isFlushing && snapshot == nil {
                        liveAmplitude = 0
                    } else if let snapshot {
                        if slot == barCount {
                            liveAmplitude = min(max(snapshot.liveLevel, 0), 1)
                        } else {
                            let sampleIdx = sourceStart + slot
                            liveAmplitude = min(max(CGFloat(snapshot.sample(atLogicalIndex: sampleIdx)), 0), 1)
                        }
                    } else {
                        let sampleIdx = sourceStart + slot
                        let raw = sampleIdx < samples.count ? CGFloat(samples[sampleIdx]) : 0
                        liveAmplitude = min(max(raw, 0), 1)
                    }

                    let baseAmplitude: CGFloat
                    if startingBlend > 0.001 {
                        let normPos = Double(clampedLogical) / Double(max(1, barCount - 1))
                        let wave = reduceMotion ? 0.5 : (0.5 + 0.5 * sin(phase - normPos * 5.2))
                        let shimmerAmp = CGFloat(0.05 + 0.14 * wave)
                        baseAmplitude = shimmerAmp * startingBlend + liveAmplitude * (1.0 - startingBlend)
                    } else {
                        baseAmplitude = liveAmplitude
                    }

                    // Active bars flatten smoothly toward baseline dots before dots gather away
                    let shapedAmplitude = baseAmplitude * pow(localReveal, 1.35)
                    let barHeight = max(
                        1.5,
                        (minDotHeight + shapedAmplitude * (maxBarHeight - minDotHeight)) * (0.35 + 0.65 * localReveal)
                    )
                    let driftX = (1.0 - localReveal) * 8.0
                    let x = startX + (CGFloat(slot) - scrollFraction) * slotStep + driftX
                    let centerX = x + barWidth * 0.5

                    let leftFade = min(max((centerX - leftEdgeBound) / leftFadeWidth, 0), 1)
                    let rightFade = min(max((rightEdgeBound - centerX) / rightFadeWidth, 0), 1)
                    let edgeFade = min(leftFade, rightFade)
                    guard edgeFade > 0.005 else { continue }

                    let y = midY - barHeight * 0.5
                    let rect = CGRect(x: x, y: y, width: barWidth, height: barHeight)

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
