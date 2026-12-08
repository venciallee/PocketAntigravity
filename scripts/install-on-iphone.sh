#!/usr/bin/env bash
# ==============================================================================
# PocketIon — Install Cloud-Signed CI IPA OR Build/Sign Locally onto Physical iPhone
#
# Zero-Personal-Cert CI IPA Modes (Recommended — uses CI Apple Developer certificate):
#   bash scripts/install-on-iphone.sh --print-udid              # Print connected iPhone UDID (for CI registration)
#   bash scripts/install-on-iphone.sh --from-ci                 # Download latest CI-signed IPA & install on iPhone
#   bash scripts/install-on-iphone.sh --from-ci --debug         # Download latest Debug CI IPA & install on iPhone
#   bash scripts/install-on-iphone.sh --from-ci --release       # Download latest Release CI IPA & install on iPhone
#   bash scripts/install-on-iphone.sh --ipa ~/Downloads/App.ipa # Install a downloaded CI-signed .ipa directly
#
# Local Xcode Build & Sign Mode:
#   bash scripts/install-on-iphone.sh
#   TEAM_ID=ABCDE12345 BUNDLE_PREFIX=com.thousandtimes.pocketion bash scripts/install-on-iphone.sh
# ==============================================================================
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

WITH_BRIDGE=0
PRINT_UDID=0
FROM_CI=0
CI_FLAVOR=""
CI_RUN_ID=""
CI_REPO="${GITHUB_REPOSITORY:-venciallee/PocketIon}"
IPA_PATH=""
SYNC_ARGS=()

usage() {
  cat <<'EOF'
Usage: bash scripts/install-on-iphone.sh [options]

Cloud-Signed CI IPA Options (No Local Certificate / No Xcode Build Needed):
  --print-udid            Print connected physical iPhone Name & UDID (paste into CI device_udid once)
  --ipa <PATH>            Install a downloaded CI-signed .ipa directly onto the connected iPhone
  --from-ci               Download the latest CI-signed IPA artifact from ios-release.yml via `gh` and install
  --debug                 With --from-ci, filter for Debug development-ipa artifacts
  --release               With --from-ci, filter for Release artifacts
  --run-id <RUN_ID>       With --from-ci, download from a specific GitHub Actions workflow run ID

Local Build Options:
  --with-bridge           Start Mac Companion Bridge after installing
  --swift-only            Skip Gradle KMP XCFramework build (pure-Swift fallback)
  --rebuild-kmp           Force rebuild KMP AntigravityShared.xcframework
  --clean                 Clean PocketIon.xcodeproj & DerivedData before building
  -h, --help              Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  arg="$1"
  case "$arg" in
    --with-bridge) WITH_BRIDGE=1 ;;
    --print-udid) PRINT_UDID=1 ;;
    --from-ci) FROM_CI=1 ;;
    --debug) CI_FLAVOR="debug" ;;
    --release) CI_FLAVOR="release" ;;
    --run-id)
      [[ $# -ge 2 ]] || { echo "[!] --run-id requires a GitHub Actions run ID" >&2; exit 2; }
      CI_RUN_ID="$2"
      shift
      ;;
    --run-id=*)
      CI_RUN_ID="${arg#*=}"
      ;;
    --ipa)
      [[ $# -ge 2 ]] || { echo "[!] --ipa requires a path to a signed .ipa file" >&2; exit 2; }
      IPA_PATH="$2"
      shift
      ;;
    --ipa=*)
      IPA_PATH="${arg#*=}"
      ;;
    --swift-only|--rebuild-kmp|--clean|--require-kmp) SYNC_ARGS+=("$arg") ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "[!] Unknown option: $arg" >&2
      usage >&2
      exit 2
      ;;
  esac
  shift
done

IPHONE_INFO_FILE="$(mktemp "${TMPDIR:-/tmp}/agy-iphone.XXXXXX")"
SIM_LIST_FILE="$(mktemp "${TMPDIR:-/tmp}/agy-sims.XXXXXX")"
DEST_INFO_FILE="$(mktemp "${TMPDIR:-/tmp}/agy-dests.XXXXXX")"
SIGN_PLAN_FILE="$(mktemp "${TMPDIR:-/tmp}/agy-signplan.XXXXXX")"
SETTINGS_JSON_FILE=""
trap 'rm -f "$IPHONE_INFO_FILE" "$SIM_LIST_FILE" "$DEST_INFO_FILE" "$SIGN_PLAN_FILE" ${SETTINGS_JSON_FILE:+"$SETTINGS_JSON_FILE"}' EXIT

# 1. Detect connected physical iPhone FIRST (excluding Xcode 26/27 DeviceHub Simulators!)
xcrun devicectl list devices --json-output "$IPHONE_INFO_FILE" >/dev/null 2>&1 || true
xcrun simctl list devices -j >"$SIM_LIST_FILE" 2>/dev/null || true

DEVICE_REPORT="$(python3 - "$IPHONE_INFO_FILE" "$SIM_LIST_FILE" <<'PY'
import json
import sys

devicectl_path, simctl_path = sys.argv[1], sys.argv[2]

sim_udids = set()
try:
    sim_data = json.load(open(simctl_path, "r", encoding="utf-8"))
    for runtime_devs in (sim_data.get("devices") or {}).values():
        for sdev in runtime_devs or []:
            u = str(sdev.get("udid") or "").strip().lower()
            if u:
                sim_udids.add(u)
except Exception:
    pass

try:
    data = json.load(open(devicectl_path, "r", encoding="utf-8"))
except Exception:
    sys.exit(0)

candidates = []
unavailable_notes = []

