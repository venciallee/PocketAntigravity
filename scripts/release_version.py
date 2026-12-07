#!/usr/bin/env python3
"""Unified Version SSOT Sync & Automated Conventional Changelog Generator."""
from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass
from datetime import date
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent

SEMVER_RE = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)(-[0-9A-Za-z.-]+)?$")
COMMIT_RE = re.compile(r"^([a-zA-Z]+)(?:\(([^)]+)\))?(!)?:\s*(.+)$")
PR_NUM_RE = re.compile(r"\(#(\d+)\)")

MARKETING_VER_RE = re.compile(r'(MARKETING_VERSION:\s*)"([^"]+)"')
BUILD_NUM_RE = re.compile(r'(CURRENT_PROJECT_VERSION:\s*)"([^"]+)"')
SWIFT_FALLBACK_RE = re.compile(
    r'(let version = \(info\?\["CFBundleShortVersionString"\] as\? String\) \?\? )"([^"]+)"'
)
GRADLE_FALLBACK_RE = re.compile(
    r'(val repoDefaultVersionName =[\s\S]*?\?:\s*)"([^"]+)"'
)

RELEASE_NOTES_START = "<!-- RELEASE_NOTES:START -->"
RELEASE_NOTES_END = "<!-- RELEASE_NOTES:END -->"
VISUAL_UE_START = "<!-- VISUAL_UE_CHANGELOG:START -->"

CATEGORY_ORDER: list[tuple[str, str]] = [
    ("feat", "### Features"),
    ("fix", "### Fixes"),
    ("perf", "### Performance"),
    ("ux", "### UX & Polish"),
    ("maint", "### Maintenance & CI"),
]

TYPE_TO_CATEGORY: dict[str, str] = {
    "feat": "feat",
    "fix": "fix",
    "perf": "perf",
    "ux": "ux",
    "style": "ux",
    "refactor": "maint",
    "docs": "maint",
    "chore": "maint",
    "ci": "maint",
    "build": "maint",
    "test": "maint",
}


@dataclass(frozen=True)
class CommitEntry:
    sha: str
    subject: str


def normalize_version(raw: str) -> str:
    m = SEMVER_RE.match(raw.strip())
    if not m:
        raise ValueError(f"Invalid semantic version: {raw!r}")
    major, minor, patch, pre = m.groups()
    return f"{int(major)}.{int(minor)}.{int(patch)}{pre or ''}"


def compute_next_version(current: str, bump: str) -> str:
    m = SEMVER_RE.match(current.strip())
    if not m:
        raise ValueError(f"Invalid current version: {current!r}")
    major, minor, patch = int(m.group(1)), int(m.group(2)), int(m.group(3))
    if bump == "major":
        return f"{major + 1}.0.0"
    if bump == "minor":
        return f"{major}.{minor + 1}.0"
    if bump == "patch":
        return f"{major}.{minor}.{patch + 1}"
    raise ValueError(f"Unsupported bump type: {bump!r}")


def read_repo_version(repo_root: Path) -> str:
    version_file = repo_root / "VERSION"
    if not version_file.is_file():
        raise FileNotFoundError(f"Missing VERSION file at {version_file}")
    return normalize_version(version_file.read_text(encoding="utf-8"))


