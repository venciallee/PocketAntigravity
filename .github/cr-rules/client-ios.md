# Client Code Review Rules — iOS / Swift 6 / UIKit / Extensions

You are reviewing Swift 6 / iOS 18 client changes. Report ONLY concrete, reachable defects introduced by this PR.

## Mandatory Defect Checks

### `CLI-IOS-001` — Swift 6 Concurrency, Actor Reentrancy & Sendable Integrity (`P0`/`P1`)
- Flag `@unchecked Sendable` or `nonisolated(unsafe)` guarding mutable state without a lock (`OSAllocatedUnfairLock`, `NSLock`, or serial queue).
- Flag actor methods that mutate state before and after an `await` suspension point where reentrancy can overwrite newer state or duplicate side effects.
- Flag `Task.detached` capturing mutable UI/store references without isolation boundaries.

### `CLI-IOS-002` — Main-Thread Safety & UI Blocking (`P0`/`P1`)
- Flag UIKit / SwiftUI state updates invoked off `@MainActor`.
- Flag synchronous disk I/O, large JSON/Protobuf parsing, `DispatchSemaphore.wait()`, or blocking locks on `@MainActor`.

### `CLI-IOS-003` — Retain Cycles & Lifecycle Leaks (`P1`)
- Flag escaping closures, `Timer`, `NotificationCenter`, Combine `AnyCancellable`, or long-lived `Task` / `AsyncStream` loops strongly capturing `self` (ViewController, Coordinator, ViewModel, or Store) without `[weak self]` or cancellation on teardown (`deinit` / `viewDidDisappear`).

### `CLI-IOS-004` — Production Crash Hazards (`P0`/`P1`)
- Exclude unit/UI test targets (`Tests/`, `tests/ios-ui/`).
- Flag force unwraps (`!`), `try!`, `as!`, unchecked array subscripting, or reachable `fatalError()` on network, user, deeplink, or persisted data.

### `CLI-IOS-005` — App Extension Memory & Sandbox Limits (`P0`)
- Under `apps/ios/Extensions/` (`LiveActivity`, `Share`) and `apps/ios/SharedUI/LiveActivity/`:
  - Flag un-downsampled image decoding, unbounded cache/history loading, or heavy allocations risking the 30 MB iOS extension memory ceiling.
  - Flag APIs unavailable in extensions (`UIApplication.shared`, background network assumptions without background session).

### `CLI-IOS-006` — Bidirectional Protocol & Storage Compatibility (`P1`)
- New `String`-backed `Codable` enums in `apps/ios/Packages/AntigravityData/Sources/AntigravityData/Models/` must conform to `ResilientStringEnum` or implement a resilient `init(from:)` fallback.
- New Connect-RPC methods in `Protocol/` must exist in `specs/upstream-rpc-catalog.json` for their target service (`LanguageServerService` vs `JetskiRemoteAgentProxyService`) and be registered in `HostCapabilityRegistry.swift` (mirroring `HostCapabilityRegistry.kt`).
- Local persistence / projection schema changes must handle older on-disk files gracefully without crashing or wiping state.

### `CLI-IOS-007` — Silent `try?` Swallowing Live Write RPCs (`P1`)
- Under `apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/`, flag `try? await` on mutating RPC calls that silently leave optimistic local state diverged from the host; require `performLiveCapabilityWrite(...)` or explicit rollback error handling.

### `CLI-IOS-008` — Modal Presentation / Root-Teardown Races & Accessibility (`P1`/`P2`)
- (`P1`) Flag `.sheet` / `.fullScreenCover` / `.popover` callbacks that synchronously mutate external state (e.g., auth/pairing flags) causing an ancestor `if`/`else` root switch or `NavigationStack` teardown before `onDismiss` completes — this can orphan a UIKit `UITransitionView` touch-blocking layer.
- (`P1`) Flag multiple sibling `.sheet(isPresented:)` modifiers chained on the same view (use a single `.sheet(item:onDismiss:)` enum) or dismissing one modal and immediately presenting another without awaiting `onDismiss`.
- (`P2`) Flag interactive controls missing `accessibilityLabel` or fixed-height text containers that clip under Dynamic Type.

### `CLI-IOS-009` — UI Frame-Budget & Hot-Path Allocations (`P1`/`P2`)
- (`P1`) Flag synchronous Base64/`UIImage(data:)` decoding, `NSRegularExpression` compilation, or full-array sorting/filtering inside SwiftUI `body` or per-row builders on scrolling/streaming views without caching or off-main preparation.
- (`P1`) Flag animated dynamic `.blur(radius:)` or dynamic `.shadow(color:)` opacity changes on dragged/scrolling surfaces (prefer constant-layer opacity fading or draw-phase transforms) and high-frequency `TimelineView` loops lacking `accessibilityReduceMotion` guards.

## Do-Not-Report List (Strict Noise Suppression)
Do NOT report:
- Style, formatting, naming preferences, or comment nitpicks without a defect.
- Pre-existing issues in untouched code merely moved or re-indented by this PR.
- Speculative "future breakage" without a concrete caller/input/failure path.
- Missing tests alone, unless a high-risk defect path is demonstrably broken.
- Micro-optimizations without demonstrated hot-path cost.
- Diff summaries, praise, or restating compiler/linter errors already caught by CI.