for dev in data.get("result", {}).get("devices", []):
    hw = dev.get("hardwareProperties") or {}
    conn = dev.get("connectionProperties") or {}
    props = dev.get("deviceProperties") or {}

    platform = str(hw.get("platform") or "")
    reality = str(hw.get("reality") or "").strip().lower()
    udid = str(hw.get("udid") or dev.get("identifier") or "").strip()
    core_id = str(dev.get("identifier") or udid).strip()
    transport = str(conn.get("transportType") or "").strip().lower()
    pairing = str(conn.get("pairingState") or "").strip().lower()
    tunnel = str(conn.get("tunnelState") or "").strip().lower()
    name = str(props.get("name") or "iPhone").strip()

    # Strictly exclude Xcode 26/27 DeviceHub Simulators (`reality == "simulated"` or present in `simctl`)
    if reality and reality != "physical":
        continue
    if udid.lower() in sim_udids or core_id.lower() in sim_udids:
        continue
    if transport in ("local", "simulated", "simulator"):
        continue
    if platform != "iOS" or not udid:
        continue

    dev_type = str(hw.get("deviceType") or hw.get("productType") or "")
    is_iphone = ("iphone" in dev_type.lower()) or ("iphone" in name.lower())

    # Note: In CoreDevice (`devicectl`), an idle USB/Wi-Fi connected physical iPhone (`available (paired)`)
    # reports `tunnelState == "disconnected"` until devicectl/xcodebuild opens the DDI tunnel on demand.
    # Only `tunnelState == "unavailable"` means the device is offline / unplugged.
    is_reachable = (pairing == "paired" and tunnel not in ("unavailable", ""))
    if is_reachable:
        is_wired = transport in ("wired", "usb")
        prio = (
            0 if is_iphone else 1,
            0 if is_wired else 1,
            0 if tunnel == "connected" else 1,
        )
        candidates.append((prio, udid, core_id, name, transport or tunnel))
    else:
        unavailable_notes.append(f"{name} (udid={udid}, pairing={pairing or 'unknown'}, tunnel={tunnel or 'unknown'})")

if candidates:
    candidates.sort(key=lambda item: item[0])
    _, udid, core_id, name, via = candidates[0]
    print(f"READY|{udid}|{core_id}|{name}|{via}")
elif unavailable_notes:
    print("UNAVAILABLE|" + "; ".join(unavailable_notes))
PY
)"

DEVICE_LINE=""
if [[ "$DEVICE_REPORT" == READY\|* ]]; then
  DEVICE_LINE="${DEVICE_REPORT#READY|}"
fi

if [[ "$PRINT_UDID" -eq 1 ]]; then
  if [[ -n "$DEVICE_LINE" ]]; then
    IFS='|' read -r P_UDID _ P_NAME P_VIA <<< "$DEVICE_LINE"
    echo "[+] Connected Physical iPhone: ${P_NAME} (via ${P_VIA})"
    echo "    UDID: ${P_UDID}"
    echo ""
    echo "    Build a Debug CI IPA covering this iPhone (registers UDID once automatically):"
    echo "      gh workflow run ios-release.yml -R ${CI_REPO} -f build_configuration=Debug -f distribution_channel=development-ipa -f device_udid=${P_UDID}"
    exit 0
  fi
  echo "[!] No reachable paired physical iPhone detected. Plug in & unlock your iPhone (trust this Mac), then re-run '--print-udid'." >&2
  if [[ "$DEVICE_REPORT" == UNAVAILABLE\|* ]]; then
    echo "    Seen offline/unpaired iOS hardware: ${DEVICE_REPORT#UNAVAILABLE|}" >&2
  fi
  exit 1
fi

# Direct CI IPA Download & Install Mode (Zero Xcode build, Zero local certificate!)
if [[ "$FROM_CI" -eq 1 || -n "$IPA_PATH" ]]; then
  if [[ -z "$DEVICE_LINE" ]]; then
    echo "[!] No reachable paired physical iPhone detected." >&2
    if [[ "$DEVICE_REPORT" == UNAVAILABLE\|* ]]; then
      echo "    Seen offline/unpaired iOS hardware: ${DEVICE_REPORT#UNAVAILABLE|}" >&2
    fi
    echo "    Please plug in & unlock your physical iPhone (enable Settings > Privacy & Security > Developer Mode), then retry." >&2
    exit 1
  fi

  IFS='|' read -r DEVICE_UDID CORE_DEVICE_ID DEVICE_NAME DEVICE_VIA <<< "$DEVICE_LINE"
  echo "[+] Detected Physical iPhone: ${DEVICE_NAME} (UDID=${DEVICE_UDID}, via=${DEVICE_VIA})"

  if [[ "$FROM_CI" -eq 1 ]]; then
    if ! command -v gh >/dev/null 2>&1; then
      echo "[!] GitHub CLI ('gh') is required for --from-ci. Install with 'brew install gh' or pass '--ipa <downloaded.ipa>'." >&2
      exit 1
    fi
    CI_DL_DIR="$ROOT_DIR/.build/ci-ipa"
    rm -rf "$CI_DL_DIR"
    mkdir -p "$CI_DL_DIR"

    if [[ -z "$CI_RUN_ID" ]]; then
      echo "[*] Searching latest completed ios-release.yml run in ${CI_REPO}..."
      CI_RUN_ID="$(gh run list -R "$CI_REPO" -w ios-release.yml --status success -L 15 --json databaseId,displayTitle,headBranch \
        | python3 -c '
import json, sys
flavor = sys.argv[1].lower()
runs = json.load(sys.stdin)
for r in runs:
    title = str(r.get("displayTitle") or "").lower()
    if flavor and flavor not in title:
        continue
    print(r["databaseId"])
    sys.exit(0)
if runs and not flavor:
    print(runs[0]["databaseId"])
' "$CI_FLAVOR")"
    fi

    if [[ -z "$CI_RUN_ID" ]]; then
      echo "[!] No successful ios-release.yml run found${CI_FLAVOR:+ matching --${CI_FLAVOR}}." >&2
      echo "    Trigger a cloud-signed Debug IPA on CI first:" >&2
      echo "      gh workflow run ios-release.yml -R ${CI_REPO} -f build_configuration=Debug -f distribution_channel=development-ipa -f device_udid=${DEVICE_UDID}" >&2
      exit 1
    fi

    echo "[*] Downloading cloud-signed IPA artifact from GitHub Actions run #${CI_RUN_ID}..."
    DL_PATTERN="pocketion-ios-*"
    if [[ -n "$CI_FLAVOR" ]]; then
      DL_PATTERN="pocketion-ios-${CI_FLAVOR}-*"
    fi
    gh run download "$CI_RUN_ID" -R "$CI_REPO" -p "$DL_PATTERN" -D "$CI_DL_DIR"
    IPA_PATH="$(find "$CI_DL_DIR" -name '*.ipa' | head -n 1 || true)"
    if [[ -z "$IPA_PATH" || ! -f "$IPA_PATH" ]]; then
      echo "[!] Run #${CI_RUN_ID} did not contain a downloadable .ipa artifact (was it an unsigned dry-run?)." >&2
      echo "    Trigger a signed IPA build with:" >&2
      echo "      gh workflow run ios-release.yml -R ${CI_REPO} -f build_configuration=Debug -f distribution_channel=development-ipa -f device_udid=${DEVICE_UDID}" >&2
      exit 1
    fi
  fi

  if [[ ! -f "$IPA_PATH" ]]; then
    echo "[!] IPA file not found: $IPA_PATH" >&2
    exit 1
  fi

  ACTUAL_BUNDLE_ID="$(python3 - "$IPA_PATH" <<'PY'
