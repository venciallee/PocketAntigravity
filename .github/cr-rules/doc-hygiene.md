# Documentation Hygiene & Anti-Bloat Review Rules (`DOC-*`)

You are reviewing Markdown documentation changes in a PR. Flag ONLY concrete documentation bloat, staleness, or redundancy introduced by this PR.

## Mandatory Checks

### `DOC-STALE-001` — Outdated Claims & Broken References (`P1`)
- Flag claims in added/modified docs that contradict the current codebase or this PR's own changes (e.g., wrong platform counts, obsolete runner versions, removed screens/commands, or dead file links).

### `DOC-CODE-001` — Code-Mirroring & Redundant Technical Plans (`P1`)
- Flag new or expanded Markdown sections that merely restate what is already directly readable from source code, Gradle/Xcode config, or tests (class/struct inventories, RPC/method lists, module-by-module file maps, implementation design plans, or per-feature PRD/test-plan docs).
- Design rationale for a specific PR belongs in the **PR description or Issue**, not committed `.md` files.

### `DOC-TREE-001` — Directory Structure Listings (`P1`)
- Flag added ASCII/Unicode directory trees, folder-layout diagrams, nested subdirectory `README.md` files, or multi-row file-path inventory tables.

## Allowed Enduring Documentation (Do NOT Flag)
- Concise user/contributor setup, build, and verification instructions in root `README.md`.
- Cross-cutting engineering guardrails and safety policies in `AGENTS.md` and `.github/cr-rules/`.
- Legal/store policies (`PRIVACY.md`, `LICENSE`, `NOTICE`) and external operational runbooks (signing keys, store console setup) whose steps cannot be read from source code.
