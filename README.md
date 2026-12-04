<div align="center">

# Pocket AGY (`PocketAntigravity`)

**Native iOS, Apple Watch & Android Client for Google Antigravity Remote Control**

[![Platforms](https://img.shields.io/badge/Platforms-iOS%2018%2B%20%7C%20watchOS%2011%2B%20%7C%20Android%2010%E2%80%9316-5B8DEF?style=flat-square)](#2-supported-platforms)
[![Shared Core](https://img.shields.io/badge/Shared%20Core-KMP%20%2B%20Swift%206%20%2B%20Compose-7C6EE6?style=flat-square)](#5-architecture)
[![Protocol](https://img.shields.io/badge/Protocol-Connect--RPC%20%2B%20Cloud%20Relay-2E9679?style=flat-square)](#4-how-it-interacts-with-antigravity)
[![License: MIT](https://img.shields.io/badge/License-MIT-EBB365?style=flat-square)](LICENSE)

</div>

---

## 1. What Is This Project?

**Pocket AGY (`PocketAntigravity`)** is an open-source **native iOS, Apple Watch, and Android client** for **Google Antigravity**, enabling **one-tap pairing and real-time remote control** of your Antigravity Desktop and Cloud agent sessions straight from your phone or wrist. Built with native UI (Swift 6 SwiftUI/UIKit on iOS & watchOS and Kotlin Jetpack Compose Material 3 on Android) backed by a shared Kotlin Multiplatform (KMP) protocol & domain core, it speaks directly to Antigravity's `LanguageServerService` with zero web-bundle overhead.

---

## 2. Supported Platforms

| Platform / Layer | Support Range | Highlights |
| :--- | :--- | :--- |
| **iOS** ([`apps/ios/`](apps/ios/)) | **iOS 18.0+** (Swift 6 · Xcode 16+) | Floating Liquid Glass shell, Dynamic Island & Lock Screen Live Activities, Face ID approval gate, Share Extension (<30 MB), live Camera QR scanner, WebView Google Cloud Relay sign-in, native speech input, Frame-0 launch, and `WatchConnectivity` / Handoff bridge. |
| **Apple Watch** ([`apps/ios/Watch/`](apps/ios/Watch/)) | **watchOS 11.0+** (Swift 6 · SwiftUI) | Focused on **3 wrist jobs: glance status, approve, and dispatch voice tasks**. 8 OLED screens (`W01`–`W08`), Complications & Smart Stack, Action Button intents, Path A Watch-to-iPhone voice transcription, risk-tiered approvals, Double Tap primary actions, and wrist-detection unlock verification. |
| **Android** ([`apps/android/`](apps/android/)) | **Android 10–16** (`minSdk 29` / `targetSdk 36`, Jetpack Compose + Material 3) | Material 3 UI parity, Android 16 `NotificationCompat.ProgressStyle` Live Updates + Android 10–15 Foreground Service fallback, Jetpack Glance widget, `BiometricPrompt`, Tink + Keystore encryption, Material You Dynamic Color opt-in, native Share receiver, verified via Roborazzi visual QA & KVM Emulator E2E. |
| **KMP Shared Core** ([`shared/`](shared/)) | JVM · Android · iOS (`AntigravityShared.xcframework`) | Shared Connect-RPC 5-byte streaming, Binary-first Protobuf + adaptive JSON fallback, `SAPISIDHASH` Cloud Relay, `StateFlow` domain stores, durable outbox, capability negotiation, and forward-compatible resilient enums. |
| **Antigravity Hosts** | Desktop PC · Antigravity Cloud (`v1/...`) · LAN / Tailscale | Connects over Official Cloud Relay or Direct LAN/Tailscale TLS, automatically negotiating host capabilities across older and newer Desktop versions. |

---

## 3. Why I Built This

With the leap in **Gemini**'s reasoning and coding capabilities, Antigravity quickly became my daily driver for software engineering. I love using its **Remote Control** workflow to launch tasks, monitor progress, review implementation plans, and approve terminal commands away from my desk — yet Antigravity had **no official native mobile app** for iOS or Android. Wrapping a desktop web UI on a phone felt disconnected from native mobile ergonomics (Face ID / `BiometricPrompt` approvals, Dynamic Island & Android 16 Live Updates, offline resilience, and fluid gestures), so I built this native client from the ground up.

---

## 4. How It Interacts with Antigravity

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

## 5. Architecture

The codebase follows a **three-layer architecture** that keeps platform UI 100% native while sharing protocol, model, markdown, and domain orchestration logic across iOS and Android via **Kotlin Multiplatform (KMP)**:

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/architecture-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/images/architecture-light.svg">
    <img alt="Three-Layer Architecture: Application, Capability, and Core Layers" src="docs/images/architecture-light.svg" width="100%">
  </picture>
</p>

| Layer | Responsibility |
| :--- | :--- |
| **Application Layer** | Native UI, navigation, haptics, and OS extensions in `apps/ios/` (Swift 6 SwiftUI/UIKit, watchOS companion, WidgetKit & Share extensions) and `apps/android/` (Jetpack Compose Material 3, Android 16 Live Updates, Glance widget, Share intent receiver). |
| **Capability Layer** | Cross-platform `StateFlow` domain orchestration (`shared/core-domain/`), streaming Markdown rendering (`shared/core-markdown/`), offline durable outbox & local projection caching, biometric approval gates, and OS coordinators. |
| **Core Layer** | UI-free Connect-RPC networking, TLS pinning, Binary Protobuf & Cloud Relay engine (`shared/core-protocol/`), forward-compatible resilient models (`shared/core-model/`), SKIE XCFramework export (`shared/umbrella/`), and extension/watch-safe pure Swift data package (`apps/ios/Packages/AntigravityData/`). |

---

## 6. Build & Verification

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

## 7. License & Declarations

- **Open-Source License**: Released under the **[MIT License](LICENSE)**.
- **Original Work**: Copyright © 2026 PocketAntigravity Contributors. All client source code, architecture, protocol implementations, diagrams, and the original app icon ([`scripts/assets/ag-pocket-original-icon.svg`](scripts/assets/ag-pocket-original-icon.svg)) are original works containing zero proprietary Google graphic assets.
- **Unofficial Companion Disclaimer**: **Pocket AGY (`PocketAntigravity`)** is an independent, unofficial third-party client not affiliated with, endorsed by, or sponsored by **Google LLC**. *"Google"*, *"Gemini"*, *"Google Antigravity"*, and *"Antigravity"* are trademarks of **Google LLC**, referenced solely under nominative fair use (see [`NOTICE`](NOTICE)).
