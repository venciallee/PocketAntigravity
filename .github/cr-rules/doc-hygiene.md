# Documentation Hygiene & Anti-Bloat Review Rules (`DOC-*`)

You are reviewing Markdown documentation (`README.md`, `AGENTS.md`, `PRIVACY.md`, `docs/*.md`, `.agents/skills/*/SKILL.md`, `.github/cr-rules/*.md`) in a PR. Follow `.agents/skills/doc-audit/SKILL.md` and flag ONLY concrete bloat, staleness, ambiguity, or code-mirroring introduced by this PR.

## Mandatory Checks

### `DOC-STALE-001` — Outdated Claims & Broken References (`P1`)
- Flag claims in added/modified or enduring docs that contradict the current codebase or this PR's changes (wrong Xcode targets, missing/invalid Gradle tasks, obsolete runner versions, removed UI labels/commands, or dead file links).

### `DOC-CODE-001` — Code-Mirroring & Redundant Technical Plans (`P1`)
- Flag Markdown sections — including inside `AGENTS.md`, skills, and CR rules — that restate what agents can directly read from source code, Gradle/Xcode config, or tests (class/struct/method inventories, file-by-file catalogs, build config tables, or per-feature PRDs/tech plans/test plans).
- Design rationale for a specific PR belongs in the **PR description or Issue**, not committed `.md` files.

### `DOC-TREE-001` — Directory Structure Listings (`P1`)
- Flag added ASCII/Unicode directory trees, folder-layout diagrams, nested subdirectory `README.md` files, or multi-row file-path inventory tables.

### `DOC-DUP-001` — Cross-Doc Ambiguity & Duplication (`P1`)
- Flag conflicting numbers/rules or verbatim duplication across `AGENTS.md`, `.agents/skills/*/SKILL.md`, `.github/cr-rules/*.md`, and `.github/workflows/*.yml`.

## Allowed Enduring Documentation (Do NOT Flag)
- Concise, human-readable setup, build, and verification instructions in root `README.md`.
- Non-code-inferable policies and maintainer-approved high-read-cost invariants in `AGENTS.md`, `.agents/skills/*/SKILL.md`, and `.github/cr-rules/*.md`.
- Legal/store policies (`PRIVACY.md`, `LICENSE`, `NOTICE`) and external operational runbooks (signing keys, Play/App Store console setup) whose steps cannot be read from source code.
