#!/usr/bin/env bash
# ==============================================================================
# PocketIon — Select the CI Xcode (single source of truth for every iOS/watchOS job)
# ==============================================================================
# Picks the newest stable (non-beta, non-RC) Xcode <MAJOR>.x installed under
# /Applications and makes it the active developer directory. Fails loudly when the
# runner image has none, instead of silently building with an older SDK: App Store
# Connect warns ITMS-90725 for iOS 26 SDK builds and rejects them from April 2027.
#
# GitHub-hosted images: Xcode 27 ships only on the `xcode-27` label (macOS 27);
# `macos-26` carries Xcode 26.x only.
#
# Usage:
#   bash scripts/select-xcode.sh             # require Xcode 27.x (default)
#   bash scripts/select-xcode.sh 28          # require Xcode 28.x
#   bash scripts/select-xcode.sh --dry-run   # report the choice without switching
# ==============================================================================
set -euo pipefail

REQUIRED_MAJOR="27"
DRY_RUN=0
for arg in "$@"; do
  case "${arg}" in
    --dry-run) DRY_RUN=1 ;;
    [0-9]*) REQUIRED_MAJOR="${arg}" ;;
    *)
      echo "::error::select-xcode.sh: unknown argument '${arg}'" >&2
      exit 2
      ;;
  esac
done

fail() {
  echo "::error title=Xcode ${REQUIRED_MAJOR}.x required::$1" >&2
  exit 1
}

installed=()
candidates=()
for app in /Applications/Xcode*.app; do
  [ -d "${app}/Contents/Developer" ] || continue
  name="$(basename "${app}")"
  version="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "${app}/Contents/Info.plist" 2>/dev/null || true)"
  installed+=("${name}=${version:-?}")
  # Skip prerelease installs, e.g. Xcode_27.3_beta_2.app or Xcode_27.3_Release_Candidate.app.
  if echo "${name}" | grep -qiE 'beta|release.?candidate|[_-]rc'; then
    continue
  fi
  case "${version}" in
    "${REQUIRED_MAJOR}" | "${REQUIRED_MAJOR}".*) candidates+=("${version} ${app}") ;;
  esac
done

echo "Installed Xcode apps: ${installed[*]:-none}"
if [ "${#candidates[@]}" -eq 0 ]; then
  fail "No stable Xcode ${REQUIRED_MAJOR}.x on this runner (found: ${installed[*]:-none}). Run iOS/watchOS jobs on 'runs-on: xcode-${REQUIRED_MAJOR}'."
fi

selected="$(printf '%s\n' "${candidates[@]}" | sort -V | tail -n 1)"
selected_version="${selected%% *}"
selected_app="${selected#* }"
echo "Selected Xcode ${selected_version}: ${selected_app}"

if [ "${DRY_RUN}" -eq 1 ]; then
  exit 0
fi

sudo xcode-select -s "${selected_app}/Contents/Developer"

xcode_line="$(xcodebuild -version | head -n 1)"
xcode_build="$(xcodebuild -version | sed -n 's/^Build version //p')"
ios_sdk="$(xcrun --sdk iphoneos --show-sdk-version)"
case "${xcode_line}" in
  "Xcode ${REQUIRED_MAJOR}" | "Xcode ${REQUIRED_MAJOR}".*) ;;
  *) fail "xcode-select reports '${xcode_line}' after selecting ${selected_app}." ;;
esac
case "${ios_sdk}" in
  "${REQUIRED_MAJOR}" | "${REQUIRED_MAJOR}".*) ;;
  *) fail "Active iOS SDK is ${ios_sdk}; expected iOS ${REQUIRED_MAJOR}.x." ;;
esac

echo "Active: ${xcode_line} (${xcode_build}), iOS SDK ${ios_sdk}"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  echo "Xcode: **${xcode_line} (${xcode_build})**, iOS SDK **${ios_sdk}**, \`${selected_app}\`" >> "${GITHUB_STEP_SUMMARY}"
fi
