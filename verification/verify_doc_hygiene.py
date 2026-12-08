#!/usr/bin/env python3
"""Deterministic Documentation Hygiene & Anti-Bloat Gate (`verify_doc_hygiene.py`).

Enforces lean, fresh, non-redundant documentation on PRs, commits, releases, and periodic audits:
  1. `DOC-STALE-001`: Broken local Markdown links, dead repo-relative path references, or invalid
     Gradle module task references (cross-checked against `settings.gradle.kts`).
  2. `DOC-STALE-002`: Known retired / contradictory repository facts (`macos-15`, pre-monorepo
     paths, retired `AGPocket*` Xcode targets, `EncryptedSharedPreferences`, `Gson/Moshi`, etc.).
  3. `DOC-PLAN-001`: Blocks redundant design/plan/PRD/test-plan/audit/status markdown files
     (including `specs/**/*.md`, `docs/upstream-snapshots/**/*.md`, and nested `**/README.md`).
  4. `DOC-TREE-001`: Blocks directory-structure trees (`├──`, `└──`), directory-layout headings,
     and large file-inventory tables.
  5. `DOC-CODE-001`: Blocks code-mirroring docs (long source-language fenced blocks, code
     declaration dumps, technical-design headings, or heavy source-file catalogs — enforced on
     `AGENTS.md`, `.agents/skills/**`, and `.github/cr-rules/**` as well).
  6. `DOC-BLOAT-001`: Enforces line ceilings on `AGENTS.md`, `SKILL.md`, and `.github/cr-rules/*.md`
     plus PR net-growth caps on non-exempt docs.

Usage:
  python3 verification/verify_doc_hygiene.py                         # Repo-wide invariant audit
  python3 verification/verify_doc_hygiene.py --auto-diff             # Repo-wide + auto-detected diff
  python3 verification/verify_doc_hygiene.py --base <sha> --head <sha>  # Explicit diff range gate
  python3 verification/verify_doc_hygiene.py --out report.json       # Also write JSON report
  python3 verification/verify_doc_hygiene.py --self-test             # Deterministic unit tests
"""
from __future__ import annotations

import argparse
import fnmatch
import json
import os
import re
import subprocess
import tempfile
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent

IGNORED_DIRS = {".git", ".build", "build", ".gradle", "DerivedData", "node_modules"}
IGNORED_PATH_PREFIXES = ("verification/output/",)

# Legal / policy / auto-generated changelog / public blog content exempt from code-mirroring & line-budget caps.
# They are STILL checked for broken links (DOC-STALE-001), stale terms (DOC-STALE-002),
# and directory trees (DOC-TREE-001).
LEGAL_OR_CHANGELOG_EXEMPT = {
    "PRIVACY.md",
    "SECURITY.md",
    "CHANGELOG.md",
}
PUBLIC_CONTENT_EXEMPT_PREFIXES = ("docs/blog/",)

# Conciseness ceilings for enduring agent/engineering docs (overrideable only via
# `<!-- doc-hygiene-allow-long: <reason> -->`).
MAX_AGENTS_MD_LINES = 55
MAX_SKILL_MD_LINES = 75
MAX_CR_RULE_MD_LINES = 110

MAX_NEW_MD_LINES = 120
MAX_NET_ADDED_MD_LINES_PER_FILE = 100
MAX_NET_ADDED_MD_LINES_PER_PR = 160
MAX_SOURCE_FILE_REFS_IN_PROSE = 10
MAX_SOURCE_FILE_REFS_IN_AGENT_DOC = 8
MAX_IMPL_FENCE_LINES = 5
MAX_FILE_INVENTORY_TABLE_ROWS = 6

FORBIDDEN_MD_PATH_PATTERNS: list[tuple[str, str]] = [
    (
        "specs/**/*.md",
        "`specs/` holds machine-readable ESDD IR JSON (`esdd*-ir.json`) and reference images only; do not commit prose Markdown specs/plans.",
    ),
    (
        "docs/upstream-snapshots/**/*.md",
        "`docs/upstream-snapshots/` tracks `manifest.json` only; do not commit scraped upstream Markdown mirrors.",
    ),
]

FORBIDDEN_DOC_BASENAME_RE = re.compile(
    r"(?:^|[-_])("
    r"tech[-_]?design|tech[-_]?arch(?:itecture)?|architecture|"
    r"prd|test[-_]?plan|gap[-_]?analysis|conflict[-_]?audit|"
    r"platform[-_]?status|design[-_]?system|implementation[-_]?plan|"
    r"directory[-_]?map|file[-_]?tree|roadmap|rfc|spec"
    r")(?:[-_.]|$)",
    re.IGNORECASE,
)

