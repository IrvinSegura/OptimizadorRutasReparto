#!/bin/sh
# Encrypted backup of the database: pg_dump in custom format, encrypted with age for a public key whose private half
# is NOT on the VM (a stolen VM or bucket gives nothing readable). Optionally copied off the VM with rclone, and
# local copies older than BACKUP_KEEP_DAYS removed. Meant for a nightly timer:
#   15 3 * * * cd /opt/route-planner/deploy && scripts/backup.sh >> backups/backup.log 2>&1
#
# Needs: age (apt install age) and, to copy off the VM, rclone with a configured remote.
# Usage: scripts/backup.sh, run from deploy/
set -eu

cd "$(dirname "$0")/.."
# shellcheck disable=SC1091
. ./.env

if [ -z "${BACKUP_AGE_RECIPIENT:-}" ]; then
    echo "BACKUP_AGE_RECIPIENT is empty: generate a key pair with age-keygen on another machine and put its public key" >&2
    echo "(age1...) in deploy/.env" >&2
    exit 64
fi
command -v age > /dev/null || { echo "age is not installed (apt install age)" >&2; exit 69; }

mkdir -p backups
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
FILE="backups/routeplanner-$STAMP.dump.age"
PARTIAL="$FILE.partial"

# Owner role: it sees every organization (row-level security applies to the application role only)
docker compose exec -T db pg_dump --format=custom --compress=6 -U "$DB_OWNER_USER" routeplanner \
    | age --encrypt --recipient "$BACKUP_AGE_RECIPIENT" > "$PARTIAL"
# Only a complete dump gets its final name: a failed pg_dump leaves a .partial, never a backup that looks good
mv "$PARTIAL" "$FILE"
echo "Backup $FILE ($(du -h "$FILE" | cut -f1))"

if [ -n "${BACKUP_RCLONE_REMOTE:-}" ]; then
    rclone copy "$FILE" "$BACKUP_RCLONE_REMOTE/" --immutable
    echo "Copied to $BACKUP_RCLONE_REMOTE"
fi

find backups -name 'routeplanner-*.dump.age' -mtime +"${BACKUP_KEEP_DAYS:-14}" -exec rm -f {} \;
find backups -name '*.partial' -mtime +1 -exec rm -f {} \;