def sync_version_files(
    repo_root: Path,
    version: str,
    *,
    build_number: int | None = None,
) -> list[str]:
    norm = normalize_version(version)
    changed: list[str] = []

    version_file = repo_root / "VERSION"
    desired_version_text = f"{norm}\n"
    if not version_file.is_file() or version_file.read_text(encoding="utf-8") != desired_version_text:
        version_file.write_text(desired_version_text, encoding="utf-8")
        changed.append("VERSION")

    project_yml = repo_root / "project.yml"
    if project_yml.is_file():
        orig = project_yml.read_text(encoding="utf-8")
        updated = MARKETING_VER_RE.sub(rf'\g<1>"{norm}"', orig)
        if build_number is not None:
            updated = BUILD_NUM_RE.sub(rf'\g<1>"{build_number}"', updated)
        if updated != orig:
            project_yml.write_text(updated, encoding="utf-8")
            changed.append("project.yml")

    swift_file = repo_root / "apps/ios/App/ViewControllers/Pairing/RemotePairingViewController.swift"
    if swift_file.is_file():
        orig = swift_file.read_text(encoding="utf-8")
        updated = SWIFT_FALLBACK_RE.sub(rf'\g<1>"{norm}"', orig, count=1)
        if updated != orig:
            swift_file.write_text(updated, encoding="utf-8")
            changed.append("apps/ios/App/ViewControllers/Pairing/RemotePairingViewController.swift")

    gradle_file = repo_root / "apps/android/app/build.gradle.kts"
    if gradle_file.is_file():
        orig = gradle_file.read_text(encoding="utf-8")
        updated = GRADLE_FALLBACK_RE.sub(rf'\g<1>"{norm}"', orig, count=1)
        if updated != orig:
            gradle_file.write_text(updated, encoding="utf-8")
            changed.append("apps/android/app/build.gradle.kts")

    return changed


def check_version_sync(repo_root: Path) -> list[str]:
    errors: list[str] = []
    try:
        expected = read_repo_version(repo_root)
    except Exception as exc:
        return [f"VERSION check failed: {exc}"]

    project_yml = repo_root / "project.yml"
    if not project_yml.is_file():
        errors.append("Missing project.yml")
    else:
        found = MARKETING_VER_RE.findall(project_yml.read_text(encoding="utf-8"))
        if not found:
            errors.append("No MARKETING_VERSION entries found in project.yml")
        for _, val in found:
            if val != expected:
                errors.append(
                    f"project.yml MARKETING_VERSION={val!r} does not match VERSION={expected!r}"
                )

    swift_file = repo_root / "apps/ios/App/ViewControllers/Pairing/RemotePairingViewController.swift"
    if swift_file.is_file():
        m = SWIFT_FALLBACK_RE.search(swift_file.read_text(encoding="utf-8"))
        if m and m.group(2) != expected:
            errors.append(
                f"RemotePairingViewController.swift fallback={m.group(2)!r} does not match VERSION={expected!r}"
            )

    gradle_file = repo_root / "apps/android/app/build.gradle.kts"
    if not gradle_file.is_file():
        errors.append("Missing apps/android/app/build.gradle.kts")
    else:
        gtext = gradle_file.read_text(encoding="utf-8")
        if 'rootProject.file("VERSION")' not in gtext:
            errors.append('apps/android/app/build.gradle.kts must read rootProject.file("VERSION")')
        m = GRADLE_FALLBACK_RE.search(gtext)
        if m and m.group(2) != expected:
            errors.append(
                f"apps/android/app/build.gradle.kts fallback={m.group(2)!r} does not match VERSION={expected!r}"
            )

    return errors


def format_commit_bullet(entry: CommitEntry, repo_slug: str = "") -> str:
    subject = entry.subject
    m = COMMIT_RE.match(subject)
    prefix = ""
    desc = subject
    if m:
        _, scope, breaking, body = m.groups()
        desc = body.strip()
        if breaking:
            prefix += "**BREAKING:** "
        if scope:
            prefix += f"**{scope}:** "

    if repo_slug:
        desc = PR_NUM_RE.sub(
            rf"([#\1](https://github.com/{repo_slug}/pull/\1))",
            desc,
        )
        short_sha = entry.sha[:7]
        sha_ref = f" ([`{short_sha}`](https://github.com/{repo_slug}/commit/{entry.sha}))"
    else:
        sha_ref = f" (`{entry.sha[:7]}`)"

    return f"- {prefix}{desc}{sha_ref}"


