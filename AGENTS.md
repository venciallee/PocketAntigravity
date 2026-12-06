# PocketAntigravity Engineering Guidelines

0. **Make Things Simple and Safe (Core Product & Technical Design Philosophy)**:
   - **Design Philosophy & Competitive Advantage**: **Make Things Simple and Safe** is the foundational product and technical design philosophy of `PocketAntigravity`. Every product experience and technical solution MUST be **sensible, simple, and safe** — this is one of our most important advantages over competing tools and takes precedence over feature bloat or unnecessary complexity.
   - **Product & UX Simplicity**: Favor clear, intuitive, minimal user flows with sensible defaults over cluttered settings, redundant screens, or avoidable cognitive load. Every UI element, control, and prompt must earn its place.
   - **Technical Simplicity**: Choose the simplest, cleanest, most idiomatic implementation that directly addresses the root cause — avoid over-engineering, speculative abstractions, fragile workarounds, or duplicated platform logic when a straightforward shared KMP or native design suffices.
   - **Safety by Default**: Protect credentials, tokens, user data, and remote host actions with strict least-privilege defaults, explicit user confirmation / biometric gating for risky or destructive actions, transparent error states (never silent failures), and predictable fallbacks.

1. **Personal Open-Source Policy (Strict & Non-Negotiable)**:
   - **Zero Corporate / Work Traces**: `PocketAntigravity` is an independent personal open-source project. NEVER introduce employer/company names, corporate emails/domains, internal services/URLs/proxies/registries, corporate Apple Team IDs, real work hostnames/paths (`/Users/<corporate-user>/...`), colleagues' names, or real work session data anywhere in code, tests, specs, screenshots, commits, or PRs. Use clearly generic synthetic placeholders only (e.g. `/Users/dev/...`, `demo-agent`, `sample-svc`).
   - **Personal Git Identity**: Before committing or pushing, verify `git config user.name` and `git config user.email` resolve to the contributor's own personal GitHub identity (e.g. `<id>+<username>@users.noreply.github.com` via `git config --local` or `~/.gitconfig` `includeIf`). Never commit or push with an employer or corporate email.

2. **Architecture Boundaries & Cross-Platform Parity**:
   - **Extension Memory Boundary**: `apps/ios/Packages/AntigravityData` is pure Swift 6 and **never** imports `UIKit`, `WebKit`, `AVFoundation`, or `AntigravityShared` (keeps WidgetKit & Share extensions under the 30 MB iOS memory limit); `apps/ios/SharedUI/DesignSystem/` is compiled into extensions and must never call `UIApplication.shared`.
   - **Dual-Platform Features**: Ship every product/UX feature on **both** iOS and Android in the same PR (shared logic in `shared/` first) unless explicitly scoped to one OS.
   - **Dual-Platform Bug Audit**: Whenever fixing a bug on iOS or Android, inspect the corresponding path on the other platform and in `shared/`, fix all affected platforms in the same PR, and report the dual-platform audit conclusion.

3. **Delivery & Verification**:
   - **Pure Docs (`README.md`, `AGENTS.md`, `docs/**`, `.agents/skills/**`)**: Classified as `docs-meta` (`needs_macos=false`); skips macOS/Android build runners, while still passing the fast Ubuntu `doc-hygiene` CI gate.
   - **PR Fast Lane & Adaptive Batch E2E**: Routine PRs run fast compile, unit/JVM-Compose, and static gates only (`swift test` + `xcodebuild` build-only on iOS; Debug/Lint/JVM tests on Android; KMP JVM tests on Linux) — do not attach `full-e2e` or run local full simulators on routine PRs; heavy cross-platform E2E is batched on `main` by `.github/workflows/batch-e2e.yml` based on unverified MR volume and age.
   - **Optional Batch Branching**: When the user runs multiple related fixes concurrently and requests batching, integrate them into a shared `batch/*` branch first and open one consolidated PR to `main` to minimize rebase churn.
   - **Pre-Release Hard Gate**: Before cutting any release (`release/**`, `v*` tag, or GitHub Release), run `python3 scripts/audit-release-e2e-gaps.py` against the previous release tag to confirm and add any missing E2E tests for new MRs, then ensure 100% full E2E (`batch-e2e.yml` / `--release`) is green on the release commit SHA before publishing.
   - **Code / Config Changes (Full Autonomous Loop)**: Unless the user asks for a draft/no-merge workflow, always complete the full pipeline:
     1. Fetch and branch off `origin/main` (never push directly to `main`).
     2. Run local fast checks: `./scripts/verify.py`, plus `./gradlew :shared:core-model:jvmTest :shared:core-protocol:jvmTest :shared:core-markdown:jvmTest :shared:core-domain:jvmTest :shared:umbrella:jvmTest --no-daemon` when `shared/` changes and `./gradlew :apps:android:app:testDebugUnitTest :apps:android:app:lintDebug --no-daemon` when `apps/android/` changes.
     3. Commit, push, and open a PR targeting `main` (`gh pr create -R venciallee/PocketAntigravity`).
     4. Watch PR CI workflows (`gh run watch -i 45`); auto-fix any CI failure or merge conflict with `origin/main` (re-verify `mergeable == "MERGEABLE"` both after opening and after CI passes).
     5. Once all checks pass and the PR is conflict-free, squash-merge (`gh pr merge <pr> -R venciallee/PocketAntigravity --squash --delete-branch`), fast-forward local `main`, and report the PR link, `main` SHA, and CI run link.

4. **Hard Guardrails (Compatibility, Runtime & Docs)**:
   - **Bidirectional Compat & Upstream RPCs**: Follow `.agents/skills/upstream-rpc-verification/SKILL.md` for any RPC/protocol change (never guess RPC names; keep Swift ↔ KMP ↔ Companion Bridge parity and resilient enums; never silently swallow live write RPC errors).
   - **KMP/SKIE & Runtime Safety**: Annotate every exported `shared/` `suspend fun` with `@Throws(Throwable::class)` (uncaught Kotlin exceptions terminate the iOS process); attach a `CoroutineExceptionHandler` to background scopes and rethrow `CancellationException`.
   - **Networking & Launch Baseline**: Keep Cloud Relay cookie isolation disabled on both Darwin and OkHttp, never swallow `401`/`403` into empty state, and keep Frame 0 zero-blocking (no main-thread Keychain/Keystore XPC or disk I/O on startup).
   - **ESDD & Live UI Parity**: Keep offline ESDD fixtures (`pocketagy://verify/<case>`) accurate, never hide persistent live composer UI behind verification-mode checks, and gate deferred features behind a single cross-platform feature flag.
   - **Minimal Docs & Periodic Pruning**: Follow `.agents/skills/doc-audit/SKILL.md` — never document code structures/APIs readable directly from the repo (put PR design notes in PR descriptions/Issues; `specs/` holds JSON IR & visual assets only). Enforced across PRs, commits, releases, and weekly scheduled reviews by `.github/workflows/doc-hygiene.yml`.
