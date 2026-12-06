#!/usr/bin/env python3
"""Antigravity 2.0 (v2.33.0) P0-P2 Capabilities & Auto-Sync E2E Verifier.

Exercises every P0-P2 delta test case (TC-17 .. TC-30) against:
  1. Direct LAN MockLanguageServer Connect-RPC endpoints
  2. Cloud Relay JSPB `ApiService/ProxyCommand` endpoints
  3. Mac Companion Bridge real Git Diff / VCS helper & syntax validation
  4. Swift 6 pure data-layer isolation & v2.33 source contract verification
  5. Pure-cloud GitHub Actions official doc-sync watcher & dry-run scaffolder
"""

from __future__ import annotations

import base64
import importlib.util
import json
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SERVICE_PREFIX = "/exa.language_server_pb.LanguageServerService/"
sys.path.insert(0, str(ROOT / "verification"))

from mock_language_server import LiveMockServer  # noqa: E402


def urlopen_local(req: urllib.request.Request, timeout: float = 10.0):
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    return opener.open(req, timeout=timeout)


def rpc_direct(base_url: str, csrf: str, method: str, payload: dict) -> tuple[int, dict]:
    url = f"{base_url.rstrip('/')}{SERVICE_PREFIX}{method}"
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        method="POST",
        headers={
            "Content-Type": "application/json",
            "Connect-Protocol-Version": "1",
            "x-codeium-csrf-token": csrf,
        },
    )
    try:
        with urlopen_local(req) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", errors="replace")
        try:
            return exc.code, json.loads(body)
        except Exception:
            return exc.code, {"raw": body}


def rpc_cloud_relay(base_url: str, inner_method: str, payload: dict) -> tuple[int, dict]:
    import hashlib
    import time

    ts = str(int(time.time()))
    sapisid = "mock-sapisid-token"
    origin = "https://antigravity.google.com"
    digest = hashlib.sha1(f"{ts} {sapisid} {origin}".encode("utf-8")).hexdigest()

    encoded_req = base64.b64encode(json.dumps(payload).encode("utf-8")).decode("ascii")
    jspb_body = [
        "a1b2c3d4-0001-4000-8000-000000000001-v2",
        f"{SERVICE_PREFIX}{inner_method}",
        encoded_req,
        [["content-type", "application/json"]],
    ]
    url = f"{base_url.rstrip('/')}/$rpc/devtools_jetski_boq_api_proto.ApiService/ProxyCommand"
    req = urllib.request.Request(
        url,
        data=json.dumps(jspb_body).encode("utf-8"),
        method="POST",
        headers={
            "Content-Type": "application/json+protobuf",
            "Origin": origin,
            "Cookie": f"SAPISID={sapisid}",
            "Authorization": f"SAPISIDHASH {ts}_{digest}",
            "X-Goog-AuthUser": "2",
        },
    )
    with urlopen_local(req) as resp:
        raw = resp.read().decode("utf-8")
        if raw.startswith(")]}'"):
            raw = raw.split("\n", 1)[1] if "\n" in raw else raw[4:]
        outer = json.loads(raw)
        decoded_inner = json.loads(base64.b64decode(outer[0]).decode("utf-8"))
        return resp.status, decoded_inner


def assert_true(cond: bool, msg: str):
    if not cond:
        raise AssertionError(msg)