def render_release_notes_body(
    version: str,
    commits: list[CommitEntry],
    *,
    from_tag: str | None = None,
    repo_slug: str = "",
) -> str:
    norm = normalize_version(version)
    grouped: dict[str, list[str]] = {key: [] for key, _ in CATEGORY_ORDER}

    for entry in commits:
        m = COMMIT_RE.match(entry.subject)
        ctype = m.group(1).lower() if m else "maint"
        bucket = TYPE_TO_CATEGORY.get(ctype, "maint")
        grouped[bucket].append(format_commit_bullet(entry, repo_slug=repo_slug))

    lines: list[str] = []
    for key, heading in CATEGORY_ORDER:
        items = grouped[key]
        if not items:
            continue
        lines.append(heading)
        lines.append("")
        lines.extend(items)
        lines.append("")

    if not lines:
        lines.append("- Maintenance release with version synchronization across iOS, Apple Watch, and Android.")
        lines.append("")

    if from_tag and repo_slug:
        lines.append(
            f"**Full Changelog**: https://github.com/{repo_slug}/compare/{from_tag}...v{norm}"
        )
        lines.append("")

    return "\n".join(lines).rstrip()


def update_changelog_md(
    repo_root: Path,
    version: str,
    notes_body: str,
    *,
    release_date: str | None = None,
    dry_run: bool = False,
) -> bool:
    norm = normalize_version(version)
    tag = f"v{norm}"
    day = release_date or date.today().isoformat()
    changelog_path = repo_root / "CHANGELOG.md"
    header = (
        "# Changelog\n\n"
        "Release history for **Pocket AGY (`PocketAntigravity`)** across iOS, Apple Watch, and Android.\n\n"
    )
    existing = changelog_path.read_text(encoding="utf-8") if changelog_path.is_file() else header

    bounded_notes = f"{RELEASE_NOTES_START}\n{notes_body.strip()}\n{RELEASE_NOTES_END}"
    new_section = f"## {tag} ({day})\n\n{bounded_notes}\n"

    sec_pat = re.compile(
        rf"^## {re.escape(tag)} \([^\n]+\)\n(.*?)(?=^## |\Z)",
        re.MULTILINE | re.DOTALL,
    )
    match = sec_pat.search(existing)
    if match:
        existing_body = match.group(1)
        notes_pat = re.compile(
            re.escape(RELEASE_NOTES_START) + r".*?" + re.escape(RELEASE_NOTES_END),
            re.DOTALL,
        )
        if notes_pat.search(existing_body):
            updated_body = notes_pat.sub(bounded_notes, existing_body, count=1)
            replacement = f"## {tag} ({day})\n{updated_body}"
        elif VISUAL_UE_START in existing_body:
            vis_idx = existing_body.index(VISUAL_UE_START)
            visual_tail = existing_body[vis_idx:].lstrip("\n")
            replacement = f"## {tag} ({day})\n\n{bounded_notes}\n\n{visual_tail}"
        else:
            replacement = new_section
        suffix = "\n" if match.end() < len(existing) and not replacement.endswith("\n\n") else ""
        updated = existing[: match.start()] + replacement + suffix + existing[match.end() :]
    elif "\n## " in existing:
        idx = existing.index("\n## ")
        updated = existing[: idx + 1] + new_section + "\n" + existing[idx + 1 :]
    else:
        updated = existing.rstrip() + "\n\n" + new_section

    if updated == existing:
        return False
    if not dry_run:
        changelog_path.write_text(updated, encoding="utf-8")
    return True


def parse_commits_text(raw_text: str) -> list[CommitEntry]:
    entries: list[CommitEntry] = []
    for line in raw_text.splitlines():
        if "\t" not in line:
            continue
        sha, subject = line.split("\t", 1)
        subject = subject.strip()
        if not subject:
            continue
        if subject.lower().startswith("chore(release):") or subject.lower().startswith("merge "):
            continue
        entries.append(CommitEntry(sha=sha.strip(), subject=subject))
    return entries


