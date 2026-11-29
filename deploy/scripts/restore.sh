#!/bin/sh
# Restores an encrypted backup. By default into a scratch database next to the real one, to prove the backup works
# (the monthly restore test) without touching anything; with --replace, over the real database, with the backend
# stopped meanwhile.
#
# Usage: scripts/restore.sh <backup.dump.age> <age-identity-file> [--replace], run from deploy/
#   The identity file is the private key from age-keygen; bring it to the VM only for the restore and delete it after.
set -eu

cd "$(dirname "$0")/.."
# shellcheck disable=SC1091
. ./.env

BACKUP="${1:?usage: scripts/restore.sh <backup.dump.age> <age-identity-file> [--replace]}"
IDENTITY="${2:?usage: scripts/restore.sh <backup.dump.age> <age-identity-file> [--replace]}"
MODE="${3:-}"

decrypt() {
    age --decrypt --identity "$IDENTITY" "$BACKUP"
}

if [ "$MODE" != "--replace" ]; then
    SCRATCH=routeplanner_restore_test
    docker compose exec -T db dropdb -U "$DB_OWNER_USER" --if-exists "$SCRATCH"
    docker compose exec -T db createdb -U "$DB_OWNER_USER" "$SCRATCH"
    decrypt | docker compose exec -T db pg_restore -U "$DB_OWNER_USER" --dbname="$SCRATCH" --no-owner --exit-on-error
    ORGANIZATIONS="$(docker compose exec -T db psql -U "$DB_OWNER_USER" -d "$SCRATCH" -tAc 'select count(*) from organizations')"
    MIGRATION="$(docker compose exec -T db psql -U "$DB_OWNER_USER" -d "$SCRATCH" -tAc \
        'select max(version::int) from flyway_schema_history where success')"
    docker compose exec -T db dropdb -U "$DB_OWNER_USER" "$SCRATCH"
    echo "Restore test passed: $ORGANIZATIONS organizations, schema at V$MIGRATION. Nothing was changed."
    exit 0
fi

printf 'This replaces the live database with %s. Type the word "restore" to go on: ' "$BACKUP"
read -r ANSWER
[ "$ANSWER" = "restore" ] || { echo "Cancelled"; exit 1; }

docker compose stop backend
decrypt | docker compose exec -T db pg_restore -U "$DB_OWNER_USER" --dbname=routeplanner --clean --if-exists \
    --exit-on-error
docker compose start backend
echo "Restored. Run scripts/smoke-test.sh"
