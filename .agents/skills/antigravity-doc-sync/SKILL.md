---
name: antigravity-doc-sync
description: Analyze Google Antigravity official documentation/changelog updates, triage Tier 1/Tier 2/Tier 3 mobile gaps in the PR/Issue body (without committing redundant specs/deltas markdown), implement KMP + iOS + Android updates, and pass all CI gates.
---

# Antigravity Official Docs Auto-Sync Skill

Use this skill whenever `scripts/sync-antigravity-docs.py` detects a new Google Antigravity release or feature guide delta.

## Workflow

1. **Triage Delta (Output to PR / Issue Body — Do NOT Commit `specs/deltas/*.md`)**:
   - Read `delta-report.json` and `delta-summary.md`, filtering desktop-only noise (Windows/Linux installer fixes, Electron quirks, CLI-only TUI bindings).
   - Cross-check remaining gaps against live `shared/`, `apps/ios/`, and `apps/android/` code.
   - Classify each gap strictly:
     - **Tier 1 (Ready PR)**: Model catalog / thinking levels, slash commands, Markdown/UI/theme updates, ESDD parity.
     - **Tier 2 (Draft PR + Protocol Probe Checklist in PR Body)**: New Desktop/Cloud RPCs or unverified Protobuf field numbers — follow `.agents/skills/upstream-rpc-verification/SKILL.md` before wiring client code.
     - **Tier 3 (RFC Issue Only)**: Heavy native frameworks or backend infrastructure.
2. **Implement & Preserve Invariants**:
   - Follow `AGENTS.md` (shared KMP first, iOS + Android parity, extension memory boundary, bidirectional compat) and preserve all canonical states/claims in `specs/esdd-ir.json`.
   - Update only `docs/upstream-snapshots/manifest.json` (`python3 scripts/sync-antigravity-docs.py --apply`); never commit scraped `docs/upstream-snapshots/*.md` dumps or `specs/deltas/*.md` plans.
3. **Verify & Open PR**:
   - Run `./scripts/verify.py --auto` (confirming `spec`, `rpc`, `v233`, `compat`, and ESDD pass with exit code `0`), then open a Ready PR (Tier 1) or Draft PR (Tier 2).