def verify_direct_lan_and_cloud_relay():
    print("[1/4] Verifying Direct LAN & Cloud Relay v2.33 Connect-RPC endpoints (TC-17..TC-28)...")
    with LiveMockServer() as srv:
        base_url = f"http://127.0.0.1:{srv.port}"
        csrf = "mock-v233-csrf-token"

        # TC-18: Gemini 4 Neon/Carbon/Argon/Hydrogen + Orchestrator + Dual-Pool Quota
        for transport_name, caller in [
            ("Direct LAN", lambda m, p: rpc_direct(base_url, csrf, m, p)),
            ("Cloud Relay", lambda m, p: rpc_cloud_relay(base_url, m, p)),
        ]:
            code, cfg = caller("GetCascadeModelConfigs", {})
            assert_true(code == 200, f"{transport_name} GetCascadeModelConfigs HTTP {code}")
            models = cfg.get("clientModelConfigs", [])
            model_ids = [m.get("modelOrAlias", {}).get("model") for m in models]
            assert_true("MODEL_GOOGLE_GEMINI_4_NEON" in model_ids, f"{transport_name} missing Gemini 4 Neon")
            assert_true("MODEL_ORCHESTRATOR_NEON" in model_ids, f"{transport_name} missing Orchestrator")
            quota = cfg.get("usageQuota", {})
            assert_true(quota.get("geminiWeeklyRemaining") == 0.84, f"{transport_name} missing Gemini quota")
            assert_true(quota.get("partnerWeeklyRemaining") == 0.68, f"{transport_name} missing Partner quota")
            assert_true(quota.get("aiCreditOveragesEnabled") is True, f"{transport_name} missing AI Credit overages flag")

            # TC-17 / TC-24: Real GetTurnDiff (non-empty structured diff) + GitCommit + GitPush
            code, diff = caller("GetTurnDiff", {"cascadeId": "cas-rate-limiter", "compareMode": "Uncommitted"})
            assert_true(code == 200, f"{transport_name} GetTurnDiff HTTP {code}")
            assert_true(len(diff.get("files", [])) >= 1, f"{transport_name} GetTurnDiff returned empty files")
            assert_true(diff["files"][0].get("statusLetter") == "M", f"{transport_name} missing git statusLetter")

            code, commit = caller("GitCommit", {"workspaceUri": "file:///code/ledger-svc", "message": "feat: v2.33"})
            assert_true(code == 200 and commit.get("ok") and commit.get("commitSha"), f"{transport_name} GitCommit failed")

            code, push = caller("GitPush", {"workspaceUri": "file:///code/ledger-svc", "branchName": "main"})
            assert_true(code == 200 and push.get("pushed") is True, f"{transport_name} GitPush failed")

            # TC-21: Conversation Overview (subagents, background tasks, goals, PR pills)
            code, overview = caller("GetConversationOverview", {"cascadeId": "cas-rate-limiter"})
            assert_true(code == 200, f"{transport_name} GetConversationOverview HTTP {code}")
            assert_true(len(overview.get("subagents", [])) >= 1, f"{transport_name} missing subagents")
            assert_true(len(overview.get("backgroundTasks", [])) >= 1, f"{transport_name} missing backgroundTasks")
            assert_true(len(overview.get("pullRequests", [])) >= 1, f"{transport_name} missing GitHub PR pills")

            # TC-22: Multi-turn /btw Side Question
            code, btw = caller("SendSideQuestion", {"cascadeId": "cas-rate-limiter", "question": "Check mutex lock?"})
            assert_true(code == 200 and "btw" in btw.get("answer", "").lower(), f"{transport_name} SendSideQuestion failed")

            # TC-25: Customizations Hub (Skills, Rules, Agents, MCP, Plugins, Hooks)
            code, cust = caller("GetCustomizationsCatalog", {})
            assert_true(code == 200, f"{transport_name} GetCustomizationsCatalog HTTP {code}")
            assert_true(len(cust.get("mcpServers", [])) >= 1, f"{transport_name} missing MCP servers")
            assert_true(len(cust.get("plugins", [])) >= 1, f"{transport_name} missing plugins")
            assert_true(len(cust.get("hooks", [])) >= 1, f"{transport_name} missing hooks")

            # TC-28: Full-text search across conversations
            code, search = caller("SearchAllConversations", {"query": "ratelimit"})
            assert_true(code == 200 and len(search.get("trajectories", [])) >= 1, f"{transport_name} SearchAllConversations failed")

            # TC-29: Composer @ mention host workspace file search (Desktop local vs Cloud guard)
            code, ws_bare = caller("SearchWorkspaceFiles", {"query": "", "workspaceUri": "file:///Users/dev/code/ledger-svc", "limit": 20})
            assert_true(code == 200, f"{transport_name} SearchWorkspaceFiles bare HTTP {code}")
            assert_true(len(ws_bare.get("recentFiles", [])) >= 1, f"{transport_name} missing recentFiles")
            assert_true(len(ws_bare.get("files", [])) >= 1, f"{transport_name} missing workspace files")
            code, ws_kw = caller("SearchWorkspaceFiles", {"query": "ratelimit", "workspaceUri": "file:///Users/dev/code/ledger-svc", "limit": 10})
            assert_true(
                code == 200 and any(f.get("displayName") == "ratelimit.go" for f in ws_kw.get("recentFiles", []) + ws_kw.get("files", [])),
                f"{transport_name} SearchWorkspaceFiles keyword filter failed: {ws_kw}",
            )
            code, ws_cloud = caller("SearchWorkspaceFiles", {"query": "ratelimit", "workspaceUri": "cloud://demo/repo", "limit": 10})
            assert_true(
                code == 200 and not ws_cloud.get("recentFiles") and not ws_cloud.get("files"),
                f"{transport_name} SearchWorkspaceFiles cloud guard failed: {ws_cloud}",
            )

        # Direct LAN extra checks: Rich artifacts (.ipynb + .html + frontmatter .md), VCS stage/unstage/discard,
        # CancelBackgroundTask, StopSubagent, RevertToCascadeStep, GetRevertPreview, SetPermissionPreset, RestartMcpServer, Toggle/InstallPlugin
        code, arts = rpc_direct(base_url, csrf, "GetArtifactSnapshots", {"cascadeId": "cas-rate-limiter"})
        assert_true(code == 200, "GetArtifactSnapshots failed")
        kinds = {a.get("kind") for a in arts.get("artifacts", [])}
        assert_true({"implementationPlan", "jupyterNotebook", "generativeUIHTML"}.issubset(kinds), f"Missing artifact kinds: {kinds}")

        code, preview = rpc_direct(base_url, csrf, "GetRevertPreview", {"cascadeId": "cas-rate-limiter", "stepIndex": 1})
        assert_true(code == 200 and isinstance(preview.get("codeEditPreviews"), list), f"Direct LAN GetRevertPreview failed: {code} {preview}")

        for method, payload in [
            ("GitStageFile", {"filePath": "middleware/ratelimit.go"}),
            ("GitUnstageFile", {"filePath": "middleware/ratelimit.go"}),
            ("GitDiscardFile", {"filePath": "middleware/ratelimit.go"}),
            ("CancelBackgroundTask", {"taskId": "bg-vegeta-1"}),
            ("StopSubagent", {"subagentId": "sub-bench-1"}),
            ("RevertToCascadeStep", {"cascadeId": "cas-rate-limiter", "stepIndex": 1, "conversationOnly": False}),
            ("SetPermissionPreset", {"cascadeId": "cas-rate-limiter", "preset": "PERMISSION_PRESET_DEFAULT"}),
            ("RestartMcpServer", {"serverName": "postgres-dev"}),
            ("TogglePlugin", {"pluginId": "plugin-github", "isEnabled": True}),
            ("InstallPlugin", {"pluginId": "plugin-figma"}),
        ]:
            code, res = rpc_direct(base_url, csrf, method, payload)
            assert_true(code == 200 and res.get("ok") is True, f"Direct LAN {method} failed: {code} {res}")

        # Verify extended v2.33 HandleCascadeUserInteraction oneofs
        for oneof_key, oneof_val in [
            ("executeUrl", {"confirm": True, "url": "https://example.com"}),
            ("downloadUrl", {"confirm": True, "fileName": "report.pdf"}),
            ("browserUpload", {"confirm": True, "origin": "https://portal.example.com"}),
            ("workflowScript", {"confirm": True, "title": "Release Pipeline"}),
            ("mcp", {"confirm": True, "serverName": "github", "toolName": "create_pull_request"}),
        ]:
            code, res = rpc_direct(
                base_url,
                csrf,
                "HandleCascadeUserInteraction",
                {
                    "cascadeId": "cas-rate-limiter",
                    "interaction": {
                        "trajectoryId": "cas-rate-limiter",
                        "stepIndex": 6,
                        oneof_key: oneof_val,
                    },
                },
            )
            assert_true(
                code == 200 and res.get("accepted") is True and res.get("matchedOneof") == oneof_key,
                f"Interaction oneof {oneof_key} failed: {code} {res}",
            )

    print("  ✓ Direct LAN & Cloud Relay v2.33 RPC suite PASSED")


