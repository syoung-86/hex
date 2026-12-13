#!/usr/bin/env bash
# Build, test, and lint the Android app on the machine that has the toolchain.
#
#   ./apps/android-personal/scripts/build.sh                 # fetch origin/android, build it
#   ./apps/android-personal/scripts/build.sh --ref dev       # build another branch
#   ./apps/android-personal/scripts/build.sh --no-fetch      # build the ref exactly as it is
#   ./apps/android-personal/scripts/build.sh --out /tmp/b    # choose the artifact folder
#
# The build runs in a detached git worktree, so the checkout you invoked it
# from is never touched. Artifacts land in --out (default ~/hex-builds/<sha12>):
#
#   app-debug.apk   build.log   status.json   reports/   test-results/
#
# x86_64 Linux/macOS only in practice: Google's aapt2 has no arm64 build, so a
# Raspberry Pi cannot run this (use the PC, or scripts/build-remote.sh from the
# Pi).
set -euo pipefail

usage() {
  awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"
}

REF=android
OUT=""
REPO=""
CLONE_URL=""
SKIP_FETCH=0
# The app's folder inside the repository (fork-only; upstream's app is android/).
APP_DIR=apps/android-personal

while [ $# -gt 0 ]; do
  case "$1" in
    --ref) REF=${2:?--ref needs a branch}; shift 2 ;;
    --out) OUT=${2:?--out needs a path}; shift 2 ;;
    --repo) REPO=${2:?--repo needs a path}; shift 2 ;;
    --clone-url) CLONE_URL=${2:?--clone-url needs a URL}; shift 2 ;;
    --no-fetch) SKIP_FETCH=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done

# Where this script lives, when it was run from a file rather than `bash -s`.
SELF_DIR=""
if [ -n "${BASH_SOURCE[0]:-}" ] && [ "${BASH_SOURCE[0]}" != "bash" ]; then
  SELF_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" 2>/dev/null && pwd || true)
fi
if [ -z "$REPO" ] && [ -n "$SELF_DIR" ] && [ -d "$SELF_DIR/../../.." ]; then
  REPO=$(cd "$SELF_DIR/../../.." && pwd)
fi

if [ ! -d "${REPO:-}/.git" ]; then
  if [ -n "$CLONE_URL" ]; then
    echo "cloning $CLONE_URL into $REPO"
    git clone --quiet "$CLONE_URL" "$REPO"
  else
    echo "not a git repository: ${REPO:-<none>}" >&2
    echo "run this from the checkout, or pass --repo DIR (and --clone-url on a first run)" >&2
    exit 1
  fi
fi
REPO=$(cd "$REPO" && pwd)

# --- toolchain -------------------------------------------------------------

if ! command -v java >/dev/null 2>&1; then
  echo "java is not on PATH; install JDK 17 or newer" >&2
  exit 1
fi
JAVA_VERSION=$(java -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')
JAVA_MAJOR=${JAVA_VERSION%%.*}
if [ "$JAVA_MAJOR" = "1" ]; then
  JAVA_MAJOR=$(printf '%s' "$JAVA_VERSION" | cut -d. -f2)
fi
if [ "${JAVA_MAJOR:-0}" -lt 17 ]; then
  echo "JDK 17+ is needed; java is $JAVA_VERSION" >&2
  exit 1
fi

SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$SDK" ]; then
  for candidate in "$HOME/Android/Sdk" "$HOME/android-sdk" "$HOME/Android/sdk"; do
    if [ -d "$candidate" ]; then SDK=$candidate; break; fi
  done
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "Android SDK not found; set ANDROID_HOME" >&2
  exit 1
fi

MISSING=""
[ -d "$SDK/platforms/android-35" ] || MISSING="$MISSING platforms;android-35"
[ -d "$SDK/build-tools/35.0.0" ] || MISSING="$MISSING build-tools;35.0.0"
if [ -n "$MISSING" ]; then
  echo "the Android SDK is missing:$MISSING" >&2
  echo "  sdkmanager 'platforms;android-35' 'build-tools;35.0.0' 'platform-tools'" >&2
  exit 1
fi
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"

# --- resolve the commit ----------------------------------------------------

if [ "$SKIP_FETCH" -eq 0 ]; then
  git -C "$REPO" fetch --quiet origin "$REF"
  SHA=$(git -C "$REPO" rev-parse "origin/$REF")
else
  SHA=$(git -C "$REPO" rev-parse "$REF")
fi
SHORT=$(git -C "$REPO" rev-parse --short=12 "$SHA")
OUT=${OUT:-$HOME/hex-builds/$SHORT}
mkdir -p "$OUT"

# --- build in a throwaway worktree -----------------------------------------

WORKTREE=$(mktemp -d "${TMPDIR:-/tmp}/hex-build-XXXXXXXX")
cleanup() {
  git -C "$REPO" worktree remove --force "$WORKTREE" >/dev/null 2>&1 || rm -rf "$WORKTREE"
}
trap cleanup EXIT

git -C "$REPO" worktree add --detach "$WORKTREE" "$SHA" >/dev/null

echo "building $REF @ $SHORT"
echo "  repo: $REPO"
echo "  out:  $OUT"

STARTED=$(date -u +%Y-%m-%dT%H:%M:%SZ)
set +e
(
  cd "$WORKTREE/$APP_DIR"
  ./gradlew --console=plain --stacktrace \
    :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
) 2>&1 | tee "$OUT/build.log"
STATUS=${PIPESTATUS[0]}
set -e

# --- keep what a person needs to look at -----------------------------------

APK="$WORKTREE/$APP_DIR/app/build/outputs/apk/debug/app-debug.apk"
if [ -f "$APK" ]; then
  cp "$APK" "$OUT/app-debug.apk"
fi
for dir in reports test-results; do
  if [ -d "$WORKTREE/$APP_DIR/app/build/$dir" ]; then
    rm -rf "${OUT:?}/$dir"
    cp -r "$WORKTREE/$APP_DIR/app/build/$dir" "$OUT/$dir"
  fi
done

APK_SHA=""
if [ -f "$OUT/app-debug.apk" ]; then
  APK_SHA=$(sha256sum "$OUT/app-debug.apk" | awk '{print $1}')
fi
RESULT=ok
if [ "$STATUS" -ne 0 ]; then RESULT=failed; fi

cat > "$OUT/status.json" <<JSON
{
  "ref": "$REF",
  "sha": "$SHA",
  "result": "$RESULT",
  "exit": $STATUS,
  "apk_sha256": "$APK_SHA",
  "started": "$STARTED",
  "finished": "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
}
JSON

echo
echo "build: $RESULT (exit $STATUS)"
echo "sha:   $SHA"
echo "out:   $OUT"
if [ -f "$OUT/app-debug.apk" ]; then
  echo "apk:   $OUT/app-debug.apk ($(du -h "$OUT/app-debug.apk" | cut -f1))"
fi
exit "$STATUS"