import plistlib, sys, zipfile

ipa = sys.argv[1]
try:
    with zipfile.ZipFile(ipa, "r") as zf:
        for name in zf.namelist():
            if name.startswith("Payload/") and name.endswith(".app/Info.plist") and name.count("/") == 2:
                pl = plistlib.loads(zf.read(name))
                print(pl.get("CFBundleIdentifier") or "com.thousandtimes.pocketion")
                sys.exit(0)
except Exception:
    pass
print("com.thousandtimes.pocketion")
PY
)"

  echo "[*] Installing cloud-signed IPA ($(basename "$IPA_PATH"), bundle=${ACTUAL_BUNDLE_ID}) onto ${DEVICE_NAME}..."
  INSTALL_ERR_FILE="$(mktemp "${TMPDIR:-/tmp}/agy-ipa-install.XXXXXX")"
  if ! xcrun devicectl device install app --device "$CORE_DEVICE_ID" "$IPA_PATH" 2>"$INSTALL_ERR_FILE"; then
    cat "$INSTALL_ERR_FILE" >&2
    rm -f "$INSTALL_ERR_FILE"
    echo "" >&2
    echo "[!] Installation failed. If this iPhone's UDID (${DEVICE_UDID}) was not yet registered when CI signed the IPA:" >&2
    echo "    Re-run CI once with device_udid=${DEVICE_UDID} so Apple includes your iPhone in the provisioning profile:" >&2
    echo "      gh workflow run ios-release.yml -R ${CI_REPO} -f build_configuration=Debug -f distribution_channel=development-ipa -f device_udid=${DEVICE_UDID}" >&2
    exit 1
  fi
  rm -f "$INSTALL_ERR_FILE"

  if ! xcrun devicectl device process launch --device "$CORE_DEVICE_ID" "$ACTUAL_BUNDLE_ID" >/dev/null 2>&1; then
    echo "[!] Installed on ${DEVICE_NAME}! Ensure Developer Mode is enabled on iPhone (Settings > Privacy & Security > Developer Mode), then tap PocketIon."
  fi

  echo "[PASS] Cloud-signed PocketIon (${ACTUAL_BUNDLE_ID}) installed on ${DEVICE_NAME} (zero local Xcode signing needed)!"
  if [[ "$WITH_BRIDGE" -eq 1 ]]; then
    echo "[*] Starting optional Mac Companion Bridge (--with-bridge)..."
    exec python3 -u scripts/mac-companion-bridge.py
  fi
  exit 0
fi

bash "$ROOT_DIR/scripts/sync-xcode.sh" ${SYNC_ARGS[@]+"${SYNC_ARGS[@]}"}

# 2. Build ordered list of Signing Plans: (TEAM_ID, BUNDLE_PREFIX, REASON)
#    - Auto-reads Xcode Accounts (`IDEProvisioningTeams` / `IDEProvisioningTeamByIdentifier`) via live `defaults export`
#      and prioritizes your Personal Team (`isFreeProvisioningTeam` / `(Personal Team)`) FIRST!
#    - Prevents enterprise/MDM Keychain-only certs (with no Xcode Account) from blocking Personal Team signing.
#    - Avoids shared/generic macOS username collisions (e.g. generic corp usernames -> com.<user>.* rejected by Personal Team)
#    - Reuses cached unexpired exact/wildcard `.mobileprovision` profiles covering DEVICE_UDID when available.
PROBE_UDID=""
if [[ -n "$DEVICE_LINE" ]]; then
  IFS='|' read -r PROBE_UDID _ _ _ <<< "$DEVICE_LINE"
fi

python3 - "$PROBE_UDID" "${TEAM_ID:-}" "${BUNDLE_PREFIX:-}" "$ROOT_DIR/local.signing.xcconfig" >"$SIGN_PLAN_FILE" <<'PY'
from datetime import datetime, timezone
import hashlib
import os
import plistlib
import re
import socket
import subprocess
import sys
from pathlib import Path

device_udid, env_team, env_prefix = sys.argv[1].strip(), sys.argv[2].strip(), sys.argv[3].strip()
local_xcconfig_path = Path(sys.argv[4])

saved_team = ""
saved_prefix = ""
if local_xcconfig_path.is_file():
    for raw_line in local_xcconfig_path.read_text(encoding="utf-8", errors="ignore").splitlines():
        code = raw_line.split("//", 1)[0].strip()
        if not code or "=" not in code:
            continue
        k, v = [p.strip() for p in code.split("=", 1)]
        v = v.strip().strip('"').strip("'").strip()
        if k == "DEVELOPMENT_TEAM" and re.fullmatch(r"[A-Z0-9]{10}", v.upper()):
            saved_team = v.upper()
        elif k == "ANTIGRAVITY_BUNDLE_PREFIX" and re.fullmatch(r"[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+", v):
            saved_prefix = v

# Derive a deterministic per-Mac unique prefix that never collides with corporate namespaces
hw_seed = ""
try:
    ioreg_out = subprocess.check_output(
        ["ioreg", "-rd1", "-c", "IOPlatformExpertDevice"],
        text=True,
        stderr=subprocess.DEVNULL,
    )
    m = re.search(r'"IOPlatformUUID"\s*=\s*"([^"]+)"', ioreg_out)
    if m:
        hw_seed = m.group(1)
except Exception:
    pass
if not hw_seed:
    hw_seed = f"{socket.gethostname()}:{os.path.expanduser('~')}"

mac_hash = hashlib.sha256(hw_seed.encode("utf-8")).hexdigest()[:8]
default_prefix = env_prefix or saved_prefix or f"com.thousandtimes.pocketion.dev{mac_hash}"

