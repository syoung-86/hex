#!/usr/bin/env bash
# Build on another machine (your main PC) from the Pi, and bring the artifacts
# home.
#
#   ./apps/android-personal/scripts/build-remote.sh user@host
#   ./apps/android-personal/scripts/build-remote.sh user@host --ref android
#
# Environment:
#   HEX_BUILD_HOST   the default host when none is given
#   HEX_CLONE_URL    where the PC clones the repo from on a first run,
#                    e.g. ssh://sea@100.117.96.76/srv/git/hex.git
#
# Requires the Pi to reach the PC over SSH (Tailscale or LAN). If it can't,
# run the same build on the PC instead:
#
#   cd <repo> && ./apps/android-personal/scripts/build.sh
#
# The PC needs JDK 17+, Android SDK platform 35, and build-tools 35.0.0; the
# build script checks and names anything missing.
set -euo pipefail

ANDROID_DIR=$(cd "$(dirname "$0")/.." && pwd)
REPO=$(cd "$ANDROID_DIR/../.." && pwd)
SCRIPT="$ANDROID_DIR/scripts/build.sh"

usage() {
  awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"
}

if [ "${1:-}" = "-h" ] || [ "${1:-}" = "--help" ]; then
  usage
  exit 0
fi

HOST=${HEX_BUILD_HOST:-}
if [ $# -gt 0 ] && [ "${1#--}" = "$1" ]; then
  HOST=$1
  shift
fi
if [ -z "$HOST" ]; then
  usage >&2
  exit 2
fi

REF=android
REMOTE_REPO=hex            # relative to the PC user's home
REMOTE_OUT=hex-builds/remote
LOCAL_OUT=""

while [ $# -gt 0 ]; do
  case "$1" in
    --ref) REF=${2:?--ref needs a branch}; shift 2 ;;
    --repo) REMOTE_REPO=${2:?--repo needs a path}; shift 2 ;;
    --out) LOCAL_OUT=${2:?--out needs a path}; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done

# --- reachability ----------------------------------------------------------

if ! ssh -o BatchMode=yes -o ConnectTimeout=6 "$HOST" true 2>/dev/null; then
  echo "can't reach $HOST over SSH from here (non-interactive)." >&2
  echo "Set up a key with:  ssh-copy-id $HOST" >&2
  echo "Or run the build on the PC:  cd <repo> && ./apps/android-personal/scripts/build.sh" >&2
  exit 1
fi

# --- push what the PC should build -----------------------------------------

if [ -n "$(git -C "$REPO" status --porcelain)" ]; then
  echo "note: uncommitted changes are not built; the PC builds the pushed commit" >&2
fi
git -C "$REPO" push --quiet origin "$REF"
SHA=$(git -C "$REPO" rev-parse "$REF")
SHORT=$(git -C "$REPO" rev-parse --short=12 "$SHA")
LOCAL_OUT=${LOCAL_OUT:-$HOME/hex-builds/$SHORT}
mkdir -p "$LOCAL_OUT"

# A PC clone that still points at GitHub would build stale code. Say so.
REMOTE_ORIGIN=$(ssh "$HOST" "git -C '$REMOTE_REPO' remote get-url origin 2>/dev/null" || true)
if [ -n "$REMOTE_ORIGIN" ]; then
  case "$REMOTE_ORIGIN" in
    *"/srv/git/hex.git"*) ;;
    *) echo "warning: $HOST:$REMOTE_REPO fetches from $REMOTE_ORIGIN, not the Pi" >&2 ;;
  esac
fi

# --- build there -----------------------------------------------------------

REMOTE_ARGS=(--ref "$REF" --repo "$REMOTE_REPO" --out "$REMOTE_OUT")
if [ -n "${HEX_CLONE_URL:-}" ]; then
  REMOTE_ARGS+=(--clone-url "$HEX_CLONE_URL")
fi

echo "building $REF @ $SHORT on $HOST"
set +e
ssh "$HOST" bash -s -- "${REMOTE_ARGS[@]}" < "$SCRIPT" 2>&1 \
  | tee "$LOCAL_OUT/build.log"
STATUS=${PIPESTATUS[0]}
set -e

# --- bring the artifacts home ----------------------------------------------

set +e
if ssh "$HOST" "test -d '$REMOTE_OUT'"; then
  ssh "$HOST" "tar -C '$REMOTE_OUT' -czf - ." | tar -C "$LOCAL_OUT" -xzf -
fi
set -e

echo
echo "out: $LOCAL_OUT"
if [ -f "$LOCAL_OUT/app-debug.apk" ]; then
  echo "apk: $LOCAL_OUT/app-debug.apk"
fi
exit "$STATUS"
