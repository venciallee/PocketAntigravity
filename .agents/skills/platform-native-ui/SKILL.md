---
name: platform-native-ui
description: Guide PocketAntigravity UI, interaction, material, and motion development across iOS (iOS 26+ Liquid Glass, iOS 18–25 Standard Materials) and Android (Android 16+ Material 3 Expressive, Android 12–15 Material 3 / Material You, Android 10–11 Material 2) using version-adaptive design tokens, spring physics, and modular shared primitives.
---

# Platform-Native UI, Materials & Motion Skill

Use this skill whenever building or refactoring screens, drawers, sheets, dialogs, popovers, toolbars, or transitions in `apps/ios/` or `apps/android/`.

## 1. Core Principles

1. **System-Native First, Never Flat Custom Fakes**:
   - Adopt each OS version's native material, geometry, gesture physics, and presentation container instead of painting flat opaque rectangles with ad-hoc `easeOut` durations.
   - Respect accessibility invariants everywhere: `accessibilityReduceMotion` / Animator Duration Scale, `accessibilityReduceTransparency` / Contrast, Dynamic Type / Font Scale, and RTL layout direction.
2. **Physics Over Fixed Timers**:
   - Use interruptible spring physics for all spatial motion (drawers, sheets, push/pop, press feedback, expand/collapse, selection pills) and critically damped / fast effect curves only for opacity or color changes.
   - Never mix conditional view mounting (`if mounted` + `.transition(...)`) with manual `.offset(...)` on the same layer, never hardcode aggressive `Task.sleep` unmount timers that clip a settling spring, and always pass gesture release velocity (`initialVelocity`) into the settle spring.
3. **Version-Adaptive Abstraction & Extension Safety**:
   - Business screens (`apps/ios/App/**`, `apps/android/app/**`) must consume semantic surface, motion, and container primitives from `apps/ios/SharedUI/DesignSystem/` and `apps/android/core-ui/` instead of scattering `#available(...)`, `Build.VERSION.SDK_INT`, or raw `.spring(...)` / `tween(...)` literals.
   - Because `apps/ios/SharedUI/DesignSystem/` is also compiled into `AGPocketLiveActivity` and `AGPocketShare`, never call `UIApplication.shared` inside `SharedUI/DesignSystem/`. Keep `apps/ios/Packages/AntigravityData` pure Swift 6 with zero UIKit/SwiftUI imports.

## 2. OS Version Design Language Matrix

### iOS (Deployment Target: iOS 18.0+, Swift 6)

- **iOS 26+ (`Liquid Glass`)**:
  - **Materials**: Reserve Liquid Glass (`.glassEffect(.regular.interactive(), in:)` and `GlassEffectContainer`) strictly for the floating functional/navigation layer (floating tab bars, back buttons, top chrome, floating pills, drawers/popovers). Keep content-layer cards on standard solid/grouped surfaces so content remains legible.
  - **Sheets & Modals**: Omit solid `.presentationBackground(Color)` on partial-detent `.sheet` so iOS 26 automatically applies floating inset Liquid Glass at partial detents and transitions cleanly to an opaque surface at `.large`. Always use `.antigravityAdaptiveSheet(...)` on the presenter and `.antigravitySheetContentBackground(isPresentedAsNativeSheet:fallbackColor:)` inside the sheet.
  - **Scroll Edge & Depth**: Apply `.scrollEdgeEffectStyle(.soft, for: .top)` via `.antigravitySoftTopScrollEdge()` beneath floating Liquid Glass bars.
  - **Compile Gate**: Guard iOS 26 APIs with `#if compiler(>=6.2)` and `if #available(iOS 26.0, *)` so Xcode 16.x toolchains continue compiling cleanly.
- **iOS 18–25 (`Standard Materials & Fluid Spring HIG`)**:
  - **Materials**: Use `.ultraThinMaterial` / `.regularMaterial` with subtle hairline borders and adaptive light/dark elevation shadows for floating chrome, and solid semantic grouped cards (`surfaceCard`, `surfaceSheetGroup`) for content.
  - **Motion**: Use `AntigravityMotion` spring tokens with `AntigravityTactileButtonStyle` and `AntigravitySegmentedPill`.

### Android (minSdk 29 / Android 10, targetSdk & compileSdk 36 / Android 16)

- **Android 16+ / API 36+ (`Material 3 Expressive`)**:
  - **Motion Physics**: Drive spatial transitions (drawers, sheets, expanding cards, segmented pills) with M3 Expressive spatial springs via `AntigravityMotion.*(designProfile)` (lower damping with subtle, interruptible bounce) and color/alpha changes with fast non-overshooting effects.
  - **Shapes & Feedback**: Use rounded expressive corners (`designProfile.drawerCornerRadius`, `sheetCornerRadius`), tactile press scale (`Modifier.antigravityTactilePress(...)`), and predictive back gestures.
