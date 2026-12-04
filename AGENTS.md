# PocketAntigravity Engineering & ESDD Guidelines

0. **Personal Open-Source Project — Zero Employer / Work Content Policy (Strict & Non-Negotiable)**:
   - **Strictly Personal Open-Source Project**: `PocketAntigravity` is an independent personal open-source project and is completely unrelated to any employer, company, or day-job work.
   - **Zero Work / Corporate Traces Anywhere**: NEVER introduce any employer or company names, corporate email addresses or domains, internal product/service/repository names, internal URLs/IPs/proxies/package registries, corporate Apple Developer Team IDs or enterprise signing identifiers, real work machine hostnames or hardware serial numbers, colleagues' names, `/Users/<corporate-user>/...` local filesystem paths, or excerpts/screenshots/logs from real work sessions — in **any** tracked file, production code, comment, unit/UI test, mock server, helper script, spec, documentation, screenshot, commit message, or PR description.
   - **Synthetic Placeholders Only**: Whenever writing tests, mocks, comments, or fixtures derived from real debugging sessions, scrub all real environment data and use clearly generic synthetic placeholders (e.g. `/Users/dev/...`, `ledger-svc`, `sample_app_ai`, `demo-agent`, `mac09x8y7z-golden-star`, `mbp01a2b3c-dark-ray`, `devstation-mac-mini`, `a1b2c3d4-0001-4000-8000-000000000001-v2`).
   - **Personal Git Identity Required**: Before creating any commit or pushing any branch, verify `git config user.name` and `git config user.email` resolve to the personal GitHub identity (`venciallee` / `3282495+venciallee@users.noreply.github.com`) via repository-local `git config --local`. Never commit or push with a corporate email address.

1. **Make Things Simple and Safe (Core Product & Technical Design Philosophy)**:
   - **Design Philosophy & Competitive Advantage**: **Make Things Simple and Safe** is the foundational product and technical design philosophy of `PocketAntigravity`. Every product experience and technical solution MUST be **sensible, simple, and safe** — this is one of our most important advantages over competing tools and takes precedence over feature bloat or unnecessary complexity.
   - **Product & UX Simplicity**: Favor clear, intuitive, minimal user flows with sensible defaults over cluttered settings, redundant screens, or avoidable cognitive load. Every UI element, control, and prompt must earn its place.
   - **Technical Simplicity**: Choose the simplest, cleanest, most idiomatic implementation that directly addresses the root cause — avoid over-engineering, speculative abstractions, fragile workarounds, or duplicated platform logic when a straightforward shared KMP or native design suffices.
   - **Safety by Default**: Protect credentials, tokens, user data, and remote host actions with strict least-privilege defaults, explicit user confirmation / biometric gating for risky or destructive actions, transparent error states (never silent failures), and predictable fallbacks.

2. **Architecture Boundaries (KMP Monorepo)**:
   - `shared/` (`core-model`, `core-protocol`, `core-markdown`, `core-domain`, `umbrella`) is the KMP shared core providing Ktor Connect-RPC & Cloud Relay networking, 5-byte framing, Binary Protobuf decoding, `StateFlow` stores, and SKIE-exported `AntigravityShared.xcframework`.
   - `apps/ios/Packages/AntigravityData` is a pure Swift 6 package shared by iOS, macOS tests, and `watchOS 11+`. It **never** imports `UIKit`, `WebKit`, `AVFoundation`, or `AntigravityShared` (keeping WidgetKit & Share extensions under the 30 MB ceiling).
   - `apps/ios/App/`, `apps/ios/Watch/`, `apps/ios/SharedUI/`, and `apps/ios/Extensions/` own native iOS & Apple Watch UI, SKIE bridge (`apps/ios/App/Bridge/`), Live Activities, and Share Extension. (`UE04` Project Detail is retired in favor of Sidebar project collapse/expand + long-press actions.)
   - `apps/android/` (`core-ui`, `core-platform`, `app`) owns the native Kotlin + Jetpack Compose Material 3 Android client consuming `shared/` directly.

3. **Cross-Platform Parity Policy (Mandatory for Every Feature & Bug Fix — iOS + Android + KMP)**:
   - **New Features Must Ship on Both Platforms Together**: Every product/UX requirement MUST be implemented on **both** iOS (`apps/ios/`) and Android (`apps/android/`) in the same task/PR, placing shared protocol, model, and state-machine logic in `shared/` first whenever possible. Only OS-exclusive hardware APIs may diverge, and both platforms must still deliver their native equivalent unless the user explicitly scopes a task to one OS.
   - **Bug Fixes Must Audit Both Platforms**: Whenever fixing a bug reported on iOS or Android, you **MUST** inspect the corresponding code path on the other mobile platform AND in `shared/` before finishing, fix both platforms in the same PR, and report the dual-platform audit conclusion in the final summary.

