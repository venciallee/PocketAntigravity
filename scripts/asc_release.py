#!/usr/bin/env python3
"""Zero-dependency App Store Connect REST API & ExportOptions CLI for PocketIon.

Uses the same App Store Connect API Key (.p8) configured for CI signing to:
  - status         : Inspect iOS App Store versions, review state, builds, and phased rollout.
  - submit         : Attach the latest VALID TestFlight build, update What's New, and submit for App Review.
  - release        : Trigger immediate manual release for a version in PENDING_DEVELOPER_RELEASE.
  - phased         : Pause, resume, or complete (100% rollout) an active 7-day Phased Release.
  - devices        : List registered physical iOS/watchOS test devices in Apple Developer Portal.
  - register-device: Idempotently register or re-enable a physical iPhone/Watch UDID so CI can sign
                     directly installable Development (Debug) and Ad Hoc (Release) .ipa artifacts.
  - export-options : Generate a validated ExportOptions.plist for development-ipa, ad-hoc-ipa, or testflight.

Zero external Python packages required (signs ES256 JWTs via system `openssl`).
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import plistlib
import re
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
DEFAULT_BUNDLE_ID = "com.thousandtimes.pocketion"
TEAM_ID_RE = re.compile(r"^[A-Z0-9]{10}$")
DEVICE_UDID_RE = re.compile(r"^[0-9A-Fa-f]{8}-[0-9A-Fa-f]{16}$|^[0-9A-Fa-f]{40}$|^[0-9A-Fa-f-]{24,64}$")
SUPPORTED_EXPORT_CHANNELS = ("development-ipa", "ad-hoc-ipa", "testflight")
SUPPORTED_BUILD_CONFIGS = ("Debug", "Release")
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


def validate_device_udid(raw_udid: str) -> str:
    cleaned = raw_udid.strip()
    if not cleaned or not DEVICE_UDID_RE.fullmatch(cleaned):
        raise ValueError(
            f"Invalid Apple device UDID {raw_udid!r}. Expected 24-64 hex/hyphen characters "
            "(e.g. 00008130-001A2B3C4D5E6F70)."
        )
    return cleaned.upper() if "-" in cleaned else cleaned


def mask_udid(udid: str) -> str:
    cleaned = udid.strip()
    if len(cleaned) <= 12:
        return "***"
    return f"{cleaned[:6]}...{cleaned[-4:]}"


def build_export_options_dict(
    team_id: str,
    channel: str,
    build_config: str = "Release",
) -> dict[str, Any]:
    norm_team = team_id.strip().upper()
    if not TEAM_ID_RE.fullmatch(norm_team):
        raise ValueError(f"Invalid 10-character Apple Team ID: {team_id!r}")
    if channel not in SUPPORTED_EXPORT_CHANNELS:
        raise ValueError(f"Unsupported export channel {channel!r}; expected one of {SUPPORTED_EXPORT_CHANNELS}")
    if build_config not in SUPPORTED_BUILD_CONFIGS:
        raise ValueError(f"Unsupported build configuration {build_config!r}; expected Debug or Release")

    if channel == "testflight":
        if build_config != "Release":
            raise ValueError("TestFlight / App Store Connect distribution requires Release build configuration")
        return {
            "destination": "export",
            "manageAppVersionAndBuildNumber": False,
            "method": "app-store-connect",
            "signingStyle": "automatic",
            "stripSwiftSymbols": True,
            "teamID": norm_team,
            "uploadSymbols": True,
        }

    if channel == "ad-hoc-ipa":
        return {
            "compileBitcode": False,
            "destination": "export",
            "manageAppVersionAndBuildNumber": False,
            "method": "release-testing",
            "signingStyle": "automatic",
            "stripSwiftSymbols": build_config == "Release",
            "teamID": norm_team,
        }

    # development-ipa: Cloud-Managed Apple Development cert + Development profile (`get-task-allow = true`)
    return {
        "compileBitcode": False,
        "destination": "export",
        "manageAppVersionAndBuildNumber": False,
        "method": "debugging",
        "signingStyle": "automatic",
        "stripSwiftSymbols": False,
        "teamID": norm_team,
    }


def write_export_options_plist(
    out_path: Path,
    team_id: str,
    channel: str,
    build_config: str = "Release",
) -> dict[str, Any]:
    payload = build_export_options_dict(team_id=team_id, channel=channel, build_config=build_config)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with out_path.open("wb") as fp:
        plistlib.dump(payload, fp, sort_keys=True)
    return payload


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

    def list_devices(self, platform: str | None = "IOS", limit: int = 100) -> list[dict[str, Any]]:
        params: dict[str, str] = {"limit": str(limit)}
        if platform and platform.upper() != "ALL":
            params["filter[platform]"] = platform.upper()
        resp = self.request("GET", "/v1/devices", params=params)
        return resp.get("data") or []

    def ensure_device_registered(
        self,
        udid: str,
        name: str = "PocketIon Dev iPhone",
        platform: str = "IOS",
        dry_run: bool = False,
    ) -> tuple[str, dict[str, Any]]:
        norm_udid = validate_device_udid(udid)
        norm_name = (name or "PocketIon Dev iPhone").strip() or "PocketIon Dev iPhone"
        norm_platform = (platform or "IOS").strip().upper()

        resp = self.request("GET", "/v1/devices", params={"filter[udid]": norm_udid, "limit": "10"})
        matches = [
            d
            for d in (resp.get("data") or [])
            if str((d.get("attributes") or {}).get("udid") or "").strip().lower() == norm_udid.lower()
        ]
        if matches:
            existing = matches[0]
            attr = existing.get("attributes") or {}
            if str(attr.get("status") or "").upper() == "ENABLED":
                return "already_enabled", existing
            if dry_run:
                return "would_reenable", existing
            updated = self.request(
                "PATCH",
                f"/v1/devices/{existing['id']}",
                body={
                    "data": {
                        "type": "devices",
                        "id": existing["id"],
                        "attributes": {
                            "name": norm_name,
                            "status": "ENABLED",
                        },
                    }
                },
            )
            return "reenabled", updated.get("data") or existing

        if dry_run:
            return (
                "would_create",
                {
                    "id": "dry-run",
                    "attributes": {
                        "name": norm_name,
                        "platform": norm_platform,
                        "status": "ENABLED",
                        "udid": norm_udid,
                    },
                },
            )

        created = self.request(
            "POST",
            "/v1/devices",
            body={
                "data": {
                    "type": "devices",
                    "attributes": {
                        "name": norm_name,
                        "platform": norm_platform,
                        "udid": norm_udid,
                    },
                }
            },
        )
        return "created", created.get("data") or {}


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


def cmd_devices(client: AscClient, args: argparse.Namespace) -> int:
    devices = client.list_devices(platform=args.platform, limit=100)
    lines = [
        f"## Apple Developer Registered Devices (`{args.platform}`)",
        "",
        f"Total registered devices returned: **{len(devices)}**",
        "",
        "| Name | Platform | Class | Model | Status | UDID (masked) |",
        "| :--- | :--- | :--- | :--- | :--- | :--- |",
    ]
    for dev in devices:
        attr = dev.get("attributes") or {}
        raw_udid = str(attr.get("udid") or "")
        lines.append(
            f"| {attr.get('name', '-')} | `{attr.get('platform', '-')}` "
            f"| {attr.get('deviceClass', '-')} | {attr.get('model', '-')} "
            f"| **{attr.get('status', '?')}** | `{mask_udid(raw_udid)}` |"
        )
    write_summary(lines, args.github_step_summary)
    return 0


def cmd_register_device(client: AscClient, args: argparse.Namespace) -> int:
    action, record = client.ensure_device_registered(
        udid=args.udid,
        name=args.name,
        platform=args.platform,
        dry_run=args.dry_run,
    )
    attr = record.get("attributes") or {}
    masked = mask_udid(str(attr.get("udid") or args.udid))
    dev_name = attr.get("name") or args.name
    status_label = {
        "already_enabled": "already registered & ENABLED",
        "reenabled": "re-enabled (ENABLED)",
        "created": "newly registered & ENABLED",
        "would_reenable": "[DRY-RUN] would re-enable",
        "would_create": "[DRY-RUN] would register",
    }.get(action, action)
    write_summary(
        [
            f"Device **{dev_name}** (`{masked}`, platform=`{args.platform}`): **{status_label}**.",
        ],
        args.github_step_summary,
    )
    return 0


def cmd_export_options(args: argparse.Namespace) -> int:
    out_path = Path(args.output)
    payload = write_export_options_plist(
        out_path=out_path,
        team_id=args.team_id,
        channel=args.channel,
        build_config=args.build_config,
    )
    print(
        f"Wrote ExportOptions.plist ({out_path}): channel={args.channel}, "
        f"config={args.build_config}, method={payload['method']}"
    )
    return 0


def run_self_test() -> int:
    print("=== Running asc_release.py offline self-tests ===")
    with tempfile.TemporaryDirectory() as td:
        td_path = Path(td)
        key_path = td_path / "ephemeral.p8"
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

        # ExportOptions.plist generation across Debug / Release and all 3 distribution channels
        dev_plist = td_path / "ExportOptions-dev.plist"
        dev_dict = write_export_options_plist(dev_plist, "AB12CD34EF", "development-ipa", "Debug")
        assert dev_dict["method"] == "debugging" and dev_dict["stripSwiftSymbols"] is False
        assert plistlib.loads(dev_plist.read_bytes())["teamID"] == "AB12CD34EF"

        adhoc_plist = td_path / "ExportOptions-adhoc.plist"
        adhoc_dict = write_export_options_plist(adhoc_plist, "AB12CD34EF", "ad-hoc-ipa", "Release")
        assert adhoc_dict["method"] == "release-testing" and adhoc_dict["stripSwiftSymbols"] is True

        tf_plist = td_path / "ExportOptions-tf.plist"
        tf_dict = write_export_options_plist(tf_plist, "AB12CD34EF", "testflight", "Release")
        assert tf_dict["method"] == "app-store-connect" and tf_dict["uploadSymbols"] is True

        try:
            write_export_options_plist(td_path / "bad.plist", "AB12CD34EF", "testflight", "Debug")
            raise AssertionError("Expected TestFlight + Debug combination to be rejected")
        except ValueError:
            pass

        # Device UDID validation, masking & idempotent registration state machine
        sample_udid = "00008130-001a2b3c4d5e6f70"
        assert validate_device_udid(sample_udid) == "00008130-001A2B3C4D5E6F70"
        assert mask_udid("00008130-001A2B3C4D5E6F70") == "000081...6F70"

        class FakeAscClient(AscClient):
            def __init__(self) -> None:
                super().__init__(key_path, "TESTKEY123", "00000000-0000-0000-0000-000000000000")
                self.store: list[dict[str, Any]] = []

            def request(
                self,
                method: str,
                path: str,
                params: dict[str, str] | None = None,
                body: dict[str, Any] | None = None,
            ) -> dict[str, Any]:
                if method == "GET" and path == "/v1/devices":
                    return {"data": list(self.store)}
                if method == "POST" and path == "/v1/devices":
                    attr = ((body or {}).get("data") or {}).get("attributes") or {}
                    rec = {
                        "id": "dev-1",
                        "type": "devices",
                        "attributes": {
                            "name": attr["name"],
                            "platform": attr["platform"],
                            "udid": attr["udid"],
                            "status": "ENABLED",
                        },
                    }
                    self.store.append(rec)
                    return {"data": rec}
                if method == "PATCH" and path.startswith("/v1/devices/"):
                    attr = ((body or {}).get("data") or {}).get("attributes") or {}
                    self.store[0]["attributes"].update(attr)
                    return {"data": self.store[0]}
                raise AssertionError(f"Unexpected call: {method} {path}")

        fake = FakeAscClient()
        act1, _ = fake.ensure_device_registered(sample_udid, "My iPhone")
        assert act1 == "created", f"Expected created, got {act1}"
        act2, _ = fake.ensure_device_registered(sample_udid, "My iPhone")
        assert act2 == "already_enabled", f"Expected already_enabled, got {act2}"
        fake.store[0]["attributes"]["status"] = "DISABLED"
        act3, _ = fake.ensure_device_registered(sample_udid, "My iPhone")
        assert act3 == "reenabled" and fake.store[0]["attributes"]["status"] == "ENABLED"

    print("[PASS] asc_release.py ES256 JWT, ExportOptions & device registration self-tests passed!")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="App Store Connect & iOS Cloud Signing CLI")
    parser.add_argument("--self-test", action="store_true", help="Run offline JWT/ExportOptions/device self-tests")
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

    p_devices = sub.add_parser("devices", help="List registered physical devices in Apple Developer Portal")
    p_devices.add_argument("--platform", choices=["IOS", "MAC_OS", "ALL"], default="IOS")

    p_reg = sub.add_parser("register-device", help="Idempotently register or re-enable a physical device UDID")
    p_reg.add_argument("--udid", required=True, help="Physical iPhone/iPad/Watch UDID")
    p_reg.add_argument("--name", default="PocketIon Dev iPhone", help="Human-readable device label")
    p_reg.add_argument("--platform", choices=["IOS", "MAC_OS"], default="IOS")
    p_reg.add_argument("--dry-run", action="store_true")

    p_exp = sub.add_parser("export-options", help="Generate ExportOptions.plist offline without API credentials")
    p_exp.add_argument("--output", required=True, help="Destination ExportOptions.plist path")
    p_exp.add_argument("--team-id", required=True, help="10-char Apple Developer Team ID")
    p_exp.add_argument("--channel", choices=list(SUPPORTED_EXPORT_CHANNELS), required=True)
    p_exp.add_argument("--build-config", choices=list(SUPPORTED_BUILD_CONFIGS), default="Release")

    return parser


def main() -> int:
    parser = build_parser()
    args = parser.parse_args()
    if args.self_test:
        return run_self_test()
    if not args.command:
        parser.print_help()
        return 2
    if args.command == "export-options":
        return cmd_export_options(args)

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
    if args.command == "devices":
        return cmd_devices(client, args)
    if args.command == "register-device":
        return cmd_register_device(client, args)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