if env_team and env_prefix:
    print(f"{env_team}|{env_prefix}|explicit TEAM_ID & BUNDLE_PREFIX")
    sys.exit(0)

# 2a. Read signed-in Xcode Accounts & Personal Teams from live cfprefsd (`defaults export`) or Xcode plist
xcode_prefs = {}
try:
    raw_plist = subprocess.check_output(
        ["defaults", "export", "com.apple.dt.Xcode", "-"],
        stderr=subprocess.DEVNULL,
    )
    if raw_plist:
        xcode_prefs = plistlib.loads(raw_plist)
except Exception:
    pass

if not xcode_prefs:
    plist_path = Path.home() / "Library/Preferences/com.apple.dt.Xcode.plist"
    if plist_path.is_file():
        try:
            xcode_prefs = plistlib.loads(plist_path.read_bytes())
        except Exception:
            xcode_prefs = {}

active_apple_ids = set()
raw_accounts = xcode_prefs.get("DVTDeveloperAccountManagerAppleIDAccounts")
if isinstance(raw_accounts, list):
    for acc in raw_accounts:
        if isinstance(acc, dict):
            uname = str(acc.get("username") or acc.get("accountName") or "").strip().lower()
            if uname:
                active_apple_ids.add(uname)

team_meta = {}  # tid -> {"name": str, "is_personal": bool, "active_account": bool, "account": str}

def record_xcode_team(entry: dict, account_key: str = ""):
    if not isinstance(entry, dict):
        return
    tid = str(entry.get("teamID") or entry.get("teamId") or entry.get("identifier") or "").strip()
    if not re.fullmatch(r"[A-Z0-9]{10}", tid):
        return
    if env_team and tid != env_team:
        return
    tname = str(entry.get("teamName") or entry.get("name") or "").strip()
    ttype = str(entry.get("teamType") or "").strip().lower()
    is_free = bool(entry.get("isFreeProvisioningTeam"))
    is_personal = is_free or ("personal" in tname.lower()) or (ttype in ("personal", "free"))
    acct_norm = str(account_key or "").strip().lower()
    is_active = (not active_apple_ids) or (not acct_norm) or (acct_norm in active_apple_ids)

    prev = team_meta.get(tid)
    if prev is None:
        team_meta[tid] = {
            "name": tname,
            "is_personal": is_personal,
            "active_account": is_active,
            "account": str(account_key or "").strip(),
        }
    else:
        prev["is_personal"] = prev["is_personal"] or is_personal
        prev["active_account"] = prev["active_account"] or is_active
        if tname and not prev["name"]:
            prev["name"] = tname
        if account_key and not prev["account"]:
            prev["account"] = str(account_key).strip()

def walk_xcode_teams(obj, account_hint: str = ""):
    if isinstance(obj, dict):
        if any(k in obj for k in ("teamID", "teamId")):
            record_xcode_team(obj, account_hint)
        for k, v in obj.items():
            ks = str(k)
            next_hint = ks if "@" in ks else account_hint
            if isinstance(v, dict) and re.fullmatch(r"[A-Z0-9]{10}", ks) and any(
                fld in v for fld in ("teamName", "name", "isFreeProvisioningTeam", "teamType")
            ):
                merged = dict(v)
                merged.setdefault("teamID", ks)
                record_xcode_team(merged, next_hint)
            else:
                walk_xcode_teams(v, next_hint)
    elif isinstance(obj, list):
        for item in obj:
            walk_xcode_teams(item, account_hint)

for pref_key, pref_val in xcode_prefs.items():
    ks = str(pref_key)
    if ks.startswith("IDEProvisioning") or ks.startswith("DVTDeveloperAccount"):
        walk_xcode_teams(pref_val, "")

# 2b. Enumerate unlocked codesigning Team IDs from Keychain (Apple Development / iPhone Developer first)
dev_teams = []
other_teams = []
try:
    sec_out = subprocess.check_output(
        ["security", "find-identity", "-v", "-p", "codesigning"],
        text=True,
        stderr=subprocess.DEVNULL,
    )
    for line in sec_out.splitlines():
        m = re.search(r'"([^"]*\(([A-Z0-9]{10})\))"', line)
        if not m:
            continue
        label, tid = m.group(1), m.group(2)
        if env_team and tid != env_team:
            continue
        is_dev = ("Apple Development" in label) or ("iPhone Developer" in label)
        target_list = dev_teams if is_dev else other_teams
        if tid not in dev_teams and tid not in other_teams:
            target_list.append(tid)
except Exception:
    pass

# 2c. Inspect local cached Provisioning Profiles (Xcode 16/26/27 UserData + Legacy MobileDevice)
profile_dirs = [
    Path.home() / "Library/Developer/Xcode/UserData/Provisioning Profiles",
    Path.home() / "Library/MobileDevice/Provisioning Profiles",
]
now_utc = datetime.now(timezone.utc).replace(tzinfo=None)
parsed_profiles = []
for pdir in profile_dirs:
    if not pdir.is_dir():
        continue
    for mp in list(pdir.glob("*.mobileprovision")) + list(pdir.glob("*.provisionprofile")):
        try:
            raw = mp.read_bytes()
            s = raw.find(b"<?xml")
            e = raw.find(b"</plist>")
            if s < 0 or e <= s:
                continue
            pl = plistlib.loads(raw[s : e + len(b"</plist>")])
        except Exception:
            continue
        tids = pl.get("TeamIdentifier") or []
        tid = str(tids[0]).strip() if tids else ""
        if not re.fullmatch(r"[A-Z0-9]{10}", tid):
            continue
        if env_team and tid != env_team:
            continue
        tname = str(pl.get("TeamName") or "").strip()
        if "personal" in tname.lower():
            record_xcode_team({"teamID": tid, "teamName": tname, "isFreeProvisioningTeam": True}, "")
        parsed_profiles.append((tid, pl))

xcode_personal_teams = sorted(
    [tid for tid, info in team_meta.items() if info["is_personal"]],
    key=lambda t: (0 if team_meta[t]["active_account"] else 1, t),
)
xcode_other_account_teams = sorted(
    [tid for tid, info in team_meta.items() if not info["is_personal"]],
    key=lambda t: (0 if team_meta[t]["active_account"] else 1, t),
)
xcode_account_team_set = set(xcode_personal_teams) | set(xcode_other_account_teams)
keychain_only_teams = [t for t in (dev_teams + other_teams) if t not in xcode_account_team_set]

