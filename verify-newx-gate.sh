#!/usr/bin/env bash
# Single verification gate for NewX patches:
#   1. Builds the current patch bundle (:patches:build --no-daemon, including animalsniffer + tests)
#   2. Patches oldest + newest declared COMPATIBILITY_NEW_X targets (or --all-targets) plus any
#      newer beta/alpha APKs present in apks/twitter/
#   3. Runs dexscope verify-diff on the newest patched APK (fails on any invalid method)
#   4. Runs dexscope churn (--touched-from) + re-patch + dexscope hook-diff (catches silent drops,
#      clobbered registers, and argument-origin mismatches)
#
# Usage: ./verify-newx-gate.sh [--all-targets] [--skip-build] [--churn-mode MODE]
set -euo pipefail

ROOT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
cd "$ROOT_DIR"

ALL_TARGETS=false
SKIP_BUILD=false
CHURN_MODE="strict"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --all-targets)
      ALL_TARGETS=true
      shift
      ;;
    --skip-build)
      SKIP_BUILD=true
      shift
      ;;
    --churn-mode)
      CHURN_MODE="${2:?missing value for --churn-mode}"
      shift 2
      ;;
    -h|--help)
      sed -n '2,11p' "$0"
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 2
      ;;
  esac
done

DEXSCOPE="${DEXSCOPE:-$(command -v dexscope || echo "$HOME/.local/bin/dexscope")}"
if [[ ! -x "$DEXSCOPE" ]]; then
  echo "Missing dexscope binary (checked PATH and ~/.local/bin/dexscope)" >&2
  exit 1
fi

TMP_DIR=$(mktemp -d "${TMPDIR:-/tmp}/piko-newx-gate.XXXXXX")
trap 'rm -rf "$TMP_DIR"' EXIT

# 1. Build current patch bundle
if [[ "$SKIP_BUILD" != true ]]; then
  echo "=== [1/4] Building :patches:build ==="
  if [[ -z "${GITHUB_TOKEN:-}" ]] && command -v gh >/dev/null 2>&1 && gh auth status >/dev/null 2>&1; then
    GITHUB_TOKEN="$(gh auth token)" GITHUB_ACTOR="$(gh api user -q .login)" ./gradlew :patches:build --no-daemon
  else
    ./gradlew :patches:build --no-daemon
  fi
else
  echo "=== [1/4] Skipping build (--skip-build) ==="
fi

# Resolve declared COMPATIBILITY_NEW_X versions from Constants.kt
DECLARED_VERSIONS=()
while IFS= read -r ver; do
  [[ -n "$ver" ]] && DECLARED_VERSIONS+=("$ver")
done < <(
  sed -n 's/.*AppTarget(version = "\([^"]*\)".*/\1/p' \
    patches/src/main/kotlin/app/crimera/patches/newx/utils/Constants.kt
)

if [[ ${#DECLARED_VERSIONS[@]} -eq 0 ]]; then
  echo "No COMPATIBILITY_NEW_X targets found in Constants.kt" >&2
  exit 1
fi

APKS_TO_PATCH=()
if [[ "$ALL_TARGETS" == true ]]; then
  for ver in "${DECLARED_VERSIONS[@]}"; do
    [[ -f "apks/twitter/${ver}.apk" ]] && APKS_TO_PATCH+=("apks/twitter/${ver}.apk")
  done
else
  OLDEST="${DECLARED_VERSIONS[0]}"
  NEWEST="${DECLARED_VERSIONS[${#DECLARED_VERSIONS[@]}-1]}"
  [[ -f "apks/twitter/${OLDEST}.apk" ]] && APKS_TO_PATCH+=("apks/twitter/${OLDEST}.apk")
  if [[ "$NEWEST" != "$OLDEST" && -f "apks/twitter/${NEWEST}.apk" ]]; then
    APKS_TO_PATCH+=("apks/twitter/${NEWEST}.apk")
  fi
fi

# Include any newer beta/alpha APKs present in apks/twitter/
NEWEST_DECLARED="${DECLARED_VERSIONS[${#DECLARED_VERSIONS[@]}-1]}"
for candidate in apks/twitter/*-beta.*.apk apks/twitter/*-alpha.*.apk; do
  [[ -f "$candidate" ]] || continue
  base=$(basename "$candidate" .apk)
  if [[ "$(printf '%s\n%s\n' "$NEWEST_DECLARED" "$base" | sort -V | tail -n1)" == "$base" ]]; then
    APKS_TO_PATCH+=("$candidate")
  fi
done

if [[ ${#APKS_TO_PATCH[@]} -eq 0 ]]; then
  echo "No matching APKs found under apks/twitter/" >&2
  exit 1
fi

# 2. Patch every selected APK (fail closed — no --continue-on-error)
echo "=== [2/4] Patching ${#APKS_TO_PATCH[@]} target APK(s) ==="
LATEST_BASE=""
LATEST_PATCHED=""
CHURN_BASE=""
CHURN_BASE_PATCHED=""

for apk in "${APKS_TO_PATCH[@]}"; do
  name=$(basename "$apk" .apk)
  out="$TMP_DIR/${name}-patched.apk"
  echo "--- Patching $apk ---"
  PATCH_OUTPUT_APK="$out" ./patch-twitter.sh "$apk" 2>&1 | grep -E "Patching |ERROR:|Failed:|Saved to|Patching took"
  LATEST_BASE="$apk"
  LATEST_PATCHED="$out"
  if [[ "$name" == "$NEWEST_DECLARED" ]]; then
    CHURN_BASE="$apk"
    CHURN_BASE_PATCHED="$out"
  fi
done

if [[ -z "$CHURN_BASE" ]]; then
  CHURN_BASE="$LATEST_BASE"
  CHURN_BASE_PATCHED="$LATEST_PATCHED"
fi

# 3. Bytecode verification on the newest patched APK
echo "=== [3/4] dexscope verify-diff on $(basename "$LATEST_BASE") ==="
VERIFY_OUT=$("$DEXSCOPE" verify-diff "$LATEST_BASE" "$LATEST_PATCHED" | head -n 5)
printf '%s\n' "$VERIFY_OUT"
if ! grep -q "0 invalid" <<<"$VERIFY_OUT"; then
  echo "verify-diff reported invalid methods!" >&2
  exit 1
fi

# 4. R8-churn + hook-diff (argument origins, clobbered reads, missing hooks)
echo "=== [4/4] dexscope churn (--mode $CHURN_MODE --touched-from) + hook-diff on $(basename "$CHURN_BASE") ==="
CHURN_APK="$TMP_DIR/churned.apk"
CHURN_MAP="$TMP_DIR/churn-map.json"
CHURN_PATCHED="$TMP_DIR/churned-patched.apk"

"$DEXSCOPE" churn "$CHURN_BASE" \
  -o "$CHURN_APK" \
  --mode "$CHURN_MODE" \
  --touched-from "$CHURN_BASE_PATCHED" \
  --map "$CHURN_MAP"

PATCH_OUTPUT_APK="$CHURN_PATCHED" ./patch-twitter.sh "$CHURN_APK" 2>&1 \
  | grep -E "Patching |ERROR:|Failed:|Saved to|Patching took"

"$DEXSCOPE" hook-diff "$CHURN_BASE_PATCHED" "$CHURN_PATCHED" \
  --map "$CHURN_MAP" \
  --hook-prefix Lapp/morphe/extension/

echo "=== GATE PASSED ==="
