#!/bin/sh
# Goes back to the version deployed before the current one, or to the one given. One command, no rebuild: the images
# of every released version stay in GHCR.
#
# Usage: scripts/rollback.sh [version], run from deploy/
set -eu

cd "$(dirname "$0")/.."
TARGET="${1:-$(cat .previous-version 2>/dev/null || true)}"
if [ -z "$TARGET" ]; then
    echo "No earlier version recorded: give one, e.g. scripts/rollback.sh v1.1.0" >&2
    exit 64
fi
CURRENT="$(cat .deployed-version 2>/dev/null || true)"

echo "Going back from ${CURRENT:-?} to $TARGET"
APP_VERSION="$TARGET" docker compose pull backend web
APP_VERSION="$TARGET" docker compose up -d --wait --wait-timeout 300 backend web
APP_VERSION="$TARGET" scripts/smoke-test.sh
echo "$TARGET" > .deployed-version
if [ -n "$CURRENT" ] && [ "$CURRENT" != "$TARGET" ]; then
    echo "$CURRENT" > .previous-version
fi
echo "Running $TARGET"