all_teams = []
if saved_team and (not env_team or env_team == saved_team):
    all_teams.append(saved_team)
for tid in (xcode_personal_teams + xcode_other_account_teams + keychain_only_teams):
    if tid not in all_teams:
        all_teams.append(tid)
if env_team and env_team not in all_teams:
    all_teams = [env_team]
if not all_teams:
    sys.exit(0)

team_active_profile_count = {t: 0 for t in all_teams}
exact_prefixes_by_team = {}  # (team, prefix) -> set of matched suffixes
wildcard_plans_by_team = {}  # team -> list[(rank, cand_prefix, reason)]
KNOWN_EXT_SUFFIXES = (
    ".watchkitapp.widgets",
    ".watchkitapp.uitests",
    ".watchkitapp",
    ".LiveActivity",
    ".Share",
    ".uitests",
)
REQUIRED_5_SUFFIXES = {"", ".LiveActivity", ".Share", ".watchkitapp", ".watchkitapp.widgets"}
REQUIRED_3_SUFFIXES = {"", ".LiveActivity", ".Share"}

for tid, pl in parsed_profiles:
    if tid not in all_teams:
        continue

    exp = pl.get("ExpirationDate")
    if isinstance(exp, datetime):
        exp_naive = exp.astimezone(timezone.utc).replace(tzinfo=None) if exp.tzinfo else exp
        if exp_naive <= now_utc:
            continue

    ent = pl.get("Entitlements") or {}
    if ent.get("get-task-allow") is not True:
        continue

    team_active_profile_count[tid] = team_active_profile_count.get(tid, 0) + 1

    prov_devs = [str(d).strip().lower() for d in (pl.get("ProvisionedDevices") or [])]
    if device_udid and device_udid.lower() not in prov_devs:
        continue

    app_id = str(ent.get("application-identifier") or "")
    if not app_id.startswith(f"{tid}."):
        continue
    pattern = app_id[len(tid) + 1 :]

    if pattern == "*":
        cand_prefix = env_prefix or default_prefix
        wildcard_plans_by_team.setdefault(tid, []).append((0, cand_prefix, "cached '*' wildcard profile"))
    elif pattern.endswith(".*"):
        ns = pattern[:-2]
        if not env_prefix:
            cand_prefix = f"{ns}.pocketion{mac_hash[:6]}"
            wildcard_plans_by_team.setdefault(tid, []).append((1, cand_prefix, f"cached '{ns}.*' wildcard profile"))
        elif env_prefix.startswith(ns + "."):
            wildcard_plans_by_team.setdefault(tid, []).append((1, env_prefix, f"cached '{ns}.*' wildcard profile"))
    else:
        matched_ext = False
        for suffix in KNOWN_EXT_SUFFIXES:
            if pattern.endswith(suffix):
                base_p = pattern[: -len(suffix)]
                if not env_prefix or env_prefix == base_p:
                    exact_prefixes_by_team.setdefault((tid, base_p), set()).add(suffix)
                matched_ext = True
                break
        if not matched_ext:
            base_p = pattern
            if not env_prefix or env_prefix == base_p:
                exact_prefixes_by_team.setdefault((tid, base_p), set()).add("")

plans = []
seen = set()

def add_plan(t: str, p: str, reason: str):
    if (t, p) not in seen:
        seen.add((t, p))
        plans.append((t, p, reason))

def describe_team(tid: str, fallback: str) -> str:
    info = team_meta.get(tid)
    if info and info.get("name"):
        return f"{fallback} · {info['name']}"
    return fallback

def enqueue_team_plans(tid: str, tier_label: str):
    # Full 5-target cached profiles first (reuses existing App IDs without touching 10-App-ID 7-day quota!)
    for (t, base_p), suffixes in exact_prefixes_by_team.items():
        if t == tid and REQUIRED_5_SUFFIXES.issubset(suffixes):
            add_plan(tid, base_p, describe_team(tid, f"{tier_label} · cached 5-target profiles"))
    for (t, base_p), suffixes in exact_prefixes_by_team.items():
        if t == tid and REQUIRED_3_SUFFIXES.issubset(suffixes):
            add_plan(tid, base_p, describe_team(tid, f"{tier_label} · cached exact profiles"))
    for _, cand_p, reason in sorted(wildcard_plans_by_team.get(tid, []), key=lambda x: x[0]):
        add_plan(tid, cand_p, describe_team(tid, f"{tier_label} · {reason}"))
    add_plan(tid, default_prefix, describe_team(tid, f"{tier_label} · Automatic Signing"))

# Priority 0: Saved machine-local signing in local.signing.xcconfig (preferring already-cached 5-target profiles if no explicit prefix saved)
if saved_team and (not env_team or env_team == saved_team):
    if env_prefix or saved_prefix:
        saved_first_prefix = env_prefix or saved_prefix
        add_plan(saved_team, saved_first_prefix, describe_team(saved_team, "Saved local.signing.xcconfig"))
    else:
        enqueue_team_plans(saved_team, "Saved Team")
        add_plan(saved_team, "com.thousandtimes.pocketion", describe_team(saved_team, "Saved local.signing.xcconfig"))

# Priority 1: Signed-in Xcode Personal Teams
for tid in xcode_personal_teams:
    enqueue_team_plans(tid, "Xcode Personal Team")

# Priority 2: Other signed-in Xcode Account Teams (paid Individual / Organization accounts)
sorted_other_xcode = sorted(
    xcode_other_account_teams,
    key=lambda t: (0 if team_meta[t]["active_account"] else 1, -team_active_profile_count.get(t, 0), t),
)
for tid in sorted_other_xcode:
    enqueue_team_plans(tid, "Xcode Account Team")

# Priority 3: Keychain-only Teams without an active Xcode Account
sorted_keychain_only = sorted(
    keychain_only_teams,
    key=lambda t: (0 if t in dev_teams else 1, -team_active_profile_count.get(t, 0)),
)
for tid in sorted_keychain_only:
    enqueue_team_plans(tid, "Keychain-only Team")

if env_team and env_team not in (xcode_personal_teams + xcode_other_account_teams + keychain_only_teams):
    enqueue_team_plans(env_team, "Explicit TEAM_ID")

for tid, cand_p, reason in plans:
    print(f"{tid}|{cand_p}|{reason}")
PY

