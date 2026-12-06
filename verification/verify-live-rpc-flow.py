#!/usr/bin/env python3
"""End-to-End Live Connect-RPC Flow Verifier (`verification/verify-live-rpc-flow.py`).

Verifies the exact protocol lifecycle used by `AntigravityRPCClient.swift` & `AntigravitySessionStore.swift`:
  1. Login / Authentication (`x-codeium-csrf-token` 401 rejection + 200 handshake on `GetWorkspaceInfos` & `GetAllCascadeTrajectories`)
  2. Session Creation (`StartCascade` -> returns `cascadeId` & registers in `trajectorySummaries`)
  3. Sending Messages (`SendUserCascadeMessage` with `items`, `@file` context mentions, `cascadeConfig`)
  4. Trajectory Step Retrieval (`GetCascadeTrajectorySteps` JSON `<600` steps & Binary `application/proto` `>600` steps)
  5. Face ID Command Gate (`HandleCascadeUserInteraction` 403 without biometric flag -> 200 with `faceIdVerified: true`)
  6. 5-Byte Connect Streaming Envelope (`JetboxSubscribeToSummaries`)

Usage:
  # Self-contained E2E run (spins up local bridge automatically):
  python3 verification/verify-live-rpc-flow.py

  # Against a live Mac running `python3 scripts/mac-companion-bridge.py`:
  python3 verification/verify-live-rpc-flow.py --url http://192.168.1.20:8787 --csrf <token>
"""

import argparse
import importlib.util
import json
import secrets
import ssl
import struct
import sys
import threading
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SERVICE_PREFIX = "/exa.language_server_pb.LanguageServerService/"


