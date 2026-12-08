---
name: ci-preflight
description: Pre-push, UI-test, concurrency, and merge discipline for PocketIon PRs to eliminate avoidable CI failures, flaky async tests, and broken-main cascades. Activate before committing, pushing, opening, or merging any PR in this repository.
---

# CI Preflight & Flake-Free Delivery Skill

Use this skill before committing, pushing, or merging any PR in PocketIon so preventable compile errors, stale UI assertions, async races, and branch collisions never reach CI or poison `main`.

## 1. Local Verification & Missing-Toolchain Static Audit

1. Run every fast gate available on the current host before pushing:
   - `python3 verification/esdd_inspector.py`
   - `python3 verification/verify_ui_perf_guardrails.py`
   - `python3 verification/verify_doc_hygiene.py --auto-diff`
   - `swift test --package-path apps/ios/Packages/AntigravityData` when `AntigravityData` changes, and `./gradlew` debug/JVM tests when a JDK is present.
2. **When a toolchain is missing locally** (for example, no JDK on a macOS host): never push blindly. Manually audit every edited/added Kotlin or Swift test and source hunk for:
   - Cross-module visibility (`internal` members in `shared/` are invisible to `apps/android/app` tests — expose `public` intentionally or test inside `shared/`).
   - Coroutine contexts (`suspend fun` calls inside `finally` or JUnit blocks must run inside `runBlocking` / `runTest`).
   - Exact imports, parameter types (`Double` vs `Int`), and non-deprecated signatures.

## 2. UI & Test Selector Synchronization

1. Before editing any visible copy, `testTag`, `accessibilityIdentifier`, or replacing a `Text` view with a custom `Canvas`/vector graphic, grep existing tests (`apps/android/app/src/test/` and `apps/ios/`) for every affected label or selector.
2. In Jetpack Compose, custom wordmarks or icons that replace text must use `clearAndSetSemantics { text = AnnotatedString("...") }` instead of `semantics(mergeDescendants = true) { contentDescription = "..." }` so both TalkBack and `onNodeWithText(...)` see one exact label.
3. Update matching tests in the same commit; never leave assertion sync for a follow-up CI round.

## 3. Concurrency Ordering & Flake-Free Async Tests

1. **Serialize keyed async writes**: Whenever multiple paths persist the same key (e.g., immediate stream frames, debounced writes, and background flushes for the same `cascadeId`), funnel them through a single per-key serialized queue with a monotonic generation check so lower-priority background tasks can never overtake and overwrite newer state.
2. **Protect shared test state**: Guard mutable request recorders or fake state accessed from concurrent coroutines/tasks with `Mutex` (Kotlin) or an `actor` (Swift).
3. **Avoid brittle sleeps**: In async tests, `await` an explicit completion handle or bounded condition poll rather than gambling on fixed short `Task.sleep` / `delay` windows that fail under loaded CI runners.

## 4. Worktree, PR & Merge Discipline

1. Develop each task in its own isolated temporary `git worktree` branched from `origin/main` (one active agent per branch — never push concurrently to another session's PR branch).
2. Double-check `gh pr create` titles and bodies for stray shell quotes or trailing operators before executing.
3. **Never merge red**: Re-verify every required Android, iOS, KMP, security, and doc-hygiene CI check is `SUCCESS` and `mergeable == "MERGEABLE"` before squash-merging; a single red merge into `main` cascades failures across every open PR.