persist_local_signing_xcconfig() {
  local target_team="$1"
  local target_prefix="$2"
  local only_if_missing="${3:-0}"
  python3 - "$ROOT_DIR/local.signing.xcconfig" "$target_team" "$target_prefix" "$only_if_missing" <<'PY'
import re
import sys
from pathlib import Path

DEFAULT_PREFIX = "com.thousandtimes.pocketion"
xcconfig_path = Path(sys.argv[1])
team_id = sys.argv[2].strip().upper()
bundle_prefix = sys.argv[3].strip()
only_if_missing = sys.argv[4] == "1"

if not re.fullmatch(r"[A-Z0-9]{10}", team_id):
    sys.exit(0)

if xcconfig_path.is_file():
    orig_lines = xcconfig_path.read_text(encoding="utf-8", errors="ignore").splitlines()
    if only_if_missing:
        for line in orig_lines:
            code = line.split("//", 1)[0].strip()
            if code.startswith("DEVELOPMENT_TEAM") and "=" in code:
                existing = code.split("=", 1)[1].strip().strip('"').strip("'")
                if re.fullmatch(r"[A-Z0-9]{10}", existing.upper()):
                    sys.exit(0)
else:
    orig_lines = [
        "// Machine-local Xcode signing overrides (gitignored; survives `git pull`, `xcodegen`, and `--clean`).",
        "// Update anytime via: bash scripts/sync-xcode.sh --team <TEAM_ID> [--bundle-prefix <PREFIX>]",
    ]

out_lines = []
replaced_team = False
replaced_prefix = False
for line in orig_lines:
    code = line.split("//", 1)[0].strip()
    if code and "=" in code:
        key = code.split("=", 1)[0].strip()
        if key == "DEVELOPMENT_TEAM":
            out_lines.append(f"DEVELOPMENT_TEAM = {team_id}")
            replaced_team = True
            continue
        if key == "ANTIGRAVITY_BUNDLE_PREFIX":
            if bundle_prefix and bundle_prefix != DEFAULT_PREFIX:
                out_lines.append(f"ANTIGRAVITY_BUNDLE_PREFIX = {bundle_prefix}")
            replaced_prefix = True
            continue
    out_lines.append(line)

if not replaced_team:
    out_lines.append(f"DEVELOPMENT_TEAM = {team_id}")
if bundle_prefix and bundle_prefix != DEFAULT_PREFIX and not replaced_prefix:
    out_lines.append(f"ANTIGRAVITY_BUNDLE_PREFIX = {bundle_prefix}")

xcconfig_path.write_text("\n".join(out_lines).rstrip() + "\n", encoding="utf-8")
PY
}

FIRST_PLAN="$(head -n 1 "$SIGN_PLAN_FILE" || true)"
if [[ -z "$FIRST_PLAN" ]]; then
  echo "[!] 未检测到 Xcode 已登录的本地证书 —— 你也可以直接使用 CI 云端开发者证书打包并一键安装（无需个人证书）："
  echo "    bash scripts/install-on-iphone.sh --from-ci"
  open PocketIon.xcodeproj
  if [[ "$WITH_BRIDGE" -eq 1 ]]; then
    exec python3 -u scripts/mac-companion-bridge.py
  fi
  exit 0
fi

IFS='|' read -r FIRST_TEAM_ID FIRST_BUNDLE_PREFIX _ <<< "$FIRST_PLAN"
TEAM_ID="$FIRST_TEAM_ID"
BUNDLE_PREFIX="$FIRST_BUNDLE_PREFIX"
persist_local_signing_xcconfig "$TEAM_ID" "$BUNDLE_PREFIX" 1

if [[ -z "$DEVICE_LINE" ]]; then
  echo "[!] No reachable paired physical iPhone detected."
  if [[ "$DEVICE_REPORT" == UNAVAILABLE\|* ]]; then
    echo "    Seen offline/unpaired iOS hardware: ${DEVICE_REPORT#UNAVAILABLE|}"
  fi
  xcodebuild -project PocketIon.xcodeproj -scheme PocketIon -showdestinations >"$DEST_INFO_FILE" 2>&1 || true
  grep -E "platform:iOS[, }]" "$DEST_INFO_FILE" | grep -v "DVTiPhonePlaceholder" | sed 's/^/    Xcode destination: /' || true
  echo ""
  echo "    Please plug in & unlock your physical iPhone (trust this Mac + enable Settings > Privacy & Security > Developer Mode),"
  echo "    then re-run 'bash scripts/install-on-iphone.sh' (or '--from-ci' to install a CI-signed IPA)..."
  open PocketIon.xcodeproj
  if [[ "$WITH_BRIDGE" -eq 1 ]]; then
    exec python3 -u scripts/mac-companion-bridge.py
  fi
  exit 0
fi

IFS='|' read -r DEVICE_UDID CORE_DEVICE_ID DEVICE_NAME DEVICE_VIA <<< "$DEVICE_LINE"
echo "[+] Detected Physical iPhone: ${DEVICE_NAME} (UDID=${DEVICE_UDID}, via=${DEVICE_VIA})"

mkdir -p "$ROOT_DIR/.build"
DERIVED_DATA="$ROOT_DIR/.build/DerivedDataDevice"
BUILD_LOG="$ROOT_DIR/.build/xcodebuild-device.log"
ATTEMPT_LOG="$ROOT_DIR/.build/xcodebuild-attempt.log"