def load_bridge_module():
    bridge_path = ROOT / "scripts" / "mac-companion-bridge.py"
    spec = importlib.util.spec_from_file_location("mac_companion_bridge", bridge_path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


import time
import urllib.parse


def make_unverified_ssl_context() -> ssl.SSLContext:
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    return ctx


def urlopen_direct(req: urllib.request.Request, timeout: float = 15.0):
    parsed = urllib.parse.urlparse(req.full_url)
    host = (parsed.hostname or "").lower()
    handlers = []
    if host in ("127.0.0.1", "localhost", "::1"):
        handlers.append(urllib.request.ProxyHandler({}))
    if parsed.scheme == "https":
        handlers.append(urllib.request.HTTPSHandler(context=make_unverified_ssl_context()))
    opener = urllib.request.build_opener(*handlers)
    return opener.open(req, timeout=timeout)


def call_rpc_json(base_url: str, method: str, body: dict, csrf_token: str = None):
    url = f"{base_url.rstrip('/')}{SERVICE_PREFIX}{method}"
    headers = {
        "Content-Type": "application/json",
        "Connect-Protocol-Version": "1",
    }
    if csrf_token is not None:
        headers["x-codeium-csrf-token"] = csrf_token
    req = urllib.request.Request(
        url,
        data=json.dumps(body).encode("utf-8"),
        method="POST",
        headers=headers,
    )
    last_err = None
    for attempt in range(16):
        try:
            with urlopen_direct(req, timeout=15) as resp:
                raw = resp.read()
                return resp.status, json.loads(raw.decode("utf-8")) if raw else {}
        except urllib.error.HTTPError as e:
            raw = e.read()
            try:
                parsed = json.loads(raw.decode("utf-8"))
            except Exception:
                parsed = {"raw": raw.decode("utf-8", errors="replace")}
            return e.code, parsed
        except urllib.error.URLError as e:
            last_err = e
            if isinstance(getattr(e, "reason", None), ConnectionRefusedError) and attempt < 15:
                time.sleep(0.5)
                continue
            raise
    raise last_err


def run_flow(base_url: str, csrf_token: str, live_external: bool = False, read_only: bool = False):
    print(f"[*] Target Backend : {base_url}", flush=True)

    # 1. Auth Gate & Login Handshake
    bad_status, _ = call_rpc_json(base_url, "GetWorkspaceInfos", {}, csrf_token="invalid-token")
    assert bad_status in (401, 403), f"Expected 401/403 with invalid token, got {bad_status}"
    print(f"  [PASS] 1a. Auth Gate rejected invalid CSRF token ({bad_status})", flush=True)

    ws_status, ws_res = call_rpc_json(base_url, "GetWorkspaceInfos", {}, csrf_token=csrf_token)
    assert ws_status == 200, f"GetWorkspaceInfos failed: {ws_status} {ws_res}"
    workspaces = ws_res.get("workspaces") or ws_res.get("workspaceInfos") or []
    first_ws = workspaces[0] if workspaces else {}
    ws_uri = (
        first_ws.get("workspaceUri")
        or first_ws.get("workspaceFolderAbsoluteUri")
        or "file:///workspace"
    )
    print(f"  [PASS] 1b. Login Handshake (`GetWorkspaceInfos`) -> {len(workspaces)} workspace(s), primary={ws_uri}")

    if read_only:
        list_status, list_res = call_rpc_json(base_url, "GetAllCascadeTrajectories", {}, csrf_token=csrf_token)
        assert list_status == 200, f"GetAllCascadeTrajectories failed: {list_status} {list_res}"
        summary_map = list_res.get("trajectorySummaries") or {}
        traj_list = list_res.get("trajectories") or []
        total_sessions = len(summary_map) if summary_map else len(traj_list)
        print(f"  [PASS] 2.  Synced Live Desktop Sessions (`GetAllCascadeTrajectories` read-only) -> {total_sessions} trajectory record(s)", flush=True)
        sample_cid = next((cid for cid, v in summary_map.items() if (v or {}).get("stepCount", 0) > 0), None)
        if sample_cid:
            st_code, st_res = call_rpc_json(
                base_url,
                "GetCascadeTrajectorySteps",
                {"cascadeId": sample_cid, "startIndex": 0, "endIndex": 20},
                csrf_token=csrf_token,
            )
            assert st_code == 200
            print(f"  [PASS] 3.  Synced Real Trajectory Steps (`GetCascadeTrajectorySteps` for {sample_cid}) -> {len(st_res.get('steps', []))} step(s)", flush=True)
        print("\nALL LIVE CONNECT-RPC FLOW CHECKS PASSED (READ-ONLY DESKTOP MODE).", flush=True)
        return

    # 2. Create Session (`StartCascade`)
    sc_status, sc_res = call_rpc_json(
        base_url,
        "StartCascade",
        {
            "metadata": {"ideName": "antigravity-ios", "ideVersion": "2.0.0"},
            "workspaceUris": [ws_uri],
            "modelId": "MODEL_PLACEHOLDER_M26",
        },
        csrf_token=csrf_token,
    )
    assert sc_status == 200 and sc_res.get("cascadeId"), f"StartCascade failed: {sc_status} {sc_res}"
    cascade_id = sc_res["cascadeId"]
    print(f"  [PASS] 2.  Create Session (`StartCascade`) -> cascadeId={cascade_id}")

    # 3. Send Message (`SendUserCascadeMessage`) + Confirm Summary & Trajectory Steps
    msg_payload = {
        "cascadeId": cascade_id,
        "items": [
            {"text": "Reply in one short sentence confirming iOS Connect-RPC handshake."},
            {
                "item": {
                    "file": {
                        "absoluteUri": f"{ws_uri}/apps/ios/Packages/AntigravityData/Package.swift",
                        "label": "@Package.swift",
                    }
                }
            },
        ],
        "userResponse": "Reply in one short sentence confirming iOS Connect-RPC handshake.",
        "metadata": {"ideName": "antigravity-ios", "ideVersion": "2.0.0"},
        "cascadeConfig": {
            "plannerConfig": {
                "conversational": {"plannerMode": "CONVERSATIONAL_PLANNER_MODE_DEFAULT"},
                "requestedModel": {"model": "MODEL_PLACEHOLDER_M26"},
            }
        },
    }
    send_status, send_res = call_rpc_json(base_url, "SendUserCascadeMessage", msg_payload, csrf_token=csrf_token)
    assert send_status == 200, f"SendUserCascadeMessage failed: {send_status} {send_res}"
    print(f"  [PASS] 3a. Sent Message (`SendUserCascadeMessage`) to {cascade_id}")

    in_map = False
    in_arr = False
    for _ in range(6):
        list_status, list_res = call_rpc_json(base_url, "GetAllCascadeTrajectories", {}, csrf_token=csrf_token)
        assert list_status == 200
        in_map = cascade_id in (list_res.get("trajectorySummaries") or {})
        in_arr = any(t.get("cascadeId") == cascade_id for t in (list_res.get("trajectories") or []))
        if in_map or in_arr:
            break
        time.sleep(0.25)
    assert in_map or in_arr, "Newly created cascadeId not found in GetAllCascadeTrajectories"
    print(f"  [PASS] 3b. Session confirmed in `GetAllCascadeTrajectories` (trajectorySummaries={in_map})", flush=True)

    steps = []
    for _ in range(8):
        steps_status, steps_res = call_rpc_json(
            base_url,
            "GetCascadeTrajectorySteps",
            {"cascadeId": cascade_id, "startIndex": 0, "endIndex": 50},
            csrf_token=csrf_token,
        )
        assert steps_status == 200, f"GetCascadeTrajectorySteps failed: {steps_status}"
        steps = steps_res.get("steps", [])
        if len(steps) >= 1:
            break
        time.sleep(0.25)
    assert len(steps) >= 1, f"Expected >=1 trajectory steps after sending message, got {len(steps)}"
    print(f"  [PASS] 3c. Synced Trajectory (`GetCascadeTrajectorySteps` JSON) -> {len(steps)} step(s) returned", flush=True)

    if not live_external:
        # 4. Trigger WAITING command & verify Face ID Interaction Gate
        call_rpc_json(
            base_url,
            "SendUserCascadeMessage",
            {"cascadeId": cascade_id, "userResponse": "Please run_command vegeta benchmark"},
            csrf_token=csrf_token,
        )
        _, wait_steps_res = call_rpc_json(
            base_url,
            "GetCascadeTrajectorySteps",
            {"cascadeId": cascade_id, "startIndex": 0, "endIndex": 50},
            csrf_token=csrf_token,
        )
        waiting = [s for s in wait_steps_res.get("steps", []) if s.get("status") == "CORTEX_STEP_STATUS_WAITING"]
        assert waiting, "Expected a WAITING runCommand step"
        wait_idx = waiting[-1]["stepIndex"]

        no_bio_status, _ = call_rpc_json(
            base_url,
            "HandleCascadeUserInteraction",
            {
                "interaction": {
                    "trajectoryId": cascade_id,
                    "stepIndex": wait_idx,
                    "runCommand": {
                        "confirm": True,
                        "proposedCommandLine": "go test -v ./...",
                        "submittedCommandLine": "go test -v ./...",
                        "faceIdVerified": False,
                    },
                }
            },
            csrf_token=csrf_token,
        )
        assert no_bio_status == 403, f"Expected 403 without Face ID verification, got {no_bio_status}"

        bio_status, bio_res = call_rpc_json(
            base_url,
            "HandleCascadeUserInteraction",
            {
                "interaction": {
                    "trajectoryId": cascade_id,
                    "stepIndex": wait_idx,
                    "runCommand": {
                        "confirm": True,
                        "proposedCommandLine": "go test -v ./...",
                        "submittedCommandLine": "go test -v ./...",
                        "faceIdVerified": True,
                    },
                }
            },
            csrf_token=csrf_token,
        )
        assert bio_status == 200 and bio_res.get("accepted") is True
        print("  [PASS] 4.  Face ID Approval Gate (`HandleCascadeUserInteraction` 403 -> 200 verified)", flush=True)

        # 5. Connect 5-byte Envelope Stream (`JetboxSubscribeToSummaries`)
        stream_req = urllib.request.Request(
            f"{base_url.rstrip('/')}{SERVICE_PREFIX}JetboxSubscribeToSummaries",
            data=struct.pack(">BI", 0, 2) + b"{}",
            method="POST",
            headers={
                "Content-Type": "application/connect+json",
                "Connect-Protocol-Version": "1",
                "x-codeium-csrf-token": csrf_token,
            },
        )
        with urlopen_direct(stream_req, timeout=10) as sresp:
            raw_stream = sresp.read()
        flags, frame_len = struct.unpack(">BI", raw_stream[:5])
        first_event = json.loads(raw_stream[5 : 5 + frame_len].decode("utf-8"))
        assert flags == 0 and "cascadeId" in first_event
        print(f"  [PASS] 5.  Connect 5-Byte Envelope Stream (`JetboxSubscribeToSummaries`) -> frame0={first_event['cascadeId']}", flush=True)

        # 6. Binary Protobuf >600-step fetch (`application/proto`)
        proto_req = urllib.request.Request(
            f"{base_url.rstrip('/')}{SERVICE_PREFIX}GetCascadeTrajectorySteps",
            data=b"\x0a\x10cas-live-welcome\x10\x00\x18\xdd\x04",
            method="POST",
            headers={
                "Content-Type": "application/proto",
                "Accept": "application/proto",
                "Connect-Protocol-Version": "1",
                "x-codeium-csrf-token": csrf_token,
            },
        )
        with urlopen_direct(proto_req, timeout=10) as presp:
            proto_bytes = presp.read()
        assert len(proto_bytes) > 10000
        print(f"  [PASS] 6.  Binary Protobuf `GetCascadeTrajectorySteps` (>600 steps) -> {len(proto_bytes)} bytes", flush=True)

        # 6b. Composer `@` Mention File Search (`SearchWorkspaceFiles`) + Multi-Kind `@` & `/` Send Round-Trip
        search_status, search_all = call_rpc_json(
            base_url,
            "SearchWorkspaceFiles",
            {"query": "", "workspaceUri": f"file://{ROOT}", "limit": 20},
            csrf_token=csrf_token,
        )
        assert search_status == 200, f"SearchWorkspaceFiles bare query failed: {search_status} {search_all}"
        all_found = (search_all.get("recentFiles") or []) + (search_all.get("files") or [])
        assert len(all_found) >= 1, f"Expected local workspace files from bare SearchWorkspaceFiles, got {search_all}"

        search_q_status, search_q = call_rpc_json(
            base_url,
            "SearchWorkspaceFiles",
            {"query": "README", "workspaceUri": f"file://{ROOT}", "limit": 10},
            csrf_token=csrf_token,
        )
        assert search_q_status == 200, f"SearchWorkspaceFiles keyword query failed: {search_q_status} {search_q}"
        q_found = (search_q.get("recentFiles") or []) + (search_q.get("files") or [])
        assert any("readme" in str(item.get("displayName", "")).lower() for item in q_found), (
            f"Expected README match from SearchWorkspaceFiles, got {search_q}"
        )

        cloud_search_status, cloud_search = call_rpc_json(
            base_url,
            "SearchWorkspaceFiles",
            {"query": "README", "workspaceUri": "cloud://demo/repo", "limit": 10},
            csrf_token=csrf_token,
        )
        assert cloud_search_status == 200
        assert not (cloud_search.get("recentFiles") or []) and not (cloud_search.get("files") or []), (
            f"Cloud workspace URI must never expose host files: {cloud_search}"
        )

        combo_payload = {
            "cascadeId": cascade_id,
            "userResponse": "/plan /grill-me Review auth with typed @ mentions",
            "items": [
                {"text": "/plan /grill-me Review auth with typed @ mentions"},
                {"item": {"file": {"absoluteUri": f"file://{ROOT}/README.md", "label": "@README.md"}}},
                {"item": {"mention": {"kind": "rule_mention", "targetUri": "rule://workspace/AGENTS.md", "label": "@rule:AGENTS.md"}}},
                {"item": {"mention": {"kind": "conversation_mention", "targetUri": "cas-live-welcome", "label": "@Live Welcome"}}},
                {"item": {"mention": {"kind": "plugin_mention", "targetUri": "plugin://github", "label": "@GitHub"}}},
            ],
        }
        combo_status, combo_res = call_rpc_json(base_url, "SendUserCascadeMessage", combo_payload, csrf_token=csrf_token)
        assert combo_status == 200, f"Combo @ + / SendUserCascadeMessage failed: {combo_status} {combo_res}"
        _, combo_steps_res = call_rpc_json(
            base_url,
            "GetCascadeTrajectorySteps",
            {"cascadeId": cascade_id, "startIndex": 0, "endIndex": 50},
            csrf_token=csrf_token,
        )
        combo_user_steps = [
            s for s in combo_steps_res.get("steps", [])
            if s.get("type") == "CORTEX_STEP_TYPE_USER_INPUT"
            and "/plan /grill-me" in str((s.get("userInput") or {}).get("userResponse", ""))
        ]
        assert combo_user_steps, f"Expected combo slash+mention user step in {combo_steps_res}"
        recorded_mentions = combo_user_steps[-1].get("attachedMentions") or []
        for expected_chip in ("@README.md", "@rule:AGENTS.md", "@Live Welcome", "@GitHub"):
            assert expected_chip in recorded_mentions, (
                f"Expected {expected_chip} in attachedMentions, got {recorded_mentions}"
            )
        print(
            f"  [PASS] 6b. Composer `@` & `/` E2E (`SearchWorkspaceFiles` + file/rule/conv/plugin mentions + `/plan /grill-me` round-trip)",
            flush=True,
        )

    print("\nALL LIVE CONNECT-RPC FLOW CHECKS PASSED.", flush=True)


def verify_cloud_and_offline_federation(bridge_mod):
    # 7a. Verify Cloud VM (`/home/antigravity/<owner>/<repo>`) + `v1/...` trajectory classification
    enriched_cloud = bridge_mod.enrich_summary_entry(
        "v1/default/jetski_remote_agents_3p/02268caa-6eb1-426b-a5c3-8629460e0111",
        {
            "summary": "Cloud Agent Session",
            "stepCount": 6,
            "status": "CASCADE_RUN_STATUS_RUNNING",
            "workspaces": [
                {"workspaceFolderAbsoluteUri": "file:///home/antigravity"},
                {"workspaceFolderAbsoluteUri": "file:///home/antigravity/venciallee/iOSAntigravity", "gitBranch": "main"},
            ],
        },
        {},
    )
    assert enriched_cloud.get("isCloud") is True, f"Expected isCloud=True, got {enriched_cloud}"
    assert enriched_cloud.get("workspaceUri") == "cloud://venciallee/iOSAntigravity", f"Unexpected cloud URI: {enriched_cloud}"
    assert enriched_cloud.get("projectSlug") == "iOSAntigravity", f"Unexpected projectSlug: {enriched_cloud}"

    # 7b. Verify folderless Antigravity `ReadProject` / `config/projects/*.json` Cloud project classification
    parsed_proj = bridge_mod.parse_local_project_entry(
        {
            "name": "iOSAntigravity",
            "resources": [{"repo": "venciallee/iOSAntigravity"}],
            "branch": "main",
        }
    )
    assert parsed_proj is not None and parsed_proj.get("isCloud") is True, f"Expected Cloud project, got {parsed_proj}"
    assert parsed_proj.get("workspaceUri") == "cloud://venciallee/iOSAntigravity", f"Unexpected project URI: {parsed_proj}"
    print("  [PASS] 7a. Cloud VM & folderless GitHub project classification (`cloud://venciallee/iOSAntigravity`)", flush=True)

    # 7c. Verify live proxy bridge returns HTTP 503 immediately when upstream Desktop goes offline
    upstream_csrf = f"up-csrf-{secrets.token_hex(6)}"
    upstream_srv = bridge_mod.create_bridge_server(
        bind_host="127.0.0.1",
        bind_port=0,
        bridge_csrf=upstream_csrf,
        workspace_root=str(ROOT),
    )
    up_port = upstream_srv.server_port
    up_thread = threading.Thread(target=upstream_srv.serve_forever, daemon=True)
    up_thread.start()

    proxy_csrf = f"proxy-csrf-{secrets.token_hex(6)}"
    proxy_srv = bridge_mod.create_bridge_server(
        bind_host="127.0.0.1",
        bind_port=0,
        bridge_csrf=proxy_csrf,
        upstream_url=f"http://127.0.0.1:{up_port}",
        upstream_csrf=upstream_csrf,
        workspace_root=str(ROOT),
    )
    proxy_port = proxy_srv.server_port
    proxy_thread = threading.Thread(target=proxy_srv.serve_forever, daemon=True)
    proxy_thread.start()
    proxy_base = f"http://127.0.0.1:{proxy_port}"

    try:
        st_online, _ = call_rpc_json(proxy_base, "GetAllCascadeTrajectories", {}, csrf_token=proxy_csrf)
        assert st_online == 200, f"Expected 200 while upstream Desktop is alive, got {st_online}"

        # Simulate Antigravity Desktop quitting on Mac
        upstream_srv.shutdown()
        upstream_srv.server_close()

        st_offline_traj, err_traj = call_rpc_json(proxy_base, "GetAllCascadeTrajectories", {}, csrf_token=proxy_csrf)
        st_offline_ws, _ = call_rpc_json(proxy_base, "GetWorkspaceInfos", {}, csrf_token=proxy_csrf)
        assert st_offline_traj == 503, f"Expected 503 when upstream Desktop is offline, got {st_offline_traj} ({err_traj})"
        assert st_offline_ws == 503, f"Expected 503 on GetWorkspaceInfos when upstream Desktop is offline, got {st_offline_ws}"
        print("  [PASS] 7b. Offline Host Detection (Proxy Bridge returns HTTP 503 immediately when Desktop quits)", flush=True)
    finally:
        proxy_srv.shutdown()
        proxy_srv.server_close()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default=None, help="Target Connect-RPC base URL")
    parser.add_argument("--csrf", default=None, help="x-codeium-csrf-token")
    parser.add_argument(
        "--read-only",
        action="store_true",
        help="Verify live auth + workspaces + trajectories + steps without creating a new test session",
    )
    args = parser.parse_args()

    if args.url:
        run_flow(args.url, args.csrf or "", live_external=True, read_only=args.read_only)
        return

    bridge_mod = load_bridge_module()
    csrf = f"test-csrf-{secrets.token_hex(8)}"
    server = bridge_mod.create_bridge_server(
        bind_host="127.0.0.1",
        bind_port=0,
        bridge_csrf=csrf,
        workspace_root=str(ROOT),
    )
    port = server.server_port
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        run_flow(f"http://127.0.0.1:{port}", csrf, live_external=False)
        verify_cloud_and_offline_federation(bridge_mod)
    finally:
        server.shutdown()
        server.server_close()


if __name__ == "__main__":
    main()