4. **ESDD (Executable Spec Driven Development) Verification**:
   - Executable UI/visual baselines are declared in machine-readable JSON IRs (`specs/esdd-ir.json`, `specs/android/esdd-android-ir.json`, `specs/watch/esdd-watch-ir.json`) paired with deterministic offline fixtures (`DebugSceneFactory.swift`, `EsddVerificationFixtures.kt`), routable via `pocketagy://verify/<case>` with `--ui-verify`.
   - **Unified Verification CLI (`scripts/verify.py`)**: Run `./scripts/verify.py` (fast gates: `spec` incl. doc hygiene, `rpc`, `v233`, `compat`), `./scripts/verify.py --auto` (impact-scoped ESDD + fast gates), or `./scripts/verify.py --full` (all available suites on host; `--json` for structured agent output; auto-restores `verification/output/`).
   - **Impact-Scoped E2E vs Mandatory Release Full E2E (`verification/e2e_impact_planner.py`)**:
     - **Normal PRs (Impact-Scoped)**: Only affected gates, Swift tests, modular XCUITest methods, Simulator screens, Android Gradle/Roborazzi/Emulator checks, and ESDD interactive cases execute; pure docs/script/Android/KMP-only PRs skip `macos-26` entirely. Global core files and unmapped Swift files conservatively escalate to `full`.
     - **Releases (Mandatory 100% Full E2E)**: Any release event, tag (`v*`, `release-*`), `release/*` branch, version bump (`MARKETING_VERSION` / `CURRENT_PROJECT_VERSION`), PR label (`release` / `full-e2e`), marker (`[release]` / `[full-e2e]` / `release:`), or `--release` MUST run 100% full E2E across ESDD, macOS Xcode/Simulator, Android Lint/Roborazzi/Emulator, and KMP.

5. **End-to-End Autonomous Delivery & Cross-Platform CI Verification (Mandatory for Code/Config Changes)**:
   - Remote Linux agent VMs do not have `swiftc`, `xcodebuild`, or the iOS Simulator (JDK 21 + Android SDK may be available for KMP JVM and Android Gradle unit tests). Pure docs changes are classified as `docs-meta` (`needs_macos=false`) and verify on demand only — no CI run is required for pure doc-only edits.
   - **Never stop at local-only edits for code/config/build changes.** Unless the user explicitly asks for a draft/no-merge workflow (e.g. "先别合" / "draft PR only"), every development task MUST automatically execute the complete closed-loop pipeline:
     1. **Sync & Branch**: Fetch latest `origin/main` and branch cleanly off `origin/main` (`fix/<topic>`, `feat/<topic>`, `chore/<topic>`). Never push directly to `main`.
     2. **Local Fast Verification**: Run `./scripts/verify.py` (plus `./gradlew :shared:core-model:jvmTest :shared:core-protocol:jvmTest :shared:core-domain:jvmTest :shared:umbrella:jvmTest --no-daemon` when `shared/**` changes and `./gradlew :apps:android:app:testDebugUnitTest :apps:android:app:lintDebug --no-daemon` when `apps/android/**` changes).
     3. **Auto Commit & Push**: Commit verified changes with a clear conventional commit message and push (`git push -u origin <branch>`).
     4. **Auto Open PR**: Open a Pull Request targeting `main` (`gh pr create -R venciallee/PocketAntigravity --base main --head <branch> ...`).
     5. **Watch CI Gates to Completion**: Monitor workflow runs with low-frequency polling (`gh run watch -i 45`) and verify all scheduled gates pass green across `macos-xcode-verify.yml`, `android-verify.yml`, `kmp-verify.yml`, and `cr-agent.yml`.
     6. **Automatic Failure Repair Loop**: If any CI gate fails or conflicts with `origin/main`, inspect failure logs (`gh run view <run-id> -R venciallee/PocketAntigravity --log-failed`), fix the root cause, push to the same PR branch, and re-run until 100% green.
     7. **Auto Merge into `main`**: Once all CI checks are `SUCCESS` and the PR is `MERGEABLE`, squash-merge (`gh pr merge <pr-number> -R venciallee/PocketAntigravity --squash --delete-branch`), fast-forward local `main`, and report the PR link, `main` SHA, and CI run link.