TREE_LINE_RE = re.compile(r"(?:├──|└──|├─|└─|│\s{2,})")
TREE_HEADING_RE = re.compile(
    r"^#{1,6}\s+.*(?:"
    r"(?:repository|project|folder|directory|module|codebase|file|test)\s+(?:layout|structure|tree|map|inventory)"
    r"|目录结构|文件目录|代码目录|目录说明|测试目录"
    r")",
    re.IGNORECASE,
)

TECH_DESIGN_HEADING_RE = re.compile(
    r"^#{1,6}\s+.*(?:"
    r"(?:technical|module|api|protocol|interface|data\s*flow)\s+(?:design|architecture|contract|mapping|topology|spec|specification)"
    r"|技术方案|架构设计|模块设计|接口设计|数据流拓扑|详细设计|方案设计"
    r")",
    re.IGNORECASE,
)

CODE_FENCE_START_RE = re.compile(r"^\s*```([A-Za-z0-9_+-]*)")
IMPLEMENTATION_FENCE_LANGS = {
    "swift",
    "kotlin",
    "kt",
    "kts",
    "python",
    "py",
    "java",
    "objc",
    "objective-c",
    "proto",
    "protobuf",
    "groovy",
    "gradle",
}

CODE_DECL_SIGNATURE_RE = re.compile(
    r"\b(?:public\s+(?:func|struct|class|enum|actor|protocol|suspend\s+fun)|"
    r"private\s+(?:func|struct|class|enum)|"
    r"suspend\s+fun\s+[A-Za-z0-9_]+|"
    r"(?:data|sealed)\s+class\s+[A-Za-z0-9_]+|"
    r"override\s+(?:func|fun)\s+[A-Za-z0-9_]+)\b"
)

MD_LINK_RE = re.compile(r"(?<!!)\[[^\]]+\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")
BACKTICK_REPO_PATH_RE = re.compile(
    r"`((?:apps|shared|specs|docs|scripts|verification|tests|\.github|\.agents)/[^`\s]+)`"
)
SOURCE_FILE_REF_RE = re.compile(
    r"\b[A-Za-z0-9_./-]+\.(?:swift|kt|py|gradle\.kts)\b"
)
GRADLE_TASK_OR_MODULE_RE = re.compile(
    r"(?<![A-Za-z0-9_/-])(:(?:shared|apps:android)(?::[A-Za-z0-9_-]+)+)\b"
)

STALE_PATTERNS: list[tuple[re.Pattern[str], str]] = [
    (
        re.compile(r"\bmacos-15\b"),
        "Stale runner reference `macos-15` (workflows migrated to `macos-26`).",
    ),
    (
        re.compile(r"(?<!apps/ios/)`Packages/AntigravityData"),
        "Stale pre-monorepo path `Packages/AntigravityData` (use `apps/ios/Packages/AntigravityData`).",
    ),
    (
        re.compile(r"`iOS/(?:Services|ViewControllers|Views)/"),
        "Stale pre-monorepo path `iOS/...` (use `apps/ios/App/...`).",
    ),
    (
        re.compile(
            r"\b(?:all\s+13\s+(?:canonical\s+)?UE\s+states|13\s+canonical\s+UE\s+states|13\s+transitions|13\s+claims)\b",
            re.IGNORECASE,
        ),
        "Stale ESDD count (`13`); UE04 is retired so canonical count is 12 states / 11 transitions / 12 claims.",
    ),
    (
        re.compile(r"\bAGPocket(?:LiveActivity|Share|Watch)\b|\biOSAntigravity\b"),
        "Retired Xcode target/project name (targets in `project.yml` use `PocketIon*` / `PocketIon.xcodeproj`).",
    ),
    (
        re.compile(r"\bEncryptedSharedPreferences\b"),
        "Stale Android storage reference `EncryptedSharedPreferences` (Android uses `AndroidKeyStore` + Google Tink AEAD in `AndroidSecretStore`).",
    ),
    (
        re.compile(r"\bGson/Moshi\b"),
        "Stale Android serializer reference `Gson/Moshi` (this repo uses `kotlinx-serialization`).",
    ),
    (
        re.compile(
            r"Post-PR\s*#45|仓库目前没有\s*watchOS\s*target|no\s+watchOS\s+target\s+in\s+repository",
            re.IGNORECASE,
        ),
        "Stale historical status claim that contradicts the current repository.",
    ),
    (
        re.compile(r"Lody's\s+workspace", re.IGNORECASE),
        "Unrelated/obsolete external design reference.",
    ),
]

GENERATED_OR_UNTRACKED_PATH_MARKERS = (
    "/build/",
    "/.build/",
    "verification/output/",
    "local.signing.xcconfig",
    "local.properties",
    "PocketIon.xcodeproj",
    "PocketAntigravity.xcodeproj",
    "AntigravityShared.xcframework",
    ".gemini/context.json",
    ".gemini/telemetry.log",
    "cr-agent-out/",
)


