#!/bin/sh
# Switches the VM to a version of the backend and web images, checks it with the smoke test and, if the check fails,
# goes back to the version that was running. Flyway migrates the database when the new backend starts, so each
# migration must keep the previous version working (add columns and tables; drop them a release later).
#
# Usage: scripts/deploy.sh <version>      e.g. scripts/deploy.sh v1.2.0, run from deploy/
#   NO_BACKUP=1   skips the backup taken before switching (only for a version without migrations)
set -eu

cd "$(dirname "$0")/.."
VERSION="${1:?usage: scripts/deploy.sh <version>}"
STATE=.deployed-version
PREVIOUS="$(cat "$STATE" 2>/dev/null || true)"

if [ ! -f .env ]; then
    echo "deploy/.env is missing: copy .env.example and fill it in" >&2
    exit 64
fi

echo "Pulling $VERSION"
APP_VERSION="$VERSION" docker compose pull backend web

if [ "${NO_BACKUP:-0}" != 1 ] && [ -n "$PREVIOUS" ]; then
    echo "Backing up the database before migrating"
    scripts/backup.sh
fi

echo "Starting $VERSION"
APP_VERSION="$VERSION" docker compose up -d --wait --wait-timeout 300 backend web

if APP_VERSION="$VERSION" scripts/smoke-test.sh; then
    if [ -n "$PREVIOUS" ] && [ "$PREVIOUS" != "$VERSION" ]; then
        echo "$PREVIOUS" > .previous-version
    fi
    echo "$VERSION" > "$STATE"
    echo "Deployed $VERSION"
    exit 0
fi

echo "The smoke test failed on $VERSION" >&2
if [ -z "$PREVIOUS" ]; then
    echo "No earlier version to go back to; it stays on $VERSION for you to look at" >&2
    exit 1
fi
echo "Going back to $PREVIOUS" >&2
APP_VERSION="$PREVIOUS" docker compose up -d --wait --wait-timeout 300 backend web
APP_VERSION="$PREVIOUS" scripts/smoke-test.sh || echo "The smoke test fails on $PREVIOUS too: check the logs" >&2
echo "Back on $PREVIOUS. If $VERSION migrated the database in a way $PREVIOUS cannot read, restore the backup taken" >&2
echo "before the deploy with scripts/restore.sh" >&2
exit 1