- **Android 12–15 / API 31–35 (`Material 3 / Material You`)**:
  - **Color & Surface**: Enable `dynamicDarkColorScheme` / `dynamicLightColorScheme` when user prefers Dynamic Color (`designProfile.supportsDynamicColor`), keeping locked semantic status colors (`statusRunning`, `statusWaiting`, `statusDone`, `statusError`).
  - **Motion**: Use standard near-critically damped springs resolved by `AntigravityMotion`.
- **Android 10–11 / API 29–30 (`Material 2 Fallback in M3 Theme`)**:
  - **Color & Surface**: Static semantic color scheme (`Obsidian`, `Nord`, `Everforest` Light/Dark) with crisp 1dp subtle hairline borders and conservative shadows (no dynamic wallpaper color or expensive RenderEffect blur).

## 3. Shared Modular Primitives (Use These First)

### iOS (`apps/ios/SharedUI/DesignSystem/`)

- **`AntigravityDesignProfile.swift`**:
  - `AntigravityIOSDesignLanguage` (`.ios26LiquidGlass`, `.ios18Standard`) and `AntigravityDesignProfile` (`.usesLiquidGlass`, `.usesNativeGlassSheetBackdrop`, `.drawerTrailingCornerRadius`, `.drawerBackgroundParallaxPt`).
  - Install `.antigravityDesignProfileAuto()` at the root container and read `@Environment(\.antigravityDesignProfile)`.
  - Semantic surface modifier: `.antigravitySurface(.floatingChrome | .sheetContainer | .contentCard | .elevatedControl | .selectionSlot, in: shape)`.
- **`AntigravityMotion.swift`**:
  - Spatial springs: `drawerOpen(reduceMotion:)`, `drawerClose(reduceMotion:)`, `drawerSettle(initialVelocity:reduceMotion:)`, `sheetSubpage(reduceMotion:)`, `selectionPill(reduceMotion:)`, `disclosure(reduceMotion:)`, `pressFeedback(reduceMotion:)`, `navigationPop(reduceMotion:)`.
  - Effect curves: `scrimFade(reduceMotion:)`, `stateTint(reduceMotion:)`, `contentCrossfade(reduceMotion:)`.
  - Extension-safe haptics: `AntigravityHaptics.selection()`, `.lightImpact()`, `.softImpact()`.
- **`AntigravityAdaptiveComponents.swift`**:
  - `.antigravityAdaptiveSheet(detents:cornerRadius:dragIndicator:fallbackBackground:)` and `.antigravitySheetContentBackground(isPresentedAsNativeSheet:fallbackColor:)`.
  - `AntigravityTactileButtonStyle(pressedScale:pressedOpacity:)` for tactile press rebound.
  - `AntigravitySegmentedPill` for `matchedGeometryEffect` sliding-pill segmented controls (Model effort, Orchestrator presets, Settings language).

### Android (`apps/android/core-ui/`)

- **`theme/AntigravityDesignProfile.kt`**:
  - `AndroidDesignLanguage` (`ANDROID_16_EXPRESSIVE`, `ANDROID_12_MATERIAL_YOU`, `ANDROID_10_LEGACY_FALLBACK`) and `AntigravityDesignProfile.forSdkInt()`.
  - Provided automatically by `AntigravityTheme` via `LocalAntigravityDesignProfile` / `MaterialTheme.antigravityDesignProfile`.
- **`motion/AntigravityMotion.kt`**:
  - Version-adaptive spring tokens: `drawerOpenSpring(profile)`, `drawerCloseSpring(profile)`, `drawerSettleSpring(profile)`, `selectionPillSpring(profile)`, `pressScaleSpring(profile)`, `routeTransition(profile)`.
  - Tactile press modifier: `Modifier.antigravityTactilePress(interactionSource, pressedScale)`.

## 4. Mandatory Component & Interaction Checklist

1. **Sidebar Drawer**: Single continuous progress `0...1` driven by velocity-preserving springs; no `.transition(.offset)` mixed with `.offset`; subtle background parallax + trailing corner radius/shadow; smooth close on scrim tap and navigation selection.
2. **Bottom Sheets (Model, Add Context, Search, Permissions, Display Options)**: Always present via `.antigravityAdaptiveSheet(...)` and `.antigravitySheetContentBackground(...)`; animate filter chips, checkmarks, disclosures, and sub-pages with `AntigravityMotion` + selection haptics.
3. **Search Experience**: Auto-focus cleanly on live presentation, animate clear button and filtered result changes smoothly.
4. **Settings & Secondary Pushed Screens**: Animate segmented controls, theme swatches, and radio cards with `AntigravitySegmentedPill` / `AntigravityMotion.selectionPill` + `AntigravityTactileButtonStyle`; preserve `AntigravityFloatingBackBar` + `antigravitySoftTopScrollEdge()` on iOS.
5. **Extending to Future OS Versions (e.g. iOS 27 / Android 17 / Material 4)**: Add a new enum case in `AntigravityIOSDesignLanguage` or `AndroidDesignLanguage`, map its capabilities in `AntigravityDesignProfile` and `AntigravityMotion` / `AntigravityAdaptiveSurfaceModifier`, and zero feature screens need structural rewrites.
