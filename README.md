<div align="center">

# Pocket AGY (`PocketAntigravity`)

**Native iOS, Apple Watch & Android Client for Google Antigravity Remote Control**

[![Screenshots](https://img.shields.io/badge/Screenshots-iOS%20%7C%20Android%20%7C%20Watch-5B8DEF?style=flat-square)](#2-screenshots--feature-showcase)
[![Platforms](https://img.shields.io/badge/Platforms-iOS%2018%2B%20%7C%20watchOS%2011%2B%20%7C%20Android%2010%E2%80%9316-5B8DEF?style=flat-square)](#3-supported-platforms)
[![Shared Core](https://img.shields.io/badge/Shared%20Core-KMP%20%2B%20Swift%206%20%2B%20Compose-7C6EE6?style=flat-square)](#6-architecture)
[![Protocol](https://img.shields.io/badge/Protocol-Connect--RPC%20%2B%20Cloud%20Relay-2E9679?style=flat-square)](#5-how-it-interacts-with-antigravity)
[![License: MIT](https://img.shields.io/badge/License-MIT-EBB365?style=flat-square)](LICENSE)

</div>

---

## 1. What Is This Project?

**Pocket AGY (`PocketAntigravity`)** is an open-source **native iOS, Apple Watch, and Android client** for **Google Antigravity**, enabling **one-tap pairing and real-time remote control** of your Antigravity Desktop and Cloud agent sessions straight from your phone or wrist. Built with native UI (Swift 6 SwiftUI/UIKit on iOS & watchOS and Kotlin Jetpack Compose Material 3 on Android) backed by a shared Kotlin Multiplatform (KMP) protocol & domain core, it speaks directly to Antigravity's `LanguageServerService` with zero web-bundle overhead.

---

## 2. Screenshots & Feature Showcase

<!-- VISUAL_SHOWCASE:START -->
All screenshots below are captured directly from the real simulators — **iOS** on Xcode iPhone 17 Pro Simulator (Swift 6), **Android** on Pixel 6 API 35 Emulator (Jetpack Compose Material 3), and **Apple Watch** on Xcode Apple Watch Series 11 (46mm) Simulator (watchOS) — and kept in sync via CI ([visual showcase workflow](.github/workflows/visual-showcase-release.yml)).

### iOS (Swift 6 · iPhone 17 Pro Simulator)

<table>
  <tr>
    <td align="center" width="25%"><img src="docs/images/screenshots/ios/ue01-agents-home.png" alt="iOS Agents Home" width="205"/><br/><sub><b>Agents Home</b><br/>Host switcher, approval banner &amp; composer</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/ios/ue07-chat-and-composer.png" alt="iOS Cascade Chat &amp; Face ID" width="205"/><br/><sub><b>Cascade Chat &amp; Face ID</b><br/>7-segment progress &amp; command approval</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/ios/ue13c-dynamic-island-expanded.png" alt="iOS Dynamic Island (Live)" width="205"/><br/><sub><b>Dynamic Island (Live)</b><br/>Real ActivityKit island on Home Screen</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/ios/ue12-turn-diff-review.png" alt="iOS Changed Files &amp; Diff" width="205"/><br/><sub><b>Changed Files &amp; Diff</b><br/>Unified diff &amp; tap-a-line agent comments</sub></td>
  </tr>
</table>

<details>
<summary><b>Browse all 30 iOS Simulator screens (Drawer, Automations, Composer, Models, Live Activity, Plugins &amp; Settings)</b></summary>
<table>
  <tr><td align="center"><img src="docs/images/screenshots/ios/ue00-welcome.png" alt="Welcome &amp; Get Started" width="190"/><br/><sub><b>Welcome &amp; Get Started</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue00b-connect-host.png" alt="Connect to Remote Host" width="190"/><br/><sub><b>Connect to Remote Host</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue01-agents-home.png" alt="Agents Home" width="190"/><br/><sub><b>Agents Home</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue01-agents-home-light.png" alt="Agents Home (Light)" width="190"/><br/><sub><b>Agents Home (Light)</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/ios/ue01b-sidebar-drawer.png" alt="Sidebar Drawer" width="190"/><br/><sub><b>Sidebar Drawer</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue01c-global-search.png" alt="Global Search" width="190"/><br/><sub><b>Global Search</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue02-display-options.png" alt="Display Options" width="190"/><br/><sub><b>Display Options</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue03-context-menu-pin.png" alt="Context Menu &amp; Swipe" width="190"/><br/><sub><b>Context Menu &amp; Swipe</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/ios/ue05-create-project.png" alt="New Project (Local/Cloud)" width="190"/><br/><sub><b>New Project (Local/Cloud)</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue06-automations.png" alt="Automations Hub" width="190"/><br/><sub><b>Automations Hub</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue06b-automation-detail.png" alt="Automation Detail" width="190"/><br/><sub><b>Automation Detail</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue06c-automation-edit.png" alt="Edit Schedule &amp; Prompt" width="190"/><br/><sub><b>Edit Schedule &amp; Prompt</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/ios/ue07-chat-and-composer.png" alt="Cascade Chat &amp; Biometric" width="190"/><br/><sub><b>Cascade Chat &amp; Biometric</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue07-chat-and-composer-light.png" alt="Cascade Chat (Light)" width="190"/><br/><sub><b>Cascade Chat (Light)</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue07b-permissions-preset.png" alt="Permissions Preset" width="190"/><br/><sub><b>Permissions Preset</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue07c-conversation-overview.png" alt="Conversation Overview" width="190"/><br/><sub><b>Conversation Overview</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/ios/ue08-add-context.png" alt="Add Context Menu" width="190"/><br/><sub><b>Add Context Menu</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue08b-slash-menu.png" alt="/ Actions &amp; Skills" width="190"/><br/><sub><b>/ Actions &amp; Skills</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue09-model-and-mode.png" alt="Model &amp; Thinking Effort" width="190"/><br/><sub><b>Model &amp; Thinking Effort</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue09b-model-usage.png" alt="Model Usage &amp; Quotas" width="190"/><br/><sub><b>Model Usage &amp; Quotas</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/ios/ue10-structured-question.png" alt="/plan Interview Card" width="190"/><br/><sub><b>/plan Interview Card</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue11-plan-review.png" alt="Implementation Plan" width="190"/><br/><sub><b>Implementation Plan</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue12-turn-diff-review.png" alt="Changed Files &amp; Diff" width="190"/><br/><sub><b>Changed Files &amp; Diff</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue12-turn-diff-review-light.png" alt="Changed Files &amp; Diff (Light)" width="190"/><br/><sub><b>Changed Files &amp; Diff (Light)</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/ios/ue13-live-activity-spec.png" alt="Live Activity / Live Updates" width="190"/><br/><sub><b>Live Activity / Live Updates</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue13b-dynamic-island-compact.png" alt="Dynamic Island (Live Compact)" width="190"/><br/><sub><b>Dynamic Island (Live Compact)</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue13c-dynamic-island-expanded.png" alt="Dynamic Island (Live Expanded)" width="190"/><br/><sub><b>Dynamic Island (Live Expanded)</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue14-rules-and-skills.png" alt="Rules, Skills &amp; Plugins" width="190"/><br/><sub><b>Rules, Skills &amp; Plugins</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/ios/ue15-settings.png" alt="Settings" width="190"/><br/><sub><b>Settings</b></sub></td><td align="center"><img src="docs/images/screenshots/ios/ue15-settings-light.png" alt="Settings (Light)" width="190"/><br/><sub><b>Settings (Light)</b></sub></td><td></td><td></td></tr>
</table>
</details>

### Android (Jetpack Compose Material 3 · Pixel 6 API 35 Emulator)

<table>
  <tr>
    <td align="center" width="25%"><img src="docs/images/screenshots/android/ue01-agents-home.png" alt="Android Agents Home" width="205"/><br/><sub><b>Agents Home</b><br/>Material 3 greeting &amp; composer</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/android/ue07-chat-and-composer.png" alt="Android Cascade Chat &amp; Biometric" width="205"/><br/><sub><b>Cascade Chat &amp; Biometric</b><br/>Progress bar &amp; BiometricPrompt gate</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/android/ue13b-live-update-notification.png" alt="Android Live Update (System Shade)" width="205"/><br/><sub><b>Live Update (System Shade)</b><br/>Real Android ProgressStyle notification</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/android/ue09-model-and-mode.png" alt="Android Model &amp; Thinking Effort" width="205"/><br/><sub><b>Model &amp; Thinking Effort</b><br/>Claude-style model sheet &amp; effort chips</sub></td>
  </tr>
</table>

<details>
<summary><b>Browse all 29 Android Emulator screens (Full Material 3 Parity + Light Mode)</b></summary>
<table>
  <tr><td align="center"><img src="docs/images/screenshots/android/ue00-welcome.png" alt="Welcome &amp; Get Started" width="190"/><br/><sub><b>Welcome &amp; Get Started</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue00b-connect-host.png" alt="Connect to Remote Host" width="190"/><br/><sub><b>Connect to Remote Host</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue01-agents-home.png" alt="Agents Home" width="190"/><br/><sub><b>Agents Home</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue01-agents-home-light.png" alt="Agents Home (Light)" width="190"/><br/><sub><b>Agents Home (Light)</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/android/ue01b-sidebar-drawer.png" alt="Sidebar Drawer" width="190"/><br/><sub><b>Sidebar Drawer</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue01c-global-search.png" alt="Global Search" width="190"/><br/><sub><b>Global Search</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue02-display-options.png" alt="Display Options" width="190"/><br/><sub><b>Display Options</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue03-context-menu-pin.png" alt="Context Menu &amp; Swipe" width="190"/><br/><sub><b>Context Menu &amp; Swipe</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/android/ue05-create-project.png" alt="New Project (Local/Cloud)" width="190"/><br/><sub><b>New Project (Local/Cloud)</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue06-automations.png" alt="Automations Hub" width="190"/><br/><sub><b>Automations Hub</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue06b-automation-detail.png" alt="Automation Detail" width="190"/><br/><sub><b>Automation Detail</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue06c-automation-edit.png" alt="Edit Schedule &amp; Prompt" width="190"/><br/><sub><b>Edit Schedule &amp; Prompt</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/android/ue07-chat-and-composer.png" alt="Cascade Chat &amp; Biometric" width="190"/><br/><sub><b>Cascade Chat &amp; Biometric</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue07-chat-and-composer-light.png" alt="Cascade Chat (Light)" width="190"/><br/><sub><b>Cascade Chat (Light)</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue07b-permissions-preset.png" alt="Permissions Preset" width="190"/><br/><sub><b>Permissions Preset</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue07c-conversation-overview.png" alt="Conversation Overview" width="190"/><br/><sub><b>Conversation Overview</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/android/ue08-add-context.png" alt="Add Context Menu" width="190"/><br/><sub><b>Add Context Menu</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue08b-slash-menu.png" alt="/ Actions &amp; Skills" width="190"/><br/><sub><b>/ Actions &amp; Skills</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue09-model-and-mode.png" alt="Model &amp; Thinking Effort" width="190"/><br/><sub><b>Model &amp; Thinking Effort</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue09b-model-usage.png" alt="Model Usage &amp; Quotas" width="190"/><br/><sub><b>Model Usage &amp; Quotas</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/android/ue10-structured-question.png" alt="/plan Interview Card" width="190"/><br/><sub><b>/plan Interview Card</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue11-plan-review.png" alt="Implementation Plan" width="190"/><br/><sub><b>Implementation Plan</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue12-turn-diff-review.png" alt="Changed Files &amp; Diff" width="190"/><br/><sub><b>Changed Files &amp; Diff</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue12-turn-diff-review-light.png" alt="Changed Files &amp; Diff (Light)" width="190"/><br/><sub><b>Changed Files &amp; Diff (Light)</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/android/ue13-live-activity-spec.png" alt="Live Activity / Live Updates" width="190"/><br/><sub><b>Live Activity / Live Updates</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue13b-live-update-notification.png" alt="Live Update (System Shade)" width="190"/><br/><sub><b>Live Update (System Shade)</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue14-rules-and-skills.png" alt="Rules, Skills &amp; Plugins" width="190"/><br/><sub><b>Rules, Skills &amp; Plugins</b></sub></td><td align="center"><img src="docs/images/screenshots/android/ue15-settings.png" alt="Settings" width="190"/><br/><sub><b>Settings</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/android/ue15-settings-light.png" alt="Settings (Light)" width="190"/><br/><sub><b>Settings (Light)</b></sub></td><td></td><td></td><td></td></tr>
</table>
</details>

### Apple Watch (watchOS 11+ · Series 11 46mm Simulator)

<table>
  <tr>
    <td align="center" width="25%"><img src="docs/images/screenshots/watch/w01-sessions.png" alt="Apple Watch W01 · Sessions" width="175"/><br/><sub><b>W01 · Sessions</b><br/>Glance status &amp; voice FAB</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/watch/w03-chat-stream.png" alt="Apple Watch W03 · Chat Stream" width="175"/><br/><sub><b>W03 · Chat Stream</b><br/>Progress, walkthrough &amp; voice</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/watch/w07-voice-input.png" alt="Apple Watch W07 · Voice Task" width="175"/><br/><sub><b>W07 · Voice Task</b><br/>Double Tap to send from wrist</sub></td>
    <td align="center" width="25%"><img src="docs/images/screenshots/watch/w08-approval-notification.png" alt="Apple Watch W08 · Approval Gate" width="175"/><br/><sub><b>W08 · Approval Gate</b><br/>Wrist-unlocked Allow / Deny</sub></td>
  </tr>
</table>

<details>
<summary><b>Browse all 8 Apple Watch Simulator screens (W01–W08)</b></summary>
<table>
  <tr><td align="center"><img src="docs/images/screenshots/watch/w01-sessions.png" alt="W01 · Sessions" width="170"/><br/><sub><b>W01 · Sessions</b></sub></td><td align="center"><img src="docs/images/screenshots/watch/w02-devices.png" alt="W02 · Online Devices" width="170"/><br/><sub><b>W02 · Online Devices</b></sub></td><td align="center"><img src="docs/images/screenshots/watch/w03-chat-stream.png" alt="W03 · Chat Stream" width="170"/><br/><sub><b>W03 · Chat Stream</b></sub></td><td align="center"><img src="docs/images/screenshots/watch/w04-artifact-summary.png" alt="W04 · Artifact Summary" width="170"/><br/><sub><b>W04 · Artifact Summary</b></sub></td></tr>
  <tr><td align="center"><img src="docs/images/screenshots/watch/w05-changed-files-compact.png" alt="W05 · Changes (Compact)" width="170"/><br/><sub><b>W05 · Changes (Compact)</b></sub></td><td align="center"><img src="docs/images/screenshots/watch/w06-changed-files-grouped.png" alt="W06 · Risk-Grouped &amp; Handoff" width="170"/><br/><sub><b>W06 · Risk-Grouped &amp; Handoff</b></sub></td><td align="center"><img src="docs/images/screenshots/watch/w07-voice-input.png" alt="W07 · Voice Input" width="170"/><br/><sub><b>W07 · Voice Input</b></sub></td><td align="center"><img src="docs/images/screenshots/watch/w08-approval-notification.png" alt="W08 · Command Approval" width="170"/><br/><sub><b>W08 · Command Approval</b></sub></td></tr>
</table>
</details>
<!-- VISUAL_SHOWCASE:END -->

---

## 3. Supported Platforms

| Platform | Requirements | Highlights |
| :--- | :--- | :--- |
| **iOS** ([`apps/ios/`](apps/ios/)) | iOS 18+ | Full remote control, Dynamic Island & Lock Screen Live Activities, Face ID approvals, QR pairing, voice input, and Share Extension. |
| **Apple Watch** ([`apps/ios/Watch/`](apps/ios/Watch/)) | watchOS 11+ | Glance at active agents, approve or deny commands from your wrist, and dispatch quick voice tasks. |
| **Android** ([`apps/android/`](apps/android/)) | Android 10–16 | Full Material 3 parity, Live Update notifications, Home Screen widget, biometric approvals, voice input, and Share receiver. |
| **Antigravity Hosts** | Desktop & Cloud | Connects to Antigravity Desktop and Cloud sessions via Official Cloud Relay or Direct LAN / Tailscale. |

---

## 4. Why I Built This

With the leap in **Gemini**'s reasoning and coding capabilities, Antigravity quickly became my daily driver for software engineering. I love using its **Remote Control** workflow to launch tasks, monitor progress, review implementation plans, and approve terminal commands away from my desk — yet Antigravity had **no official native mobile app** for iOS or Android. Wrapping a desktop web UI on a phone felt disconnected from native mobile ergonomics (Face ID / `BiometricPrompt` approvals, Dynamic Island & Android 16 Live Updates, offline resilience, and fluid gestures), so I built this native client from the ground up.

---

## 5. How It Interacts with Antigravity

Rather than embedding a mobile browser or loading the ~9 MB desktop web bundle, the client speaks Antigravity's native **Connect-RPC wire protocol** (`exa.language_server_pb.LanguageServerService`) directly over the **Official Cloud Relay** — working across Wi-Fi and 5G with zero desktop scripts or network configuration:

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/core-principle-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/images/core-principle-light.svg">
    <img alt="Core Principle: How Native iOS and Android Clients Interact with Antigravity PC" src="docs/images/core-principle-light.svg" width="100%">
  </picture>
</p>

1. **One-Tap Pairing & Cloud Relay Tunnel**: Scan the Desktop Remote Control QR (`https://antigravity.google.com/r/<instance-id>`), sign in once with your Google account (credentials stay strictly inside iOS Keychain / Android Keystore), dynamically discover the Relay API key (zero hardcoded keys), and tunnel unary/streaming `LanguageServerService` RPCs through `ApiService/ProxyCommand` and `ApiService/StreamProxyCommand`.
2. **Binary-First Adaptive Sync**: Streaming RPCs use 5-byte Connect framing (`[1B flags | 4B length | payload]`). Local PC trajectories default to compact Binary Protobuf (`application/proto`, ~65% smaller), with targeted JSON probes for unknown future fields and adaptive JSON fallback with runtime ceiling discovery for Cloud hosts.
3. **Biometric Approval Gate & Durable Outbox**: Waiting agent steps surface inline approval cards and Live Activity / Live Update actions gated by Face ID / `BiometricPrompt` / Watch wrist detection. Outgoing messages queue locally in a durable outbox for optimistic UI and automatic replay upon reconnection.

---

## 6. Architecture

The codebase follows a **three-layer architecture** that keeps platform UI 100% native while sharing protocol, model, markdown, and domain orchestration logic across iOS and Android via **Kotlin Multiplatform (KMP)**:

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/architecture-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/images/architecture-light.svg">
    <img alt="Three-Layer Architecture: Application, Capability, and Core Layers" src="docs/images/architecture-light.svg" width="100%">
  </picture>
</p>

| Layer | What It Does | Modules |
| :--- | :--- | :--- |
| **Application** | Native UI, navigation, widgets, Live Activities / Live Updates, and Share extensions. | [`apps/ios/`](apps/ios/), [`apps/android/`](apps/android/) |
| **Capability** | Shared session state, Markdown rendering, offline message queue, and biometric approval flows. | [`shared/core-domain/`](shared/core-domain/), [`shared/core-markdown/`](shared/core-markdown/) |
| **Core** | Direct Connect-RPC & Cloud Relay networking, Protobuf transport, and shared data models. | [`shared/core-protocol/`](shared/core-protocol/), [`shared/core-model/`](shared/core-model/) |

---

## 7. Build & Verification

### Prerequisites

- **iOS & Apple Watch**: macOS with Xcode 16+ (Swift 6, watchOS 11+ SDK) and [XcodeGen](https://github.com/yonaskolb/XcodeGen).
- **Android & KMP**: JDK 21 and Android SDK (`compileSdk 36`, `ANDROID_HOME` or `local.properties`).
- **Verification CLI**: Python 3.10+ (zero external server dependencies for mock RPC tests).

### iOS & Apple Watch (macOS)

`PocketAntigravity.xcodeproj` and `AntigravityShared.xcframework` are generated locally and excluded from Git. Machine-local signing is stored in gitignored `local.signing.xcconfig` so your Team ID persists across pulls and regenerations.

```bash
# Build/refresh KMP XCFramework, regenerate Xcode project, and open Xcode
bash scripts/sync-xcode.sh --open

# Persist your Apple Team ID once / install auto-sync git hooks
bash scripts/sync-xcode.sh --team YOUR_10_CHAR_TEAM_ID
bash scripts/sync-xcode.sh --install-hooks

# Build pure-Swift without JDK, or install onto a connected iPhone
bash scripts/sync-xcode.sh --swift-only --open
bash scripts/install-on-iphone.sh
```

### Android (Linux / macOS / Windows)

`settings.gradle.kts` automatically includes `:apps:android:*` whenever an Android SDK is detected (`ANDROID_HOME`, `ANDROID_SDK_ROOT`, or `local.properties`):

```bash
# Build debug APK, run Lint, capture Roborazzi screens & run JVM unit + Compose E2E tests
./gradlew :apps:android:app:assembleDebug :apps:android:app:lintDebug :apps:android:app:recordRoborazziDebug :apps:android:app:testDebugUnitTest --no-daemon

# Run Android Roborazzi + visual comparison via unified CLI
./scripts/verify.py --suite android --keep-artifacts

# Run instrumented E2E on a connected device or API 35 Emulator
./gradlew :apps:android:app:connectedDebugAndroidTest --no-daemon
```

### Unified Verification CLI

```bash
./scripts/verify.py             # Fast default gates: spec + doc-hygiene + rpc + v233 + compat (~7s)
./scripts/verify.py --auto      # Impact-scoped ESDD + fast gates
./scripts/verify.py --full      # All available gates on this host (ESDD, KMP, Swift, Android)
./scripts/verify.py --list      # Show suites & detected local toolchains
```

### Contributing

1. Fork the repo and branch cleanly off `main` (`feat/<topic>`, `fix/<topic>`, or `chore/<topic>`).
2. Follow the engineering, cross-platform parity, and documentation hygiene guidelines in [`AGENTS.md`](AGENTS.md).
3. Ensure zero hardcoded secrets/API keys and verify local gates pass before opening a Pull Request targeting `main`.

---

## 8. License & Declarations

- **Open-Source License**: Released under the **[MIT License](LICENSE)**.
- **Original Work**: Copyright © 2026 PocketAntigravity Contributors. All client source code, architecture, protocol implementations, diagrams, and the [original Pocket AGY app icon](scripts/assets/pocket-agy-original-icon.svg) are original works containing zero proprietary Google graphic assets.
- **Unofficial Companion Disclaimer**: **Pocket AGY (`PocketAntigravity`)** is an independent, unofficial third-party client not affiliated with, endorsed by, or sponsored by **Google LLC**. *"Google"*, *"Gemini"*, *"Google Antigravity"*, and *"Antigravity"* are trademarks of **Google LLC**, referenced solely under nominative fair use (see [`NOTICE`](NOTICE)).
