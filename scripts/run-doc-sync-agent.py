#!/usr/bin/env python3
"""Headless Cloud Agent Orchestrator for Antigravity Doc Sync (`scripts/run-doc-sync-agent.py`).

Invoked by `.github/workflows/antigravity-doc-sync.yml` when `sync-antigravity-docs.py`
detects a meaningful upstream delta.

Execution priority:
1. `--dry-run`: Deterministically writes a concise ephemeral `delta-triage.md` summary into
   `--dry-run-out` (for PR/Issue descriptions — never committing `specs/deltas/*.md` prose plans
   into the repository).
2. Live Cloud CI mode:
   - Prefers official Antigravity CLI headless mode (`agy -p <prompt>`) when `agy` is installed.
   - Falls back to `google-antigravity` Python SDK (`Agent` + `LocalAgentConfig`) when `GEMINI_API_KEY`
     or Vertex AI ADC is present.
   - Enforces the 3-tier delivery guardrail (`max_tier`: `tier1` -> Ready PR, `tier2` -> Draft PR,
     `tier3` -> RFC Issue).
"""
from __future__ import annotations

import argparse
import asyncio
import json
import os
import shutil
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
SKILL_PATH = REPO_ROOT / ".agents" / "skills" / "antigravity-doc-sync" / "SKILL.md"


def resolve_triage_target_dir(delta_report: dict, output_root: Path) -> tuple[str, Path]:
    """Resolves a non-clobbering ephemeral output directory for dry-run triage summaries."""
    raw_ver = (
        delta_report.get("detected_app_version")
        or delta_report.get("latest_version")
        or "v-dry-run"
    )
    version = f"v{raw_ver}" if raw_ver and raw_ver[0].isdigit() else raw_ver
    target_dir = output_root / version
    if (target_dir / "delta-triage.md").exists():
        prev_cli = delta_report.get("previous_cli_version") or ""
        det_cli = delta_report.get("detected_cli_version") or ""
        if det_cli and det_cli != prev_cli:
            return version, output_root / f"{version}-cli-{det_cli}"
        checked = (delta_report.get("checked_at_utc") or "")[:10].replace("-", "")
        suffix = checked if len(checked) == 8 else datetime.now(timezone.utc).strftime("%Y%m%d")
        return version, output_root / f"{version}-delta-{suffix}"
    return version, target_dir


def build_agent_prompt(delta_report: dict, delta_summary_md: str, max_tier: str) -> str:
    raw_ver = (
        delta_report.get("detected_app_version")
        or delta_report.get("latest_version")
        or "vnext"
    )
    version = f"v{raw_ver}" if raw_ver and raw_ver[0].isdigit() else raw_ver
    skill_text = SKILL_PATH.read_text(encoding="utf-8") if SKILL_PATH.exists() else ""
    return f"""You are running in automated pure-cloud GitHub Actions Doc-Sync mode for `venciallee/PocketAntigravity`.

Follow EVERY rule in `.agents/skills/antigravity-doc-sync/SKILL.md` and `AGENTS.md`:

<SKILL>
{skill_text}
</SKILL>

<UPSTREAM_DELTA_SUMMARY>
{delta_summary_md}
</UPSTREAM_DELTA_SUMMARY>

Target Release: `{version}`
Allowed Implementation Ceiling: `{max_tier}`

Execute strictly in order:
1. Triage all items into Tier 1 / Tier 2 / Tier 3 and summarize them in your final output for the PR/Issue body — do NOT commit new `specs/deltas/*.md` or scraped `docs/upstream-snapshots/*.md` files.
2. Implement all approved items at or below `{max_tier}` across KMP (`shared/`), iOS (`apps/ios/`), and Android (`apps/android/`), preserving:
   - Pure Swift 6 isolation in `apps/ios/Packages/AntigravityData` (zero `UIKit`/`WebKit`/`AVFoundation` imports)
   - All 12 canonical UE states in `specs/esdd-ir.json`
   - Bidirectional compatibility guardrails (`HostCapabilityRegistry.{swift,kt}`, `ResilientStringEnum`, `performLiveCapabilityWrite`, and `scripts/mac-companion-bridge.py`)
3. Add or update unit & mock Connect-RPC tests and run `./scripts/verify.py --auto`.
Do not commit broken code. Summarize exact changed files and verification results when finished.
"""