def verify_companion_bridge_module():
    print("[2/4] Verifying scripts/mac-companion-bridge.py v2.33 Git Diff & VCS helpers...")
    bridge_path = ROOT / "scripts" / "mac-companion-bridge.py"
    spec = importlib.util.spec_from_file_location("mac_companion_bridge_v233", bridge_path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    src = bridge_path.read_text(encoding="utf-8")
    for required in ("GetTurnDiff", "GitStageFile", "GitUnstageFile", "GitDiscardFile", "GitCommit", "GitPush", "GetCustomizationsCatalog", "SearchWorkspaceFiles"):
        assert_true(required in src, f"mac-companion-bridge.py missing handler {required}")

    # Verify multi-window StartCascade backend routing (never blindly pinning to backends[0])
    win_alpha = {"upstream_url": "http://127.0.0.1:41001", "ws_id": "file_Users_dev_workspace_alpha_repo", "is_hub": False}
    win_beta = {"upstream_url": "http://127.0.0.1:41002", "ws_id": "file_Users_dev_workspace_beta_repo", "is_hub": False}
    hub_backend = {"upstream_url": "http://127.0.0.1:41000", "ws_id": "", "is_hub": True}
    backends = [win_alpha, win_beta, hub_backend]

    chosen_by_proj = mod.select_backend_for_request(
        backends=backends,
        method="StartCascade",
        req_obj={"projectEnvConfig": {"projectId": "proj-beta-uuid"}},
        cascade_to_backend={},
        workspace_to_backend={},
        project_to_backend={"proj-beta-uuid": win_beta},
        projects_by_id={},
    )
    assert_true(chosen_by_proj["upstream_url"] == win_beta["upstream_url"], f"Expected beta window via project_to_backend, got {chosen_by_proj}")

    chosen_by_disk_proj = mod.select_backend_for_request(
        backends=backends,
        method="StartCascade",
        req_obj={"projectEnvConfig": {"projectId": "proj-beta-disk"}},
        cascade_to_backend={},
        workspace_to_backend={"file:///users/dev/workspace/beta-repo": win_beta},
        project_to_backend={},
        projects_by_id={"proj-beta-disk": {"workspaceUri": "file:///Users/dev/workspace/beta-repo"}},
    )
    assert_true(chosen_by_disk_proj["upstream_url"] == win_beta["upstream_url"], f"Expected beta window via projects_by_id + workspace_to_backend, got {chosen_by_disk_proj}")

    chosen_by_ws_id = mod.select_backend_for_request(
        backends=backends,
        method="StartCascade",
        req_obj={"workspaceUris": ["file:///Users/dev/workspace/beta-repo"]},
        cascade_to_backend={},
        workspace_to_backend={},
        project_to_backend={},
        projects_by_id={},
    )
    assert_true(chosen_by_ws_id["upstream_url"] == win_beta["upstream_url"], f"Expected beta window via ws_id token match, got {chosen_by_ws_id}")

    chosen_standalone = mod.select_backend_for_request(
        backends=backends,
        method="StartCascade",
        req_obj={},
        cascade_to_backend={},
        workspace_to_backend={},
        project_to_backend={},
        projects_by_id={},
    )
    assert_true(chosen_standalone["upstream_url"] == hub_backend["upstream_url"], f"Expected hub backend for No Project StartCascade, got {chosen_standalone}")

    chosen_followup = mod.select_backend_for_request(
        backends=backends,
        method="SendUserCascadeMessage",
        req_obj={"cascadeId": "cas-pinned-beta"},
        cascade_to_backend={"cas-pinned-beta": win_beta},
        workspace_to_backend={},
        project_to_backend={},
        projects_by_id={},
    )
    assert_true(chosen_followup["upstream_url"] == win_beta["upstream_url"], f"Expected follow-up RPC pinned to cascade_to_backend, got {chosen_followup}")
    print("  ✓ mac-companion-bridge.py loads cleanly with all v2.33 handlers & multi-window StartCascade routing")


def verify_swift_contracts_and_isolation():
    print("[3/4] Verifying Swift 6 AntigravityData isolation & v2.33 file/spec contracts...")
    data_dir = ROOT / "apps" / "ios" / "Packages" / "AntigravityData" / "Sources" / "AntigravityData"
    forbidden = ("import UIKit", "import WebKit", "import AVFoundation", "import Speech", "import PDFKit", "import ActivityKit", "import WidgetKit")
    for swift_file in data_dir.rglob("*.swift"):
        txt = swift_file.read_text(encoding="utf-8")
        for imp in forbidden:
            assert_true(imp not in txt, f"Forbidden import '{imp}' found in pure Swift package file {swift_file}")

    required_files = [
        "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Models/V233FeatureModels.swift",
        "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Store/SharedAppGroupBridge.swift",
        "apps/ios/Packages/AntigravityData/Tests/AntigravityDataTests/AntigravityV233Tests.swift",
        "apps/ios/App/Services/VoiceInputManager.swift",
        "apps/ios/App/Services/LiveActivityCoordinator.swift",
        "apps/ios/App/Services/NotificationCoordinator.swift",
        "apps/ios/App/ViewControllers/Cascade/ConversationOverviewSheetView.swift",
        "apps/ios/App/ViewControllers/Cascade/SideQuestionSheetView.swift",
        "apps/ios/App/ViewControllers/Cascade/SwarmBoardSheetView.swift",
        "apps/ios/App/ViewControllers/Cascade/VoiceModeSheetView.swift",
        "apps/ios/App/ViewControllers/Inspector/RichArtifactViewerSheet.swift",
        "apps/ios/App/ViewControllers/Pairing/CustomizationsSettingsView.swift",
        "scripts/sync-antigravity-docs.py",
        "scripts/run-doc-sync-agent.py",
        ".github/workflows/antigravity-doc-sync.yml",
        ".agents/skills/antigravity-doc-sync/SKILL.md",
        "docs/upstream-snapshots/manifest.json",
    ]
    for rel in required_files:
        assert_true((ROOT / rel).is_file(), f"Missing required v2.33 deliverable: {rel}")

    # Verify Share Extension never uses forbidden UIApplication.shared
    share_src = (ROOT / "apps" / "ios" / "Extensions" / "Share" / "AntigravityShareViewController.swift").read_text(encoding="utf-8")
    assert_true("UIApplication.shared" not in share_src, "AntigravityShare must not call UIApplication.shared")
    assert_true("SharedAppGroupBridge" in share_src, "AntigravityShare must use SharedAppGroupBridge")
    print(f"  ✓ Swift 6 isolation, App Extension safety, and all {len(required_files)} v2.33 deliverable contracts PASSED")


def verify_doc_sync_automation():
    import tempfile

    print("[4/4] Verifying Pure-Cloud GitHub Actions Doc-Sync automation (TC-30)...")
    res1 = subprocess.run(
        [sys.executable, str(ROOT / "scripts" / "sync-antigravity-docs.py"), "--self-test"],
        cwd=str(ROOT),
        capture_output=True,
        text=True,
    )
    assert_true(res1.returncode == 0, f"sync-antigravity-docs.py --self-test failed:\n{res1.stdout}\n{res1.stderr}")

    with tempfile.TemporaryDirectory(prefix="agy-doc-sync-test-") as tmpdir:
        tmp = Path(tmpdir)
        delta_json = tmp / "delta.json"
        delta_md = tmp / "delta.md"
        out_dir = tmp / "scaffold"
        delta_json.write_text(
            json.dumps(
                {
                    "has_changes": True,
                    "latest_version": "2.34.0",
                    "previous_version": "2.33.0",
                    "recommended_tier": "tier1",
                    "tier1_items": ["Added Gemini 4.1 Turbo model & /focus slash command"],
                    "tier2_items": [],
                    "tier3_items": [],
                    "filtered_desktop_noise": ["Fixed Windows tray icon spacing"],
                }
            ),
            encoding="utf-8",
        )
        delta_md.write_text("## v2.34.0\n- Added Gemini 4.1 Turbo model & /focus slash command\n", encoding="utf-8")

        res2 = subprocess.run(
            [
                sys.executable,
                str(ROOT / "scripts" / "run-doc-sync-agent.py"),
                "--delta-json",
                str(delta_json),
                "--delta-md",
                str(delta_md),
                "--dry-run",
                "--dry-run-out",
                str(out_dir),
            ],
            cwd=str(ROOT),
            capture_output=True,
            text=True,
        )
        assert_true(res2.returncode == 0, f"run-doc-sync-agent.py --dry-run failed:\n{res2.stdout}\n{res2.stderr}")
        triage_matches = list(out_dir.rglob("delta-triage.md"))
        assert_true(len(triage_matches) >= 1, f"Dry-run triage did not generate delta-triage.md in {out_dir}")
        assert_true(not list(out_dir.rglob("02-tech-design.md")), "Dry-run must not scaffold redundant 02-tech-design.md plans")

        # Verify non-clobbering protection for pre-existing triage summaries
        existing_dir = out_dir / "v2.33.0"
        existing_dir.mkdir(parents=True, exist_ok=True)
        sentinel = "# Existing v2.33.0 Triage — DO NOT OVERWRITE\n"
        (existing_dir / "delta-triage.md").write_text(sentinel, encoding="utf-8")
        delta_cli_json = tmp / "delta-cli.json"
        delta_cli_json.write_text(
            json.dumps(
                {
                    "previous_app_version": "v2.33.0",
                    "detected_app_version": "v2.33.0",
                    "previous_cli_version": "v1.5.11",
                    "detected_cli_version": "v1.5.12",
                    "items": [{"source": "cli_changelog", "summary": "CLI v1.5.12 streaming fix", "tier": "tier1", "rationale": "CLI update"}],
                }
            ),
            encoding="utf-8",
        )
        res3 = subprocess.run(
            [
                sys.executable,
                str(ROOT / "scripts" / "run-doc-sync-agent.py"),
                "--delta-json",
                str(delta_cli_json),
                "--delta-md",
                str(delta_md),
                "--dry-run",
                "--dry-run-out",
                str(out_dir),
            ],
            cwd=str(ROOT),
            capture_output=True,
            text=True,
        )
        assert_true(res3.returncode == 0, f"Non-clobbering dry-run failed:\n{res3.stdout}\n{res3.stderr}")
        assert_true(
            (existing_dir / "delta-triage.md").read_text(encoding="utf-8") == sentinel,
            "Existing v2.33.0 delta-triage.md was overwritten!",
        )
        assert_true(
            (out_dir / "v2.33.0-cli-v1.5.12" / "delta-triage.md").exists(),
            "Expected non-clobbering v2.33.0-cli-v1.5.12 triage folder to be created",
        )
    print("  ✓ Doc-Sync watcher --self-test & agent --dry-run (ephemeral delta-triage.md + non-clobbering) PASSED")


def main():
    verify_direct_lan_and_cloud_relay()
    verify_companion_bridge_module()
    verify_swift_contracts_and_isolation()
    verify_doc_sync_automation()
    print("\nALL Antigravity 2.0 (v2.33.0) P0-P2 & Auto-Sync Verification Gates PASSED!")


if __name__ == "__main__":
    main()