6. **PR Merge Conflict Auto-Detection & Resolution (Mandatory Before Handoff)**:
   - Verify zero merge conflicts both right after opening/updating a PR and right after CI completes via `gh pr view <pr-number> -R venciallee/PocketAntigravity --json mergeable,mergeStateStatus`.
   - If `CONFLICTING` / `DIRTY`, run `git fetch origin && git merge origin/main`, resolve conflicts cleanly, re-verify locally, push, wait for green CI, and confirm `MERGEABLE` before merging or handing off.

7. **Automated Bidirectional Compatibility Guardrails (Mandatory for Every Feature Iteration)**:
   - Enforced mechanically by `verification/verify_compat_guardrails.py` and `verification/verify-compat-matrix.py`:
     1. **Register every Connect-RPC method** in both `HostCapabilityRegistry.swift` and `HostCapabilityRegistry.kt`.
     2. **Resilient forward-compatible enums**: Every `String`-backed `Codable` enum in `apps/ios/Packages/AntigravityData/Sources/AntigravityData/Models/` MUST conform to `ResilientStringEnum` (or custom fallback `init(from:)`), and every `@Serializable` enum in `shared/core-model/` MUST use resilient serializers.
     3. **No silent `try?` / `runCatching` on live writes**: Use `performLiveCapabilityWrite(...)` or explicit rollback error handling for mutating RPC calls.
     4. **Keep Swift, KMP & Companion Bridge enum downgrades in sync** (`ProtocolCompatibilityEngine.downgradedEnumReplacement` ↔ `BRIDGE_ENUM_DOWNGRADES` in `scripts/mac-companion-bridge.py`).

8. **Advisory Runtime & Cross-Boundary Hygiene (Non-Blocking / Warning-Only)**:
   - Run `python3 verification/verify_advisory_hygiene.py` (invoked during `./scripts/verify.py` and CI Gate 0):
     1. **KMP/SKIE `@Throws(Throwable::class)` & `CoroutineExceptionHandler`**: Public `suspend fun`s exposed from `shared/` must carry `@Throws(Throwable::class)`; background `CoroutineScope`s must attach a `CoroutineExceptionHandler` and guard `scope.launch` with `try/catch` (rethrowing `CancellationException`).
     2. **KMP-First Cloud Relay Parity & Never Swallow `401/403`**: Keep cookie isolation (`HTTPShouldSetCookies = false`, `HTTPCookieStorage = null` on Darwin; `CookieJar.NO_COOKIES` on OkHttp) in sync across KMP, iOS, and Android, and never swallow `Unauthorized` into an empty list.
     3. **Frame 0 Zero-Blocking Launch Baseline**: Keep `UILaunchScreen.UIColorName: LaunchBackground` and `ENABLE_DEBUG_DYLIB: NO` in `project.yml` (and dark `#090A0D` `windowBackground` on Android); never do synchronous Keychain/Keystore XPC or disk I/O on main thread during startup.
     4. **ESDD vs Live UI Parity**: Avoid unconditional `if !store.isVerificationMode {` layout strips in composer views, and gate deferred features like `/btw` behind a single feature flag across both iOS and Android.

9. **Documentation Hygiene & Anti-Bloat Policy (Enforced Before PR Merge)**:
   - Mechanically and semantically enforced on every PR by `.github/workflows/doc-hygiene.yml` (`verification/verify_doc_hygiene.py` deterministic gate + `scripts/ai_doc_review.py` AI semantic check via GitHub Models / Gemini / OpenAI), plus `cr-agent.yml` (`.github/cr-rules/doc-hygiene.md`) and `./scripts/verify.py`:
     1. **No stale docs or broken links**: Any local file link or repo-relative path referenced in tracked `.md` files must exist on disk; remove or update stale docs immediately when refactoring or deleting files.
     2. **No code-mirroring docs or redundant technical plans**: Do NOT add PRDs, technical design docs, architecture/API listings, test plans, conflict audits, or per-feature delta markdown under `specs/**/*.md` or `docs/upstream-snapshots/**/*.md` when the source code, tests, or PR description already serve as the source of truth. Put PR-scoped design rationale and triage in the **PR description or Issue**, not committed `.md` files. (`specs/` holds machine-readable `esdd*-ir.json` & visual reference assets only.)
     3. **No directory trees or file inventories**: Do NOT add ASCII/Unicode directory trees (`├──`, `└──`), nested subdirectory `README.md` files, or file/class directory-map tables to documentation.
     4. **Keep docs minimal**: Only maintain enduring human/agent entrypoints (`README.md`, `AGENTS.md`, legal/policy docs like `PRIVACY.md`, operational release runbooks that cannot be read from code, and executable CR rulebooks under `.github/cr-rules/`).
