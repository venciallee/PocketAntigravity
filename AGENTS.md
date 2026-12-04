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
   - **Module Boundaries**: `shared/` is the KMP core (protocol, models, markdown, domain stores, SKIE XCFramework); `apps/ios/` (iOS, Watch, Extensions) and `apps/android/` (Compose M3) consume `shared/`.
   - **Extension Memory Boundary**: `apps/ios/Packages/AntigravityData` is pure Swift 6 and **never** imports `UIKit`, `WebKit`, `AVFoundation`, or `AntigravityShared` (keeps WidgetKit & Share extensions under 30 MB).
   - **Dual-Platform Features**: Ship every product/UX feature on **both** iOS and Android in the same PR (shared logic in `shared/` first) unless explicitly scoped to one OS.
   - **Dual-Platform Bug Audit**: Whenever fixing a bug on iOS or Android, inspect the corresponding path on the other platform and in `shared/`, fix all affected platforms in the same PR, and report the dual-platform audit conclusion.

3. **Delivery & Verification**:
   - **Pure Docs (`README.md`, `AGENTS.md`, `docs/**`)**: Classified as `docs-meta` (`needs_macos=false`); verify on demand only — no CI run required.
   - **Code / Config Changes (Full Autonomous Loop)**: Unless the user asks for a draft/no-merge workflow, always complete the full pipeline:
     1. Fetch and branch off `origin/main` (never push directly to `main`).
     2. Run local fast checks: `./scripts/verify.py` (or `--auto` / `--full`; `--release` for mandatory 100% full E2E on releases), plus `./gradlew :shared:core-model:jvmTest :shared:core-protocol:jvmTest :shared:core-domain:jvmTest :shared:umbrella:jvmTest --no-daemon` when `shared/` changes and `./gradlew :apps:android:app:testDebugUnitTest :apps:android:app:lintDebug --no-daemon` when `apps/android/` changes.
     3. Commit, push, and open a PR targeting `main` (`gh pr create -R venciallee/PocketAntigravity`).
     4. Watch scheduled CI workflows (`gh run watch -i 45`); auto-fix any CI failure or merge conflict with `origin/main` (re-verify `mergeable == "MERGEABLE"` both after opening and after CI passes).
     5. Once all checks pass and the PR is conflict-free, squash-merge (`gh pr merge <pr> -R venciallee/PocketAntigravity --squash --delete-branch`), fast-forward local `main`, and report the PR link, `main` SHA, and CI run link.

4. **Hard Guardrails (Compatibility, Runtime & Docs)**:
   - **Bidirectional Compat**: Register every new Connect-RPC method in `HostCapabilityRegistry` (Swift + KMP), make all String/serializable enums forward-compatible (`ResilientStringEnum` / resilient KMP serializers), keep enum downgrades in sync with `scripts/mac-companion-bridge.py`, and never hide live mutating RPC failures behind silent `try?` / `runCatching` (use explicit rollback handling).
   - **KMP/SKIE & Runtime Safety**: Annotate every exported `shared/` `suspend fun` with `@Throws(Throwable::class)`; attach a `CoroutineExceptionHandler` to background scopes and guard `scope.launch` with `try/catch` (rethrowing `CancellationException`).
   - **Networking & Launch Baseline**: Keep Cloud Relay cookie isolation (`HTTPShouldSetCookies = false` on Darwin; `CookieJar.NO_COOKIES` on OkHttp) in sync, never swallow `401`/`403` into empty state, and keep Frame 0 zero-blocking (no main-thread Keychain/Keystore XPC or disk I/O on startup).
   - **ESDD & Live UI Parity**: Keep offline ESDD fixtures (`pocketagy://verify/<case>`) accurate, avoid hiding persistent live composer UI behind `if !store.isVerificationMode`, and gate deferred features behind a single cross-platform feature flag.
   - **Minimal Docs**: Maintain only enduring entrypoints (`README.md`, `AGENTS.md`, `PRIVACY.md`, operational release runbooks, `.github/cr-rules/`). No broken links, no directory trees (`├──`/`└──`) or nested subdirectory READMEs, and no code-mirroring PRDs/tech-design/test-plan markdown (put PR design notes in the PR description; `specs/` holds machine-readable JSON IR & visual assets only). Enforced before PR merge by `.github/workflows/doc-hygiene.yml` (`verification/verify_doc_hygiene.py` + `scripts/ai_doc_review.py`).
