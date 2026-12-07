---
name: ios-perf-profiling
description: Diagnose and fix iOS SwiftUI and UIKit UI stutters, scrolling jank, animation hitches, main-thread hangs, and high CPU usage using real-device Instruments profiling (Time Profiler and SwiftUI tracks) before editing code.
---

# iOS Perf Profiling

Evidence-first workflow for diagnosing iOS UI stutters with real-device Instruments traces instead of speculative edits.

## 1. Capture a Real-Device Release Profile First

Debug builds disable Swift optimizations and distort SwiftUI/KMP timings. Always profile a Release/Profile build on a physical iPhone before changing code:

1. Select the connected iPhone in Xcode and press `Cmd+I` (`Product -> Profile`).
2. Choose **Animation Hitches** or **SwiftUI** (ensure both **Time Profiler** and **SwiftUI** tracks are active).
3. Record 5 to 20 seconds while reproducing the exact stutter, then stop immediately.

When `xctrace` is unavailable inside the agent sandbox, collect either:

- **Screenshots**:
  - **Time Profiler**: open **Call Tree**, enable **Separate by Thread**, **Hide System Libraries**, and **Invert Call Tree**, then expand **Main Thread** (top 15 rows).
  - **SwiftUI**: capture **Summary: Long Updates** (`Long View Body Updates`, `Long Representable Updates`, `Other Long Updates`).
- **XML export from local Terminal**:
  ```bash
  XCTRACE=$(ls -d /Applications/Xcode*.app/Contents/Developer/usr/bin/xctrace 2>/dev/null | head -n 1)
  "$XCTRACE" export --input /tmp/stutter.trace --xpath '//table[@schema="time-profile"]' > /tmp/stutter_cpu.xml
  ```

## 2. Triage Time Profiler and SwiftUI Together

1. **Time Profiler (`Main Thread`)**: Check the split between `main` (RunLoop) and `completeTaskWithClosure` (`libswift_Concurrency.dylib`). Heavy `completeTaskWithClosure` weight on Main Thread means `@MainActor` async `Task` continuations (stream decoding, JSON parsing, collection merges, or persistence) are saturating the main thread.
2. **SwiftUI (`Summary: Long Updates`)**: Sort by `Max Duration` (frame budget is 16.6ms at 60Hz, 8.3ms at 120Hz) and `Count`. Separate slow `View.body` recomputations from high-count `Long Representable Updates` and `_DelayedPreferenceView` cascades.

## 3. Fix Confirmed Patterns (and Immediate Siblings)

1. **Offload `@MainActor` stream loops and decoding**: Inside a `@MainActor` type, plain `Task { for try await ... }` inherits `@MainActor`. Move stream consumption, decoding, and heavy merges into `Task.detached(priority: .utility)` and hop back via `await MainActor.run` only to apply a lightweight batch.
2. **Eliminate per-element `@Observable` mutations and no-op writes**: Mutating `self.items[idx]` inside a loop fires `@Observable` invalidations per element. Mutate a local copy with O(1) dictionary indexing, recompute derived projections only when changed, and guard every store write with `if working != items { items = working }`.
3. **Debounce persistence and defer transition side effects**: Coalesce disk persistence behind a 300-400ms debounce instead of writing per push frame. Defer drawer/sheet open side effects past the spring settle (~450ms), re-check visibility, and relax refresh intervals when push streams are healthy.
4. **Short-circuit `UIViewRepresentable` updates**: Conform representable wrappers to `Equatable`, apply `.equatable()` at call sites, and cache attributed-string/layout work outside `body`.
5. **Audit siblings**: Grep the store for sibling `for try await` / `for await` loops and unconditional array writes so the same class of stutter does not immediately resurface.

## 4. Verify and Re-Profile

1. Run local build, tests, and `python3 verification/verify_ui_perf_guardrails.py`.
2. Re-record the same 10-second scenario on device with `Cmd+I` to verify the targeted hotspot dropped before chasing secondary items.