: >"$BUILD_LOG"
BUILD_SUCCEEDED=0
while IFS='|' read -r -u 3 CAND_TEAM CAND_PREFIX CAND_REASON; do
  [[ -z "$CAND_TEAM" ]] && continue
  TEAM_ID="$CAND_TEAM"
  BUNDLE_PREFIX="$CAND_PREFIX"
  echo "[*] Trying Team ${TEAM_ID} · Bundle ${BUNDLE_PREFIX} (${CAND_REASON})..."

  : >"$ATTEMPT_LOG"
  if xcodebuild \
    -project PocketIon.xcodeproj \
    -scheme PocketIon \
    -configuration Debug \
    -destination "platform=iOS,id=${DEVICE_UDID}" \
    -derivedDataPath "$DERIVED_DATA" \
    -allowProvisioningUpdates \
    DEVELOPMENT_TEAM="$TEAM_ID" \
    ANTIGRAVITY_BUNDLE_PREFIX="$BUNDLE_PREFIX" \
    ENABLE_DEBUG_DYLIB=NO \
    build </dev/null >"$ATTEMPT_LOG" 2>&1; then
    cat "$ATTEMPT_LOG" >>"$BUILD_LOG"
    BUILD_SUCCEEDED=1
    persist_local_signing_xcconfig "$TEAM_ID" "$BUNDLE_PREFIX" 0
    echo "[+] Saved working signing settings (TEAM=${TEAM_ID}, BUNDLE_PREFIX=${BUNDLE_PREFIX}) to gitignored local.signing.xcconfig."
    break
  else
    cat "$ATTEMPT_LOG" >>"$BUILD_LOG"
    FIRST_ERR="$(grep -m 1 -E "error: " "$ATTEMPT_LOG" | sed 's/.*error: //' || true)"
    if [[ -n "$FIRST_ERR" ]]; then
      echo "    [x] Team ${TEAM_ID} (${BUNDLE_PREFIX}) failed: ${FIRST_ERR}"
    else
      echo "    [x] Signing/build attempt with Team ${TEAM_ID} (${BUNDLE_PREFIX}) did not succeed."
    fi
  fi
done 3< "$SIGN_PLAN_FILE"
rm -f "$ATTEMPT_LOG"

