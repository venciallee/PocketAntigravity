#!/usr/bin/env python3
"""Zero-dependency App Store Connect REST API CLI for Pocket AGY.

Uses the same App Store Connect API Key (.p8) configured for CI signing to:
  - status : Inspect iOS App Store versions, review state, builds, and phased rollout.
  - submit : Attach the latest VALID TestFlight build, update What's New, and submit for App Review.
  - release: Trigger immediate manual release for a version in PENDING_DEVELOPER_RELEASE.
  - phased : Pause, resume, or complete (100% rollout) an active 7-day Phased Release.

Zero external Python packages required (signs ES256 JWTs via system `openssl`).
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

ASC_API_BASE = "https://api.appstoreconnect.apple.com"
DEFAULT_BUNDLE_ID = "com.thousandtimes.pocketagy"
EDITABLE_STATES = {
    "PREPARE_FOR_SUBMISSION",
    "DEVELOPER_REJECTED",
    "REJECTED",
    "METADATA_REJECTED",
    "INVALID_BINARY",
}


def b64url_encode(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def der_ecdsa_to_raw_rs(der: bytes, coord_size: int = 32) -> bytes:
    """Convert ASN.1 DER ECDSA signature (SEQUENCE { INTEGER r, INTEGER s }) to raw R||S."""
    idx = 0
    if len(der) < 8 or der[idx] != 0x30:
        raise ValueError("Invalid ASN.1 DER signature: missing SEQUENCE tag")
    idx += 1
    seq_len = der[idx]
    idx += 1
    if seq_len & 0x80:
        nbytes = seq_len & 0x7F
        seq_len = int.from_bytes(der[idx : idx + nbytes], "big")
        idx += nbytes

    def read_int(pos: int) -> tuple[bytes, int]:
        if pos >= len(der) or der[pos] != 0x02:
            raise ValueError("Invalid ASN.1 DER signature: missing INTEGER tag")
        pos += 1
        ilen = der[pos]
        pos += 1
        if ilen & 0x80:
            nbytes = ilen & 0x7F
            ilen = int.from_bytes(der[pos : pos + nbytes], "big")
            pos += nbytes
        raw = der[pos : pos + ilen]
        pos += ilen
        raw = raw.lstrip(b"\x00")
        if len(raw) > coord_size:
            raise ValueError(f"ECDSA coordinate exceeds {coord_size} bytes")
        return raw.rjust(coord_size, b"\x00"), pos

    r, idx = read_int(idx)
    s, idx = read_int(idx)
    return r + s


def generate_asc_jwt(key_path: Path, key_id: str, issuer_id: str, ttl_seconds: int = 900) -> str:
    """Generate an App Store Connect ES256 JWT using system openssl."""
    now = int(time.time())
    header = {"alg": "ES256", "kid": key_id, "typ": "JWT"}
    payload = {
        "iss": issuer_id,
        "iat": now,
        "exp": now + ttl_seconds,
        "aud": "appstoreconnect-v1",
    }
    signing_input = (
        f"{b64url_encode(json.dumps(header, separators=(',', ':')).encode('utf-8'))}."
        f"{b64url_encode(json.dumps(payload, separators=(',', ':')).encode('utf-8'))}"
    ).encode("ascii")

    proc = subprocess.run(
        ["openssl", "dgst", "-sha256", "-sign", str(key_path)],
        input=signing_input,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"openssl ES256 signing failed: {proc.stderr.decode('utf-8', 'ignore').strip()}")
    raw_sig = der_ecdsa_to_raw_rs(proc.stdout, coord_size=32)
    return f"{signing_input.decode('ascii')}.{b64url_encode(raw_sig)}"


class AscClient:
    def __init__(self, key_path: Path, key_id: str, issuer_id: str) -> None:
        self.key_path = key_path
        self.key_id = key_id
        self.issuer_id = issuer_id
        self._token = ""
        self._token_exp = 0.0

    def _get_token(self) -> str:
        if not self._token or time.time() >= self._token_exp - 60:
            self._token = generate_asc_jwt(self.key_path, self.key_id, self.issuer_id)
            self._token_exp = time.time() + 900
        return self._token

    def request(
        self,
        method: str,
        path: str,
        params: dict[str, str] | None = None,
        body: dict[str, Any] | None = None,
    ) -> dict[str, Any]:
        url = f"{ASC_API_BASE}{path}"
        if params:
            url = f"{url}?{urllib.parse.urlencode(params)}"
        data = json.dumps(body).encode("utf-8") if body is not None else None
        headers = {
            "Authorization": f"Bearer {self._get_token()}",
            "Accept": "application/json",
        }
        if data is not None:
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                raw = resp.read().decode("utf-8")
                return json.loads(raw) if raw.strip() else {}
        except urllib.error.HTTPError as exc:
            err_body = exc.read().decode("utf-8", "ignore")
            raise RuntimeError(f"ASC API {method} {path} failed ({exc.code}): {err_body}") from exc

    def find_app(self, bundle_id: str) -> dict[str, Any]:
        resp = self.request("GET", "/v1/apps", params={"filter[bundleId]": bundle_id})
        apps = resp.get("data") or []
        if not apps:
            raise RuntimeError(f"App not found in App Store Connect for bundleId={bundle_id!r}")
        return apps[0]

    def list_ios_versions(self, app_id: str, limit: int = 10) -> list[dict[str, Any]]:
        resp = self.request(
            "GET",
            f"/v1/apps/{app_id}/appStoreVersions",
            params={
                "filter[platform]": "IOS",
                "limit": str(limit),
                "include": "build,appStoreVersionPhasedRelease",
            },
        )
        included_by_key = {
            (item.get("type"), item.get("id")): item for item in (resp.get("included") or [])
        }
        versions: list[dict[str, Any]] = []
        for ver in resp.get("data") or []:
            rel = ver.get("relationships") or {}
            build_ref = (rel.get("build") or {}).get("data")
            pr_ref = (rel.get("appStoreVersionPhasedRelease") or {}).get("data")
            ver["_build"] = included_by_key.get((build_ref["type"], build_ref["id"])) if build_ref else None
            ver["_phasedRelease"] = included_by_key.get((pr_ref["type"], pr_ref["id"])) if pr_ref else None
            versions.append(ver)
        return versions

    def list_recent_builds(self, app_id: str, limit: int = 10) -> list[dict[str, Any]]:
        resp = self.request(
            "GET",
            "/v1/builds",
            params={
                "filter[app]": app_id,
                "sort": "-uploadedDate",
                "limit": str(limit),
            },
        )
        return resp.get("data") or []


def write_summary(lines: list[str], summary_path: str | None) -> None:
    text = "\n".join(lines).rstrip() + "\n"
    print(text, end="")
    if summary_path:
        Path(summary_path).parent.mkdir(parents=True, exist_ok=True)
        with Path(summary_path).open("a", encoding="utf-8") as fp:
            fp.write(text)


def read_repo_version() -> str:
    vfile = Path(__file__).resolve().parent.parent / "VERSION"
    if vfile.is_file():
        return vfile.read_text(encoding="utf-8").strip()
    return "0.0.1"


def cmd_status(client: AscClient, args: argparse.Namespace) -> int:
    app = client.find_app(args.bundle_id)
    app_id = app["id"]
    app_name = (app.get("attributes") or {}).get("name", args.bundle_id)
    versions = client.list_ios_versions(app_id, limit=8)
    builds = client.list_recent_builds(app_id, limit=6)

    lines = [
        f"## App Store Connect Status — {app_name} (`{args.bundle_id}`)",
        "",
        "### iOS App Store Versions",
        "| Version | State | Release Type | Attached Build | Phased Release |",
        "| :--- | :--- | :--- | :--- | :--- |",
    ]
    for ver in versions:
        attr = ver.get("attributes") or {}
        b_attr = (ver.get("_build") or {}).get("attributes") or {}
        pr_attr = (ver.get("_phasedRelease") or {}).get("attributes") or {}
        pr_str = (
            f"{pr_attr.get('phasedReleaseState')} (Day {pr_attr.get('currentDayNumber', '-')})"
            if pr_attr
            else "Off"
        )
        lines.append(
            f"| `{attr.get('versionString', '?')}` | **{attr.get('appStoreState', '?')}** "
            f"| {attr.get('releaseType', '?')} | {b_attr.get('version', '-')} | {pr_str} |"
        )

    lines += [
        "",
        "### Latest TestFlight Builds",
        "| Build | Processing State | Expired | Uploaded |",
        "| :--- | :--- | :--- | :--- |",
    ]
    for b in builds:
        attr = b.get("attributes") or {}
        lines.append(
            f"| `{attr.get('version', '?')}` | {attr.get('processingState', '?')} "
            f"| {attr.get('expired', False)} | {attr.get('uploadedDate', '-')} |"
        )

    write_summary(lines, args.github_step_summary)
    return 0


def cmd_submit(client: AscClient, args: argparse.Namespace) -> int:
    app = client.find_app(args.bundle_id)
    app_id = app["id"]
    target_version = args.version or read_repo_version()

    builds = client.list_recent_builds(app_id, limit=20)
    chosen_build: dict[str, Any] | None = None
    for b in builds:
        attr = b.get("attributes") or {}
        if attr.get("processingState") != "VALID" or attr.get("expired"):
            continue
        if args.build_number and str(attr.get("version")) != str(args.build_number):
            continue
        chosen_build = b
        break

    if not chosen_build:
        raise RuntimeError(
            f"No VALID non-expired TestFlight build found (requested build_number={args.build_number or 'latest'})."
        )
    build_id = chosen_build["id"]
    build_ver = (chosen_build.get("attributes") or {}).get("version")

    versions = client.list_ios_versions(app_id, limit=10)
    target_ver_obj = next(
        (
            v
            for v in versions
            if (v.get("attributes") or {}).get("versionString") == target_version
            and (v.get("attributes") or {}).get("appStoreState") in EDITABLE_STATES
        ),
        None,
    )

    if args.dry_run:
        write_summary(
            [
                f"[DRY-RUN] Would submit `{args.bundle_id}` v{target_version} with build `{build_ver}` "
                f"(releaseType={args.release_type}, phasedRelease={args.phased_release})."
            ],
            args.github_step_summary,
        )
        return 0

    if target_ver_obj is None:
        created = client.request(
            "POST",
            "/v1/appStoreVersions",
            body={
                "data": {
                    "type": "appStoreVersions",
                    "attributes": {
                        "platform": "IOS",
                        "versionString": target_version,
                        "releaseType": args.release_type,
                    },
                    "relationships": {
                        "app": {"data": {"type": "apps", "id": app_id}},
                    },
                }
            },
        )
        target_ver_obj = created["data"]
    else:
        client.request(
            "PATCH",
            f"/v1/appStoreVersions/{target_ver_obj['id']}",
            body={
                "data": {
                    "type": "appStoreVersions",
                    "id": target_ver_obj["id"],
                    "attributes": {"releaseType": args.release_type},
                }
            },
        )

    ver_id = target_ver_obj["id"]

    # 1. Attach VALID build
    client.request(
        "PATCH",
        f"/v1/appStoreVersions/{ver_id}/relationships/build",
        body={"data": {"type": "builds", "id": build_id}},
    )

    # 2. Update What's New text on existing localizations (if provided)
    whats_new = args.whats_new or ""
    if not whats_new and args.whats_new_file:
        whats_new = Path(args.whats_new_file).read_text(encoding="utf-8").strip()
    if whats_new:
        locs = client.request("GET", f"/v1/appStoreVersions/{ver_id}/appStoreVersionLocalizations").get("data") or []
        for loc in locs:
            client.request(
                "PATCH",
                f"/v1/appStoreVersionLocalizations/{loc['id']}",
                body={
                    "data": {
                        "type": "appStoreVersionLocalizations",
                        "id": loc["id"],
                        "attributes": {"whatsNew": whats_new},
                    }
                },
            )

    # 3. Enable 7-day phased release if requested (updates only)
    if args.phased_release and not target_ver_obj.get("_phasedRelease"):
        client.request(
            "POST",
            "/v1/appStoreVersionPhasedReleases",
            body={
                "data": {
                    "type": "appStoreVersionPhasedReleases",
                    "attributes": {"phasedReleaseState": "INACTIVE"},
                    "relationships": {
                        "appStoreVersion": {"data": {"type": "appStoreVersions", "id": ver_id}},
                    },
                }
            },
        )

    # 4. Create Review Submission, attach version item, and submit
    submission = client.request(
        "POST",
        "/v1/reviewSubmissions",
        body={
            "data": {
                "type": "reviewSubmissions",
                "attributes": {"platform": "IOS"},
                "relationships": {
                    "app": {"data": {"type": "apps", "id": app_id}},
                },
            }
        },
    )["data"]
    sub_id = submission["id"]

    client.request(
        "POST",
        "/v1/reviewSubmissionItems",
        body={
            "data": {
                "type": "reviewSubmissionItems",
                "relationships": {
                    "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": sub_id}},
                    "appStoreVersion": {"data": {"type": "appStoreVersions", "id": ver_id}},
                },
            }
        },
    )

    client.request(
        "PATCH",
        f"/v1/reviewSubmissions/{sub_id}",
        body={
            "data": {
                "type": "reviewSubmissions",
                "id": sub_id,
                "attributes": {"submitted": True},
            }
        },
    )

    write_summary(
        [
            f"Submitted **{args.bundle_id}** v`{target_version}` (Build `{build_ver}`) to App Review.",
            f"- Release Type: `{args.release_type}`",
            f"- 7-Day Phased Release: `{args.phased_release}`",
        ],
        args.github_step_summary,
    )
    return 0


def cmd_release(client: AscClient, args: argparse.Namespace) -> int:
    app = client.find_app(args.bundle_id)
    versions = client.list_ios_versions(app["id"], limit=10)
    candidate = next(
        (
            v
            for v in versions
            if (v.get("attributes") or {}).get("appStoreState") == "PENDING_DEVELOPER_RELEASE"
            and (not args.version or (v.get("attributes") or {}).get("versionString") == args.version)
        ),
        None,
    )
    if not candidate:
        raise RuntimeError("No iOS App Store version currently in PENDING_DEVELOPER_RELEASE state.")

    ver_str = (candidate.get("attributes") or {}).get("versionString")
    if args.dry_run:
        write_summary([f"[DRY-RUN] Would release `{args.bundle_id}` v`{ver_str}` now."], args.github_step_summary)
        return 0

    client.request(
        "POST",
        "/v1/appStoreVersionReleaseRequests",
        body={
            "data": {
                "type": "appStoreVersionReleaseRequests",
                "relationships": {
                    "appStoreVersion": {"data": {"type": "appStoreVersions", "id": candidate["id"]}},
                },
            }
        },
    )
    write_summary([f"Triggered App Store manual release for **{args.bundle_id}** v`{ver_str}`."], args.github_step_summary)
    return 0


def cmd_phased(client: AscClient, args: argparse.Namespace) -> int:
    state_map = {"pause": "PAUSED", "resume": "ACTIVE", "complete": "COMPLETE"}
    target_state = state_map[args.action]

    app = client.find_app(args.bundle_id)
    versions = client.list_ios_versions(app["id"], limit=10)
    candidate = next(
        (
            v
            for v in versions
            if v.get("_phasedRelease") is not None
            and (not args.version or (v.get("attributes") or {}).get("versionString") == args.version)
        ),
        None,
    )
    if not candidate or not candidate.get("_phasedRelease"):
        raise RuntimeError("No iOS App Store version with an active/configured Phased Release found.")

    pr = candidate["_phasedRelease"]
    ver_str = (candidate.get("attributes") or {}).get("versionString")
    cur_state = (pr.get("attributes") or {}).get("phasedReleaseState")

    if args.dry_run:
        write_summary(
            [f"[DRY-RUN] Would change Phased Release for v`{ver_str}` from `{cur_state}` -> `{target_state}`."],
            args.github_step_summary,
        )
        return 0

    client.request(
        "PATCH",
        f"/v1/appStoreVersionPhasedReleases/{pr['id']}",
        body={
            "data": {
                "type": "appStoreVersionPhasedReleases",
                "id": pr["id"],
                "attributes": {"phasedReleaseState": target_state},
            }
        },
    )
    write_summary(
        [f"Updated Phased Release for **{args.bundle_id}** v`{ver_str}`: `{cur_state}` -> **{target_state}**."],
        args.github_step_summary,
    )
    return 0


def run_self_test() -> int:
    print("=== Running asc_release.py offline self-tests ===")
    with tempfile.TemporaryDirectory() as td:
        key_path = Path(td) / "ephemeral.p8"
        subprocess.run(
            ["openssl", "ecparam", "-name", "prime256v1", "-genkey", "-noout", "-out", str(key_path)],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        token = generate_asc_jwt(key_path, "TESTKEY123", "00000000-0000-0000-0000-000000000000")
        parts = token.split(".")
        assert len(parts) == 3, f"Expected 3 JWT segments, got {len(parts)}"
        header = json.loads(base64.urlsafe_b64decode(parts[0] + "=="))
        payload = json.loads(base64.urlsafe_b64decode(parts[1] + "=="))
        sig_bytes = base64.urlsafe_b64decode(parts[2] + "==")
        assert header == {"alg": "ES256", "kid": "TESTKEY123", "typ": "JWT"}, f"Bad header: {header}"
        assert payload["aud"] == "appstoreconnect-v1", f"Bad aud: {payload}"
        assert len(sig_bytes) == 64, f"Expected 64-byte raw ES256 R||S signature, got {len(sig_bytes)}"
    print("[PASS] asc_release.py ES256 JWT & DER->R||S self-tests passed!")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="App Store Connect Release Automation CLI")
    parser.add_argument("--self-test", action="store_true", help="Run offline JWT/DER self-tests")
    parser.add_argument("--bundle-id", default=os.environ.get("ASC_BUNDLE_ID", DEFAULT_BUNDLE_ID))
    parser.add_argument("--key-path", default=os.environ.get("ASC_KEY_PATH", ""))
    parser.add_argument("--key-id", default=os.environ.get("ASC_API_KEY_ID", ""))
    parser.add_argument("--issuer-id", default=os.environ.get("ASC_API_ISSUER_ID", ""))
    parser.add_argument("--github-step-summary", default=os.environ.get("GITHUB_STEP_SUMMARY", ""))

    sub = parser.add_subparsers(dest="command")

    sub.add_parser("status", help="Show iOS App Store version review states, builds, and phased rollout")

    p_submit = sub.add_parser("submit", help="Attach latest VALID build and submit for App Review")
    p_submit.add_argument("--version", default="", help="App Store version string (defaults to root VERSION)")
    p_submit.add_argument("--build-number", default="", help="Specific CFBundleVersion (defaults to latest VALID)")
    p_submit.add_argument("--whats-new", default="", help="What's New release notes text")
    p_submit.add_argument("--whats-new-file", default="", help="Path to What's New text file")
    p_submit.add_argument("--release-type", choices=["MANUAL", "AFTER_APPROVAL"], default="MANUAL")
    p_submit.add_argument("--phased-release", action="store_true", help="Enable 7-day phased rollout (updates only)")
    p_submit.add_argument("--dry-run", action="store_true")

    p_release = sub.add_parser("release", help="Release an approved version in PENDING_DEVELOPER_RELEASE")
    p_release.add_argument("--version", default="")
    p_release.add_argument("--dry-run", action="store_true")

    p_phased = sub.add_parser("phased", help="Control an active 7-day Phased Release")
    p_phased.add_argument("action", choices=["pause", "resume", "complete"])
    p_phased.add_argument("--version", default="")
    p_phased.add_argument("--dry-run", action="store_true")

    return parser


def main() -> int:
    parser = build_parser()
    args = parser.parse_args()
    if args.self_test:
        return run_self_test()
    if not args.command:
        parser.print_help()
        return 2
    if not args.key_path or not args.key_id or not args.issuer_id:
        print(
            "error: --key-path (ASC_KEY_PATH), --key-id (ASC_API_KEY_ID), and --issuer-id (ASC_API_ISSUER_ID) are required.",
            file=sys.stderr,
        )
        return 2

    client = AscClient(Path(args.key_path), args.key_id, args.issuer_id)
    if args.command == "status":
        return cmd_status(client, args)
    if args.command == "submit":
        return cmd_submit(client, args)
    if args.command == "release":
        return cmd_release(client, args)
    if args.command == "phased":
        return cmd_phased(client, args)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