@dataclass
class DocViolation:
    rule_id: str
    severity: str  # "ERROR" | "WARNING"
    file: str
    line: int
    message: str


def _norm_rel(path: str) -> str:
    norm = path.strip().replace("\\", "/")
    while norm.startswith("./"):
        norm = norm[2:]
    return norm


def _is_ignored_md(rel: str) -> bool:
    norm = _norm_rel(rel)
    if any(norm.startswith(prefix) for prefix in IGNORED_PATH_PREFIXES):
        return True
    parts = Path(norm).parts
    return any(part in IGNORED_DIRS for part in parts)


def _is_legal_exempt(rel: str) -> bool:
    norm = _norm_rel(rel)
    if norm in LEGAL_OR_CHANGELOG_EXEMPT:
        return True
    return any(norm.startswith(prefix) for prefix in PUBLIC_CONTENT_EXEMPT_PREFIXES)


def _is_agent_or_rule_doc(rel: str) -> bool:
    norm = _norm_rel(rel)
    return (
        norm == "AGENTS.md"
        or norm.startswith(".agents/skills/")
        or norm.startswith(".github/cr-rules/")
    )


def _agent_doc_line_cap(rel: str) -> int | None:
    norm = _norm_rel(rel)
    if norm == "AGENTS.md":
        return MAX_AGENTS_MD_LINES
    if norm.startswith(".agents/skills/") and Path(norm).name == "SKILL.md":
        return MAX_SKILL_MD_LINES
    if norm.startswith(".github/cr-rules/") and norm.endswith(".md"):
        return MAX_CR_RULE_MD_LINES
    return None


def _match_glob(path: str, pattern: str) -> bool:
    norm = _norm_rel(path)
    if pattern.startswith("specs/**/") and norm.startswith("specs/") and norm.endswith(".md"):
        return True
    if pattern.startswith("docs/upstream-snapshots/**/") and norm.startswith("docs/upstream-snapshots/") and norm.endswith(".md"):
        return True
    return fnmatch.fnmatch(norm, pattern)


def _discover_gradle_modules(repo_root: Path) -> set[str]:
    settings_path = repo_root / "settings.gradle.kts"
    if not settings_path.is_file():
        return set()
    text = settings_path.read_text(encoding="utf-8", errors="ignore")
    return set(re.findall(r'include\(\s*"(:[^"]+)"\s*\)', text))