if [[ "$BUILD_SUCCEEDED" -ne 1 ]]; then
  persist_local_signing_xcconfig "$FIRST_TEAM_ID" "$FIRST_BUNDLE_PREFIX" 1
  echo ""
  EXPIRED_ACCOUNT="$(sed -n "s/.*Unable to log in with account '\([^']*\)'.*/\1/p" "$BUILD_LOG" | head -n 1 || true)"
  if [[ -n "$EXPIRED_ACCOUNT" ]]; then
    echo "[!] Xcode Apple ID 登录会话已过期 (${EXPIRED_ACCOUNT})。"
    echo "    你无需修复个人证书，也可以直接通过 CI 开发者证书出包并安装："
    echo "      gh workflow run ios-release.yml -R ${CI_REPO} -f build_configuration=Debug -f distribution_channel=development-ipa -f device_udid=${DEVICE_UDID}"
    echo "      bash scripts/install-on-iphone.sh --from-ci --debug"
    open PocketIon.xcodeproj
    exit 1
  fi

  if grep -qE "maximum number of App IDs|App ID limit" "$BUILD_LOG"; then
    echo "[!] 免费 Personal Team 的 7 天 10 个 App ID 新建配额已满（新建任意未注册前缀都会失败）。"
    echo "    解决方案（二选一）："
    echo "      1. 推荐：直接用 CI 上的付费开发者证书打 Debug 包并下载安装（完全不占个人配额）："
    echo "         gh workflow run ios-release.yml -R ${CI_REPO} -f build_configuration=Debug -f distribution_channel=development-ipa -f device_udid=${DEVICE_UDID}"
    echo "         bash scripts/install-on-iphone.sh --from-ci --debug"
    echo "      2. 本地复用该 Team 过去 7 天已注册过的旧前缀（例如 bash scripts/sync-xcode.sh --bundle-prefix <已注册前缀>）。"
    exit 1
  fi

  if grep -qE "cannot be registered to your development team" "$BUILD_LOG"; then
    echo "[!] 当前 Bundle ID 已被其他开发者占用，请换一个未占用的自定义前缀："
    echo "      BUNDLE_PREFIX=com.thousandtimes.pocketion.personal1 bash scripts/install-on-iphone.sh"
    exit 1
  fi

  MISSING_TEAM="$(sed -n 's/.*No Account for Team "\([^"]*\)".*/\1/p' "$BUILD_LOG" | head -n 1 || true)"
  if [[ -n "$MISSING_TEAM" ]]; then
    echo "[!] Xcode Accounts 中未登录 Team '${MISSING_TEAM}' 对应的 Apple ID。"
    echo "    你可以直接使用 CI 云端开发者证书出包并安装（无需本地登录 Apple ID）："
    echo "      gh workflow run ios-release.yml -R ${CI_REPO} -f build_configuration=Debug -f distribution_channel=development-ipa -f device_udid=${DEVICE_UDID}"
    echo "      bash scripts/install-on-iphone.sh --from-ci --debug"
    open PocketIon.xcodeproj
    exit 1
  fi

  echo "[!] xcodebuild failed for physical iPhone (${DEVICE_NAME}). Key errors:"
  grep -E "error:|warning:.*Provisioning|No profiles|Developer Mode" "$BUILD_LOG" | tail -n 30 || true
  echo "    --- Tail of $BUILD_LOG ---"
  tail -n 50 "$BUILD_LOG" || true
  exit 1
fi

# Resolve actual PocketIon.app output location
SETTINGS_JSON_FILE="$(mktemp "${TMPDIR:-/tmp}/agy-buildsettings.XXXXXX")"
if ! xcodebuild \
  -project PocketIon.xcodeproj \
  -scheme PocketIon \
  -configuration Debug \
  -destination "platform=iOS,id=${DEVICE_UDID}" \
  -derivedDataPath "$DERIVED_DATA" \
  DEVELOPMENT_TEAM="$TEAM_ID" \
  ANTIGRAVITY_BUNDLE_PREFIX="$BUNDLE_PREFIX" \
  -showBuildSettings \
  -json >"$SETTINGS_JSON_FILE" 2>/dev/null; then
  xcodebuild \
    -project PocketIon.xcodeproj \
    -scheme PocketIon \
    -configuration Debug \
    -destination "generic/platform=iOS" \
    -derivedDataPath "$DERIVED_DATA" \
    DEVELOPMENT_TEAM="$TEAM_ID" \
    ANTIGRAVITY_BUNDLE_PREFIX="$BUNDLE_PREFIX" \
    -showBuildSettings \
    -json >"$SETTINGS_JSON_FILE" 2>/dev/null || true
fi

APP_PATH="$(python3 - "$SETTINGS_JSON_FILE" "$DERIVED_DATA" "$ROOT_DIR" <<'PY'
import json
import os
import plistlib
import sys
from pathlib import Path

settings_path, derived_data, root_dir = sys.argv[1], sys.argv[2], sys.argv[3]

def is_iphoneos_app(app_dir: str) -> bool:
    if not app_dir or not os.path.isdir(app_dir):
        return False
    info_plist = os.path.join(app_dir, "Info.plist")
    if not os.path.isfile(info_plist):
        return False
    try:
        with open(info_plist, "rb") as fp:
            pl = plistlib.load(fp)
        platform_name = str(pl.get("DTPlatformName", "")).lower()
        if platform_name and platform_name != "iphoneos":
            return False
        return True
    except Exception:
        return True

try:
    raw = Path(settings_path).read_text(encoding="utf-8", errors="ignore")
    bracket_idx = raw.find("[")
    if bracket_idx >= 0:
        entries = json.loads(raw[bracket_idx:])
        for entry in entries:
            bs = entry.get("buildSettings") or {}
            target = entry.get("target", "")
            wrapper = bs.get("WRAPPER_NAME") or bs.get("FULL_PRODUCT_NAME") or "PocketIon.app"
            product_type = bs.get("PRODUCT_TYPE", "")
            if target == "PocketIon" or (product_type == "com.apple.product-type.application" and wrapper == "PocketIon.app"):
                for cand in (
                    bs.get("CODESIGNING_FOLDER_PATH"),
                    os.path.join(bs.get("TARGET_BUILD_DIR", ""), wrapper) if bs.get("TARGET_BUILD_DIR") else None,
                    os.path.join(bs.get("BUILT_PRODUCTS_DIR", ""), wrapper) if bs.get("BUILT_PRODUCTS_DIR") else None,
                ):
                    if cand and cand.endswith(".app") and is_iphoneos_app(cand):
                        print(cand)
                        sys.exit(0)
except Exception:
    pass

search_roots = [
    (os.path.join(derived_data, "Build", "Products"), False),
    (derived_data, False),
    (os.path.join(root_dir, "Build", "Products"), False),
    (os.path.join(root_dir, "build"), False),
]
xcode_prefs = os.path.expanduser("~/Library/Preferences/com.apple.dt.Xcode.plist")
if os.path.isfile(xcode_prefs):
    try:
        with open(xcode_prefs, "rb") as fp:
            prefs = plistlib.load(fp)
        for key in ("IDECustomBuildProductsPath", "IDECustomDerivedDataLocation"):
            val = prefs.get(key)
            if isinstance(val, str) and val.strip():
                expanded = os.path.expanduser(val.strip())
                if not os.path.isabs(expanded):
                    expanded = os.path.join(root_dir, expanded)
                search_roots.append((expanded, key == "IDECustomDerivedDataLocation"))
    except Exception:
        pass
search_roots.append((os.path.expanduser("~/Library/Developer/Xcode/DerivedData"), True))

found = []
seen = set()
for root, filter_project_prefix in search_roots:
    if not os.path.isdir(root):
        continue
    direct = os.path.join(root, "Debug-iphoneos", "PocketIon.app")
    if direct not in seen and is_iphoneos_app(direct):
        seen.add(direct)
        found.append((os.path.getmtime(direct), direct))
    for dirpath, dirnames, _ in os.walk(root):
        if filter_project_prefix and os.path.abspath(dirpath) == os.path.abspath(root):
            dirnames[:] = [
                d for d in dirnames
                if d.lower().startswith(("pocketion", "pocketantigravity")) or d in ("Build", "Products", "Debug-iphoneos")
            ]
        else:
            dirnames[:] = [
                d for d in dirnames
                if d not in ("Intermediates.noindex", "Index.noindex", "SourcePackages", "Logs", ".git")
                and not d.endswith(".xctest")
                and not d.endswith(".appex")
            ]
        if "PocketIon.app" in dirnames:
            cand = os.path.join(dirpath, "PocketIon.app")
            dirnames.remove("PocketIon.app")
            if cand not in seen and is_iphoneos_app(cand):
                seen.add(cand)
                found.append((os.path.getmtime(cand), cand))

if found:
    found.sort(key=lambda item: item[0], reverse=True)
    print(found[0][1])
PY
)"
if [[ -z "$APP_PATH" || ! -d "$APP_PATH" ]]; then
  echo "[!] Could not locate built iphoneos PocketIon.app bundle after xcodebuild succeeded."
  grep -E '"(CODESIGNING_FOLDER_PATH|TARGET_BUILD_DIR|EFFECTIVE_PLATFORM_NAME)"' "$SETTINGS_JSON_FILE" | head -n 12 || true
  if [[ -d "$DERIVED_DATA" ]]; then
    echo "    App bundles currently inside $DERIVED_DATA:"
    find "$DERIVED_DATA" -maxdepth 5 -name "*.app" 2>/dev/null || true
  fi
  echo "    Last lines of $BUILD_LOG:"
  tail -n 50 "$BUILD_LOG" || true
  exit 1
fi
rm -f "$SETTINGS_JSON_FILE"

ACTUAL_BUNDLE_ID="$(/usr/libexec/PlistBuddy -c "Print :CFBundleIdentifier" "$APP_PATH/Info.plist" 2>/dev/null || echo "${BUNDLE_PREFIX}")"
echo "[+] Built app bundle  : ${APP_PATH} (${ACTUAL_BUNDLE_ID})"
echo "[*] Installing PocketIon.app onto ${DEVICE_NAME}..."
xcrun devicectl device install app --device "$CORE_DEVICE_ID" "$APP_PATH"
if ! xcrun devicectl device process launch --device "$CORE_DEVICE_ID" "$ACTUAL_BUNDLE_ID" >/dev/null 2>&1; then
  echo "[!] Installed on ${DEVICE_NAME}! If launch was blocked by iOS first-time signing trust:"
  echo "    On iPhone, open Settings > General > VPN & Device Management -> trust your Apple ID certificate, then tap PocketIon."
fi

echo ""
echo "[PASS] PocketIon.app installed on ${DEVICE_NAME}!"
echo "       1. In Antigravity Desktop on your Mac/PC, click 'Remote Control' to open the QR code."
echo "       2. On your iPhone -> Settings tab -> tap 'Scan Remote Control QR Code' and sign in with Google."
echo "       (No bridge script or Tailscale needed — works over Wi-Fi and 5G cellular!)"
if [[ "$WITH_BRIDGE" -eq 1 ]]; then
  echo ""
  echo "[*] Starting optional Mac Companion Bridge (--with-bridge)..."
  exec python3 -u scripts/mac-companion-bridge.py
fi