def write_ephemeral_triage(delta_report: dict, delta_summary_md: str, output_root: Path) -> Path:
    version, target_dir = resolve_triage_target_dir(delta_report, output_root)
    target_dir.mkdir(parents=True, exist_ok=True)
    items = delta_report.get("items", [])

    tier1 = [i for i in items if i.get("tier") == "tier1"]
    tier2 = [i for i in items if i.get("tier") == "tier2"]
    tier3 = [i for i in items if i.get("tier") == "tier3"]

    tier2_lines = [f"- [ ] Capture live `LanguageServerService` schema for: {it['summary']}" for it in tier2[:40]]
    if len(tier2) > 40:
        tier2_lines.append(f"- _...and {len(tier2) - 40} additional Tier 2 item(s) recorded in `delta-report.json`._")
    if not tier2_lines:
        tier2_lines = ["- None required for this release."]

    body = [
        f"# Antigravity {version} Upstream Delta Triage",
        "",
        delta_summary_md.strip(),
        "",
        "## Delivery Triage Summary",
        f"- **Tier 1 (Auto Ready PR)**: {len(tier1)} item(s)",
        f"- **Tier 2 (Draft PR + Protocol Probe)**: {len(tier2)} item(s)",
        f"- **Tier 3 (RFC Issue Only)**: {len(tier3)} item(s)",
        "",
        "## Tier 2 Protocol Probe Checklist",
        *tier2_lines,
        "",
    ]
    (target_dir / "delta-triage.md").write_text("\n".join(body), encoding="utf-8")
    return target_dir


async def run_with_python_sdk(prompt: str) -> int:
    from google.antigravity import Agent, LocalAgentConfig  # type: ignore

    use_vertex = os.environ.get("GOOGLE_GENAI_USE_VERTEXAI", "").lower() in ("1", "true", "yes")
    api_key = os.environ.get("GEMINI_API_KEY")
    cfg = LocalAgentConfig(
        vertex=use_vertex,
        api_key=api_key,
        system_instructions="You are an expert Swift 6 iOS, Android Compose, KMP & Connect-RPC engineer maintaining PocketAntigravity.",
    )
    async with Agent(cfg) as agent:
        response = await agent.chat(prompt)
        print(await response.text())
    return 0


def run_with_agy_cli(prompt: str) -> int:
    agy_bin = shutil.which("agy")
    if not agy_bin:
        return -1
    cmd = [agy_bin, "-p", prompt]
    proc = subprocess.run(cmd, cwd=REPO_ROOT, check=False)
    return proc.returncode


def main() -> int:
    parser = argparse.ArgumentParser(description="Run headless cloud doc-sync agent")
    parser.add_argument("--delta-json", type=Path, required=True)
    parser.add_argument("--delta-md", type=Path, required=True)
    parser.add_argument("--max-tier", choices=["tier1", "tier2"], default="tier1")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--dry-run-out", type=Path, default=REPO_ROOT / "verification" / "output" / "doc-sync-dry-run")
    args = parser.parse_args()

    delta_report = json.loads(args.delta_json.read_text(encoding="utf-8"))
    delta_md = args.delta_md.read_text(encoding="utf-8")

    if args.dry_run:
        out_dir = write_ephemeral_triage(delta_report, delta_md, args.dry_run_out)
        print(f"[DRY-RUN] Wrote ephemeral delta triage summary in {out_dir}")
        return 0

    prompt = build_agent_prompt(delta_report, delta_md, args.max_tier)
    if shutil.which("agy"):
        print("[*] Running headless Antigravity CLI (`agy -p`)...")
        return run_with_agy_cli(prompt)

    try:
        print("[*] Running Google Antigravity Python SDK (`google-antigravity`)...")
        return asyncio.run(run_with_python_sdk(prompt))
    except ImportError:
        print(
            "[!] Neither `agy` CLI nor `google-antigravity` Python SDK is installed; writing ephemeral delta triage summary.",
            file=sys.stderr,
        )
        out_dir = write_ephemeral_triage(delta_report, delta_md, args.dry_run_out)
        print(f"[FALLBACK] Wrote ephemeral delta triage summary in {out_dir}")
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