def _list_repo_markdown_files(repo_root: Path) -> list[Path]:
    """Lists tracked (plus untracked non-ignored) markdown files in the repo."""
    if (repo_root / ".git").exists():
        proc = subprocess.run(
            ["git", "ls-files", "--cached", "--others", "--exclude-standard", "*.md", "**/*.md"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
        )
        if proc.returncode == 0:
            files: list[Path] = []
            seen: set[str] = set()
            for raw in proc.stdout.splitlines():
                rel = _norm_rel(raw)
                if not rel or rel in seen or _is_ignored_md(rel):
                    continue
                p = repo_root / rel
                if p.is_file():
                    seen.add(rel)
                    files.append(p)
            return sorted(files)

    result: list[Path] = []
    for p in repo_root.rglob("*.md"):
        if not p.is_file():
            continue
        rel = _norm_rel(str(p.relative_to(repo_root)))
        if not _is_ignored_md(rel):
            result.append(p)
    return sorted(result)


def _is_template_or_generated_path(raw: str) -> bool:
    if any(tok in raw for tok in ("<", ">", "*", "{", "}", "...", "$", "|", "(", ")")):
        return True
    if any(marker in raw for marker in GENERATED_OR_UNTRACKED_PATH_MARKERS):
        return True
    return False


def _strip_path_suffix(raw: str) -> str:
    clean = raw.split("#", 1)[0].split("?", 1)[0].strip()
    clean = re.sub(r":\d+(?:-\d+)?$", "", clean)
    return clean.rstrip(".,;:")


def _check_gradle_module_refs(
    line: str,
    rel: str,
    idx: int,
    gradle_modules: set[str],
    violations: list[DocViolation],
) -> None:
    if not gradle_modules:
        return
    for gm in GRADLE_TASK_OR_MODULE_RE.finditer(line):
        raw_ref = gm.group(1)
        if raw_ref in gradle_modules:
            continue
        parent_module = raw_ref.rsplit(":", 1)[0]
        if parent_module in gradle_modules:
            continue
        violations.append(
            DocViolation(
                "DOC-STALE-001",
                "ERROR",
                rel,
                idx,
                f"Invalid Gradle module/task reference `{raw_ref}` (`{parent_module}` not included in `settings.gradle.kts`).",
            )
        )


def _check_markdown_file(
    repo_root: Path,
    md_path: Path,
    *,
    is_new_in_pr: bool = False,
    gradle_modules: set[str] | None = None,
) -> list[DocViolation]:
    rel = _norm_rel(str(md_path.relative_to(repo_root)))
    violations: list[DocViolation] = []
    if _is_ignored_md(rel):
        return violations

    text = md_path.read_text(encoding="utf-8", errors="ignore")
    lines = text.splitlines()
    legal_exempt = _is_legal_exempt(rel)
    agent_or_rule = _is_agent_or_rule_doc(rel)
    allow_long = "doc-hygiene-allow-long:" in text
    valid_gradle = gradle_modules if gradle_modules is not None else _discover_gradle_modules(repo_root)

    # 1. Forbidden paths & nested READMEs (DOC-PLAN-001)
    for pattern, reason in FORBIDDEN_MD_PATH_PATTERNS:
        if _match_glob(rel, pattern):
            violations.append(DocViolation("DOC-PLAN-001", "ERROR", rel, 1, reason))
            break

    if rel != "README.md" and Path(rel).name.lower() == "readme.md":
        violations.append(
            DocViolation(
                "DOC-PLAN-001",
                "ERROR",
                rel,
                1,
                "Nested subdirectory `README.md` fragments documentation and drifts from code; keep setup instructions in root `README.md`.",
            )
        )

    if not legal_exempt and not agent_or_rule and rel != "README.md":
        stem = Path(rel).name
        if FORBIDDEN_DOC_BASENAME_RE.search(stem):
            violations.append(
                DocViolation(
                    "DOC-PLAN-001",
                    "ERROR",
                    rel,
                    1,
                    f"Filename `{stem}` looks like a technical design, PRD, test plan, audit, or status doc; keep design rationale in PR descriptions/Issues and let source code + tests stay the source of truth.",
                )
            )

    # 2. Conciseness ceiling for AGENTS.md, SKILL.md, and .github/cr-rules/*.md (DOC-BLOAT-001)
    cap = _agent_doc_line_cap(rel)
    if cap is not None and not allow_long and len(lines) > cap:
        violations.append(
            DocViolation(
                "DOC-BLOAT-001",
                "ERROR",
                rel,
                1,
                f"`{rel}` is {len(lines)} lines (limit {cap}); keep enduring agent docs, skills, and CR rules concise and avoid mirroring code readable directly from the repo.",
            )
        )

    # 3. Line-by-line scan (respecting fenced code blocks)
    in_fence = False
    fence_lang = ""
    fence_start_line = 0
    fence_nonempty_lines = 0
    tree_lines: list[int] = []
    cur_table_path_rows = 0
    cur_table_start_line = 0
    flagged_file_tables: list[tuple[int, int]] = []
    code_decl_lines: list[int] = []
    source_file_refs: set[str] = set()

    def _flush_table() -> None:
        nonlocal cur_table_path_rows, cur_table_start_line
        if cur_table_path_rows >= MAX_FILE_INVENTORY_TABLE_ROWS:
            flagged_file_tables.append((cur_table_start_line, cur_table_path_rows))
        cur_table_path_rows = 0
        cur_table_start_line = 0

    for idx, line in enumerate(lines, start=1):
        ignore_line = "doc-hygiene-ignore" in line

        # Track fenced code blocks
        fm = CODE_FENCE_START_RE.match(line)
        if fm:
            _flush_table()
            if not in_fence:
                in_fence = True
                fence_lang = fm.group(1).strip().lower()
                fence_start_line = idx
                fence_nonempty_lines = 0
            else:
                if (
                    not legal_exempt
                    and fence_lang in IMPLEMENTATION_FENCE_LANGS
                    and fence_nonempty_lines > MAX_IMPL_FENCE_LINES
                ):
                    violations.append(
                        DocViolation(
                            "DOC-CODE-001",
                            "ERROR",
                            rel,
                            fence_start_line,
                            f"Implementation code block (```{fence_lang}, {fence_nonempty_lines} lines) mirrors code inside Markdown; reference real source files instead of duplicating code in docs.",
                        )
                    )
                in_fence = False
                fence_lang = ""
            continue

        if in_fence:
            if line.strip():
                fence_nonempty_lines += 1
            if not ignore_line:
                if TREE_LINE_RE.search(line):
                    tree_lines.append(idx)
                if fence_lang in ("", "bash", "sh", "zsh", "shell"):
                    _check_gradle_module_refs(line, rel, idx, valid_gradle, violations)
            continue

        if ignore_line:
            continue

        # Directory tree connectors outside code fences too
        if TREE_LINE_RE.search(line):
            tree_lines.append(idx)

        # Directory-layout headings (DOC-TREE-001)
        if not rel.startswith(".github/cr-rules/") and TREE_HEADING_RE.match(line):
            violations.append(
                DocViolation(
                    "DOC-TREE-001",
                    "ERROR",
                    rel,
                    idx,
                    f"Directory-structure heading `{line.strip()}` duplicates repository layout; readers can inspect folders directly.",
                )
            )

        # Technical-design headings (DOC-CODE-001)
        if not legal_exempt and TECH_DESIGN_HEADING_RE.match(line):
            violations.append(
                DocViolation(
                    "DOC-CODE-001",
                    "ERROR",
                    rel,
                    idx,
                    f"Technical-design heading `{line.strip()}` duplicates architecture/contracts readable from code; put design notes in the PR description instead.",
                )
            )

        # Stale / retired repo terms (DOC-STALE-002)
        for pattern, msg in STALE_PATTERNS:
            if pattern.search(line):
                violations.append(DocViolation("DOC-STALE-002", "ERROR", rel, idx, msg))

        # Gradle module/task references in prose (DOC-STALE-001)
        _check_gradle_module_refs(line, rel, idx, valid_gradle, violations)

        # Broken local markdown links (DOC-STALE-001)
        for m in MD_LINK_RE.finditer(line):
            target = m.group(1).strip()
            if not target or target.startswith(("#", "http://", "https://", "mailto:", "tel:", "data:")):
                continue
            cleaned = _strip_path_suffix(target)
            if not cleaned or _is_template_or_generated_path(cleaned):
                continue
            resolved = (repo_root / cleaned.lstrip("/")) if cleaned.startswith("/") else (md_path.parent / cleaned)
            try:
                resolved_norm = resolved.resolve()
            except OSError:
                resolved_norm = resolved
            if not resolved_norm.exists():
                violations.append(
                    DocViolation(
                        "DOC-STALE-001",
                        "ERROR",
                        rel,
                        idx,
                        f"Broken local Markdown link `{target}` (resolved path does not exist).",
                    )
                )

        # Dead backticked repo-relative paths (DOC-STALE-001)
        for m in BACKTICK_REPO_PATH_RE.finditer(line):
            raw_path = m.group(1)
            cleaned = _strip_path_suffix(raw_path)
            if not cleaned or _is_template_or_generated_path(cleaned):
                continue
            target_path = repo_root / cleaned
            if not target_path.exists():
                violations.append(
                    DocViolation(
                        "DOC-STALE-001",
                        "ERROR",
                        rel,
                        idx,
                        f"Dead repository path reference `{raw_path}` (path does not exist on disk).",
                    )
                )

        # Per-table file-inventory check & code-mirroring heuristics
        if not legal_exempt:
            if line.lstrip().startswith("|"):
                if re.search(r"(?:apps|shared|tests|verification|scripts)/[A-Za-z0-9_./-]+", line):
                    cur_table_path_rows += 1
                    if cur_table_start_line == 0:
                        cur_table_start_line = idx
            else:
                _flush_table()
            if CODE_DECL_SIGNATURE_RE.search(line):
                code_decl_lines.append(idx)
            for sm in SOURCE_FILE_REF_RE.finditer(line):
                source_file_refs.add(sm.group(0))

    _flush_table()

    if len(tree_lines) >= 2:
        violations.append(
            DocViolation(
                "DOC-TREE-001",
                "ERROR",
                rel,
                tree_lines[0],
                f"ASCII/Unicode directory tree detected ({len(tree_lines)} lines); avoid committing directory-structure listings in Markdown.",
            )
        )

    if not legal_exempt:
        for t_line, t_rows in flagged_file_tables:
            violations.append(
                DocViolation(
                    "DOC-TREE-001",
                    "ERROR",
                    rel,
                    t_line,
                    f"File/directory inventory table detected ({t_rows} rows referencing repo paths); avoid duplicating folder structure in Markdown.",
                )
            )

    if not legal_exempt and len(code_decl_lines) >= 3:
        violations.append(
            DocViolation(
                "DOC-CODE-001",
                "ERROR",
                rel,
                code_decl_lines[0],
                f"Code declaration signatures duplicated in Markdown ({len(code_decl_lines)} lines); read declarations directly from source files.",
            )
        )

    if not legal_exempt:
        src_limit = MAX_SOURCE_FILE_REFS_IN_AGENT_DOC if agent_or_rule else MAX_SOURCE_FILE_REFS_IN_PROSE
        if len(source_file_refs) >= src_limit:
            violations.append(
                DocViolation(
                    "DOC-CODE-001",
                    "ERROR",
                    rel,
                    1,
                    f"Document enumerates {len(source_file_refs)} distinct source files (limit {src_limit - 1}); avoid code-mirroring catalogs that drift from code.",
                )
            )

    if is_new_in_pr and not legal_exempt and not agent_or_rule and not allow_long and len(lines) > MAX_NEW_MD_LINES:
        violations.append(
            DocViolation(
                "DOC-BLOAT-001",
                "ERROR",
                rel,
                1,
                f"New Markdown file is {len(lines)} lines (limit {MAX_NEW_MD_LINES}); keep repo docs concise and put detailed plans in the PR description.",
            )
        )

    return violations


def _git_changed_md_stats(
    repo_root: Path,
    base_ref: str,
    head_ref: str | None,
) -> tuple[set[str], dict[str, tuple[int, int]]]:
    """Returns (added_md_files, {rel_path: (added_lines, deleted_lines)}) for the diff range."""
    range_args = [f"{base_ref}...{head_ref}"] if head_ref else [base_ref]
    status_proc = subprocess.run(
        ["git", "diff", "--name-status", *range_args, "--", "*.md", "**/*.md"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    if status_proc.returncode != 0 and head_ref:
        range_args = [base_ref, head_ref]
        status_proc = subprocess.run(
            ["git", "diff", "--name-status", *range_args, "--", "*.md", "**/*.md"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
        )
    added_files: set[str] = set()
    if status_proc.returncode == 0:
        for row in status_proc.stdout.splitlines():
            parts = row.split("\t")
            if len(parts) >= 2 and parts[0].startswith("A"):
                rel = _norm_rel(parts[1])
                if not _is_ignored_md(rel):
                    added_files.add(rel)

    if head_ref is None:
        untracked = subprocess.run(
            ["git", "ls-files", "--others", "--exclude-standard", "*.md", "**/*.md"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
        )
        if untracked.returncode == 0:
            for row in untracked.stdout.splitlines():
                rel = _norm_rel(row)
                if rel and not _is_ignored_md(rel):
                    added_files.add(rel)

    numstat_proc = subprocess.run(
        ["git", "diff", "--numstat", *range_args, "--", "*.md", "**/*.md"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    line_stats: dict[str, tuple[int, int]] = {}
    if numstat_proc.returncode == 0:
        for row in numstat_proc.stdout.splitlines():
            parts = row.split("\t")
            if len(parts) != 3 or parts[0] == "-" or parts[1] == "-":
                continue
            rel = _norm_rel(parts[2])
            if _is_ignored_md(rel):
                continue
            line_stats[rel] = (int(parts[0]), int(parts[1]))

    for rel in added_files:
        if rel not in line_stats:
            p = repo_root / rel
            if p.is_file():
                line_stats[rel] = (len(p.read_text(encoding="utf-8", errors="ignore").splitlines()), 0)

    return added_files, line_stats


def _resolve_auto_base(repo_root: Path) -> str | None:
    if not (repo_root / ".git").exists():
        return None
    base_branch = os.environ.get("GITHUB_BASE_REF", "").strip()
    candidates = []
    if base_branch:
        candidates.extend([f"origin/{base_branch}", base_branch])
    candidates.extend(["origin/main", "main"])
    for cand in candidates:
        proc = subprocess.run(
            ["git", "rev-parse", "--verify", "--quiet", cand],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
        )
        if proc.returncode == 0 and proc.stdout.strip():
            return cand
    return None


def inspect_doc_hygiene(
    repo_root: Path = ROOT,
    *,
    base_ref: str | None = None,
    head_ref: str | None = None,
) -> dict[str, Any]:
    md_files = _list_repo_markdown_files(repo_root)
    gradle_modules = _discover_gradle_modules(repo_root)
    violations: list[DocViolation] = []
    checks: list[str] = []

    added_in_pr: set[str] = set()
    line_stats: dict[str, tuple[int, int]] = {}
    if base_ref:
        added_in_pr, line_stats = _git_changed_md_stats(repo_root, base_ref, head_ref)

    for md_path in md_files:
        rel = _norm_rel(str(md_path.relative_to(repo_root)))
        violations.extend(
            _check_markdown_file(
                repo_root,
                md_path,
                is_new_in_pr=(rel in added_in_pr),
                gradle_modules=gradle_modules,
            )
        )

    # PR net growth cap on non-legal docs (DOC-BLOAT-001)
    if base_ref and line_stats:
        total_net_added = 0
        for rel, (added, deleted) in sorted(line_stats.items()):
            if _is_legal_exempt(rel):
                continue
            p = repo_root / rel
            if p.is_file() and "doc-hygiene-allow-long:" in p.read_text(encoding="utf-8", errors="ignore"):
                continue
            net = added - deleted
            if net > 0:
                total_net_added += net
            if not _is_agent_or_rule_doc(rel) and rel not in added_in_pr and net > MAX_NET_ADDED_MD_LINES_PER_FILE:
                violations.append(
                    DocViolation(
                        "DOC-BLOAT-001",
                        "ERROR",
                        rel,
                        1,
                        f"PR adds +{net} net lines to `{rel}` (limit +{MAX_NET_ADDED_MD_LINES_PER_FILE}); keep docs concise and avoid bloating permanent Markdown files.",
                    )
                )
        if total_net_added > MAX_NET_ADDED_MD_LINES_PER_PR:
            violations.append(
                DocViolation(
                    "DOC-BLOAT-001",
                    "ERROR",
                    "PR_DIFF",
                    1,
                    f"PR adds +{total_net_added} total net lines across Markdown docs (limit +{MAX_NET_ADDED_MD_LINES_PER_PR}); put plans/design details in the PR description instead.",
                )
            )

    if not violations:
        diff_note = f" + diff gate ({base_ref}..{head_ref or 'WORKTREE'})" if base_ref else ""
        checks.append(
            f"Documentation hygiene clean across {len(md_files)} tracked Markdown file(s){diff_note} "
            "(0 stale links/Gradle refs, 0 retired terms, 0 directory trees, 0 redundant plans/code-mirroring docs)"
        )

    return {
        "passed": len(violations) == 0,
        "checked_markdown_files": len(md_files),
        "diff_base": base_ref,
        "diff_head": head_ref,
        "violation_count": len(violations),
        "checks": checks,
        "violations": [asdict(v) for v in violations],
    }


def _run_self_test() -> int:
    # 1. Clean synthetic repo with legitimate README, AGENTS, Skill, PRIVACY, and operational release doc passes
    with tempfile.TemporaryDirectory(prefix="ag-doc-hygiene-clean-") as tmp:
        root = Path(tmp)
        (root / "scripts").mkdir(parents=True)
        (root / "scripts" / "verify.py").write_text("#!/usr/bin/env python3\n", encoding="utf-8")
        (root / "LICENSE").write_text("MIT\n", encoding="utf-8")
        (root / "settings.gradle.kts").write_text(
            'include(":shared:core-model")\ninclude(":apps:android:app")\n',
            encoding="utf-8",
        )
        (root / "README.md").write_text(
            "# Demo\n\nRun `./scripts/verify.py` (see [`LICENSE`](LICENSE)).\n\n"
            "```bash\n./gradlew :shared:core-model:jvmTest :apps:android:app:lintDebug\n```\n",
            encoding="utf-8",
        )
        (root / "AGENTS.md").write_text("# Rules\nUse `scripts/verify.py`.\n", encoding="utf-8")
        (root / ".agents" / "skills" / "demo").mkdir(parents=True)
        (root / ".agents" / "skills" / "demo" / "SKILL.md").write_text(
            "---\nname: demo\ndescription: Demo skill.\n---\n# Demo\nFollow `AGENTS.md`.\n",
            encoding="utf-8",
        )
        (root / "PRIVACY.md").write_text("# Privacy Policy\n" + ("Line.\n" * 160), encoding="utf-8")
        (root / "docs" / "blog" / "2026-12-08-demo").mkdir(parents=True)
        (root / "docs" / "blog" / "2026-12-08-demo" / "index.md").write_text(
            "---\ntitle: Demo Post\n---\n\n# Demo Post\n" + ("Blog paragraph.\n" * 160),
            encoding="utf-8",
        )
        (root / "docs" / "ANDROID_PLAY_RELEASE.md").write_text(
            "# Android Play Release Runbook\n\nUpload signed `.aab` in Google Play Console.\n",
            encoding="utf-8",
        )
        res = inspect_doc_hygiene(root)
        assert res["passed"], f"Clean synthetic repo unexpectedly failed: {res['violations']}"
        blog_new_violations = _check_markdown_file(
            root,
            root / "docs" / "blog" / "2026-12-08-demo" / "index.md",
            is_new_in_pr=True,
        )
        assert not blog_new_violations, f"Long blog post should be exempt from DOC-BLOAT-001: {blog_new_violations}"

    # 2. Bad synthetic repo triggers every single rule class cleanly (including skills, Gradle refs & retired terms)
    with tempfile.TemporaryDirectory(prefix="ag-doc-hygiene-bad-") as tmp:
        root = Path(tmp)
        (root / "settings.gradle.kts").write_text('include(":shared:core-model")\n', encoding="utf-8")
        (root / "specs" / "deltas" / "v2.99.0").mkdir(parents=True)
        (root / "specs" / "deltas" / "v2.99.0" / "02-tech-design.md").write_text("# Tech Design\n", encoding="utf-8")
        (root / "docs" / "upstream-snapshots").mkdir(parents=True)
        (root / "docs" / "upstream-snapshots" / "changelog.md").write_text("# Mirror\n", encoding="utf-8")
        (root / "apps" / "ios").mkdir(parents=True)
        (root / "apps" / "ios" / "README.md").write_text("# Nested readme\n", encoding="utf-8")
        (root / "docs" / "notes.md").write_text(
            "# Notes\n\n"
            "## Repository Layout\n\n"
            "```text\n"
            "├── apps/\n"
            "└── shared/\n"
            "```\n\n"
            "## Technical Design\n\n"
            "See [Missing](missing.md) and `scripts/does_not_exist.py` on macos-15.\n"
            "Run `./gradlew :shared:deleted-module:jvmTest`.\n\n"
            "```swift\n"
            "public struct A {}\n"
            "public struct B {}\n"
            "public struct C {}\n"
            "public struct D {}\n"
            "public struct E {}\n"
            "public struct F {}\n"
            "```\n",
            encoding="utf-8",
        )
        # Bloated skill with retired target name & source-file catalog must fail (no longer blindly exempt)
        (root / ".agents" / "skills" / "bloated").mkdir(parents=True)
        (root / ".agents" / "skills" / "bloated" / "SKILL.md").write_text(
            "---\nname: bloated\ndescription: test\n---\n"
            "Refers to AGPocketLiveActivity and EncryptedSharedPreferences.\n"
            "Files: A.swift B.swift C.swift D.swift E.swift F.swift G.swift H.swift\n"
            + ("Extra line\n" * 80),
            encoding="utf-8",
        )
        res = inspect_doc_hygiene(root)
        rule_ids = {v["rule_id"] for v in res["violations"]}
        expected = {"DOC-PLAN-001", "DOC-TREE-001", "DOC-CODE-001", "DOC-STALE-001", "DOC-STALE-002", "DOC-BLOAT-001"}
        assert expected.issubset(rule_ids), f"Missing expected doc rule IDs: {expected - rule_ids} (got {rule_ids})"

        skill_violations = [v for v in res["violations"] if v["file"] == ".agents/skills/bloated/SKILL.md"]
        skill_rules = {v["rule_id"] for v in skill_violations}
        assert {"DOC-STALE-002", "DOC-CODE-001", "DOC-BLOAT-001"}.issubset(skill_rules), (
            f"Expected skill violations for stale terms, file catalog & line cap, got {skill_violations}"
        )

        gradle_v = [v for v in res["violations"] if "deleted-module" in v["message"]]
        assert gradle_v, f"Expected invalid Gradle module reference to be flagged, got {res['violations']}"

    print("verify_doc_hygiene.py --self-test PASSED")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Deterministic PR, commit, release & periodic documentation hygiene / anti-bloat gate."
    )
    parser.add_argument("--base", default=None, help="Git base ref/SHA for diff checks.")
    parser.add_argument("--head", default=None, help="Git head ref/SHA for diff checks.")
    parser.add_argument(
        "--auto-diff",
        action="store_true",
        help="Automatically resolve PR/branch base ref (GITHUB_BASE_REF / origin/main) for diff checks.",
    )
    parser.add_argument("--json", action="store_true", help="Print JSON output to stdout.")
    parser.add_argument("--out", default="", help="Optional file path to also save JSON report.")
    parser.add_argument("--self-test", action="store_true", help="Run built-in unit tests and exit.")
    args = parser.parse_args(argv)

    if args.self_test:
        return _run_self_test()

    base_ref = args.base
    head_ref = args.head
    if args.auto_diff and not base_ref:
        base_ref = _resolve_auto_base(ROOT)

    result = inspect_doc_hygiene(ROOT, base_ref=base_ref, head_ref=head_ref)
    if args.out:
        out_path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    if args.json:
        print(json.dumps(result, indent=2, ensure_ascii=False))
    else:
        print("=== Documentation Hygiene & Anti-Bloat Gate ===")
        for item in result["checks"]:
            print(f"  ✓ {item}")
        is_gha = os.environ.get("GITHUB_ACTIONS", "").lower() == "true"
        for v in result["violations"]:
            print(f"  [FAIL] [{v['rule_id']}] {v['file']}:{v['line']} — {v['message']}")
            if is_gha:
                print(
                    f"::error file={v['file']},line={v['line']},title=Doc Hygiene ({v['rule_id']})::{v['message']}"
                )
        if result["passed"]:
            print("DOCUMENTATION HYGIENE GATE PASSED (0 violations).")
        else:
            print(f"DOCUMENTATION HYGIENE GATE FAILED ({result['violation_count']} violation(s)).")

    return 0 if result["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
