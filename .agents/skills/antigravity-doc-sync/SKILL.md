---
name: antigravity-doc-sync
description: Analyze Google Antigravity official documentation/changelog updates, triage Tier 1/Tier 2/Tier 3 mobile gaps in the PR/Issue body (without committing redundant specs/deltas markdown), implement KMP + iOS + Android updates, and pass all CI gates.
---

# Antigravity Official Docs Auto-Sync Skill

Use this skill whenever `scripts/sync-antigravity-docs.py` detects a new Google Antigravity release or feature guide delta.

## Workflow

1. **Triage Delta (Output to PR / Issue Body — Do NOT Commit `specs/deltas/*.md` Design Docs)**:
   - Read `delta-report.json` and `delta-summary.md`, filtering desktop-only noise (Windows/Linux installer fixes, Electron quirks, CLI-only TUI bindings).
   - Cross-check remaining gaps against `shared/core-protocol/`, `apps/ios/Packages/AntigravityData/`, `apps/ios/App/`, and `apps/android/`.
   - Classify each gap strictly:
     - **Tier 1 (Ready PR)**: Model catalog / thinking levels, slash commands, Markdown/UI/theme updates, ESDD parity.
     - **Tier 2 (Draft PR + Protocol Probe Checklist in PR Body)**: New `LanguageServerService` or `JetskiRemoteAgentProxyService` RPCs or unverified Protobuf field numbers — **never fabricate RPC names or field numbers**. Verify every new RPC method name, service (`LanguageServerService` vs `JetskiRemoteAgentProxyService`), and request/response schema against Antigravity Browser/Desktop descriptors and update `specs/upstream-rpc-catalog.json` before wiring client code.
     - **Tier 3 (RFC Issue Only)**: Heavy native frameworks or backend infrastructure.
2. **Implement & Preserve Invariants (`AGENTS.md`)**:
   - Ship shared model/protocol/domain changes in `shared/` first and keep iOS (`apps/ios/`) and Android (`apps/android/`) in parity.
   - Keep `apps/ios/Packages/AntigravityData` pure Swift 6 (zero `UIKit`/`WebKit`/`AVFoundation` imports), conform new `String, Codable` enums to `ResilientStringEnum`, register new RPCs in both `HostCapabilityRegistry.swift` and `HostCapabilityRegistry.kt`, mirror enum downgrades in `scripts/mac-companion-bridge.py`, and use `performLiveCapabilityWrite(...)` (zero silent `try?`).
   - Preserve all 12 canonical UE states, 11 transitions, and 12 claims in `specs/esdd-ir.json`.
   - Update only `docs/upstream-snapshots/manifest.json` (`python3 scripts/sync-antigravity-docs.py --apply`); never commit scraped `docs/upstream-snapshots/*.md` dumps or `specs/deltas/*.md` plans.
3. **Verify & Open PR**:
   - Run `./scripts/verify.py --auto` (confirming `spec`, `doc-hygiene`, `rpc`, `v233`, `compat`, and ESDD pass with exit code `0`), then open a Ready PR (Tier 1) or Draft PR (Tier 2) so `macos-xcode-verify.yml`, `android-verify.yml`, `kmp-verify.yml`, and `cr-agent.yml` validate everything cleanly.