def run_self_test() -> int:
    assert normalize_version("v0.0.1") == "0.0.1"
    assert normalize_version("0.1.2-rc.1") == "0.1.2-rc.1"
    assert compute_next_version("0.0.1", "patch") == "0.0.2"
    assert compute_next_version("0.0.1", "minor") == "0.1.0"
    assert compute_next_version("0.0.1", "major") == "1.0.0"

    entries = parse_commits_text(
        "abc1001\tfeat(chat): add voice memo (#101)\n"
        "abc1002\tfix(watch): keep scroll smooth (#102)\n"
        "abc1003\tperf(kmp): cut cold launch latency\n"
    )
    notes = render_release_notes_body("0.0.2", entries, from_tag="v0.0.1", repo_slug="demo/repo")
    assert "### Features" in notes and "### Fixes" in notes
    assert "### Performance" in notes
    assert "compare/v0.0.1...v0.0.2" in notes
    print("release_version.py --self-test PASSED")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Unified version SSOT sync & Conventional Commit changelog generator."
    )
    parser.add_argument("--repo-root", type=Path, default=REPO_ROOT)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--bump", choices=("patch", "minor", "major"), default=None)
    parser.add_argument("--set-version", default=None)
    parser.add_argument("--build-number", type=int, default=None)
    parser.add_argument("--generate-changelog", action="store_true")
    parser.add_argument("--write-changelog", action="store_true")
    parser.add_argument("--version", default=None)
    parser.add_argument("--from-tag", default=None)
    parser.add_argument("--commits-file", type=Path, default=None)
    parser.add_argument("--repo", default="")
    parser.add_argument("--release-notes-out", type=Path, default=None)
    parser.add_argument("--github-output", type=Path, default=None)
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()

    repo_root = args.repo_root.resolve()

    if args.check:
        errors = check_version_sync(repo_root)
        if errors:
            for err in errors:
                print(f"[FAIL] {err}", file=sys.stderr)
            return 1
        cur = read_repo_version(repo_root)
        print(f"[OK] Unified version sync verified: v{cur} (VERSION, project.yml, iOS, Watch, Android)")
        return 0

    previous_version = read_repo_version(repo_root)
    target_version = previous_version
    updated_files: list[str] = []

    if args.set_version:
        target_version = normalize_version(args.set_version)
    elif args.bump:
        target_version = compute_next_version(previous_version, args.bump)
    elif args.version:
        target_version = normalize_version(args.version)

    if args.set_version or args.bump or args.build_number is not None:
        if not args.dry_run:
            updated_files = sync_version_files(
                repo_root,
                target_version,
                build_number=args.build_number,
            )

    changelog_updated = False
    if args.generate_changelog or args.write_changelog or args.release_notes_out:
        commits = (
            parse_commits_text(args.commits_file.read_text(encoding="utf-8"))
            if args.commits_file and args.commits_file.is_file()
            else []
        )
        notes_body = render_release_notes_body(
            target_version,
            commits,
            from_tag=args.from_tag,
            repo_slug=args.repo,
        )
        if args.write_changelog:
            changelog_updated = update_changelog_md(
                repo_root,
                target_version,
                notes_body,
                dry_run=args.dry_run,
            )
        if args.release_notes_out:
            args.release_notes_out.parent.mkdir(parents=True, exist_ok=True)
            args.release_notes_out.write_text(
                f"## Pocket AGY v{target_version}\n\n{notes_body}\n",
                encoding="utf-8",
            )

    if args.github_output:
        with args.github_output.open("a", encoding="utf-8") as fp:
            fp.write(f"previous_version={previous_version}\n")
            fp.write(f"version={target_version}\n")
            fp.write(f"tag=v{target_version}\n")
            fp.write(f"build_number={args.build_number or ''}\n")
            fp.write(f"changelog_updated={'true' if changelog_updated else 'false'}\n")

    print(
        f"[OK] version={target_version} (prev={previous_version}), "
        f"updated_files={updated_files}, changelog_updated={changelog_updated}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
