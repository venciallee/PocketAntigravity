---
name: doc-audit
description: Audit, prune, and synchronize repository Markdown docs, AGENTS.md, skills, and CR rules on commit, PR, release, or periodic review — eliminating code-mirroring bloat and resolving stale or conflicting claims against live code.
---

# Repository Documentation Audit & Pruning Skill

Use this skill before commit/PR merge, on release tags, during periodic reviews, or whenever resolving a `[Doc-Audit]` CI issue.

## 1. Core Rule — Code Is the Source of Truth

- **Do NOT document what an agent can read directly from the repo**: directory trees, module/file inventories, class/struct/method/API catalogs, Gradle/Xcode config mirrors, or per-feature PRDs/tech plans/test plans (put per-PR rationale in the PR description or Issue).
- **Keep ONLY**:
  1. Non-code-inferable policies, legal/store documents, and external operational runbooks (`PRIVACY.md`, `LICENSE`, `NOTICE`, Play/App Store console steps, human-readable `README.md` setup).
  2. High-read-cost or code-invisible cross-cutting invariants explicitly approved by the maintainer (e.g., iOS extension 30 MB memory limit, SKIE `@Throws` crash boundary, Cookie isolation & Frame 0 zero-blocking, upstream RPC non-fabrication, OS-version visual design intent).
- If adding any new code-related note seems necessary because reading the code has very high token cost, **ask the maintainer first** before committing it.

## 2. Dynamic Audit Scope

Inspect **all** tracked Markdown files outside `verification/output/`:
`AGENTS.md`, `README.md`, `PRIVACY.md`, `docs/*.md`, `.agents/skills/*/SKILL.md`, and `.github/cr-rules/*.md`.

## 3. Four-Point Audit Checklist

1. **Conciseness & Anti-Code-Mirroring**: Prune code snippets (>5 lines), symbol/file catalogs, directory trees, and rules duplicated across `AGENTS.md`, skills, and `.github/cr-rules/`. Keep `AGENTS.md`, skills, and CR rules within their line budgets.
2. **Code Consistency & Freshness**: Verify every remaining local link, repo path, Xcode target (`project.yml`), Gradle module/task (`settings.gradle.kts`), CLI command/flag, workflow trigger, and user-facing UI label against the live codebase.
3. **Zero Ambiguity & Single Source of Truth**: Resolve conflicting limits, numbers, or workflow descriptions across docs (`AGENTS.md` ↔ skills ↔ `.github/cr-rules/` ↔ `.github/workflows/`). Keep `README.md` concise and readable for humans without enumerating internal module paths.
4. **Release & Periodic Full Review**: On release tags/releases and weekly scheduled CI runs, audit the entire doc set against recent commits (not just changed `.md` files) to catch silent drift introduced by code-only PRs.

## 4. Update & Verification Loop

1. Apply minimal edits or deletions directly in the current PR/commit when working locally; for post-merge, release, or weekly CI drift, track and converge via the single deduped `[Doc-Audit]` GitHub Issue (auto-closed once clean).
2. Run deterministic & self-test gates before committing:
   ```bash
   python3 verification/verify_doc_hygiene.py --auto-diff
   python3 verification/verify_doc_hygiene.py --self-test
   python3 scripts/ai_doc_review.py --self-test
   ```
