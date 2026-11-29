#!/bin/sh
# Runs a load test against its own stack (loadtest/compose.yml): a fresh database, storage and the backend built from
# this checkout with 4 CPUs (or all Docker has, if fewer), on http://localhost:8090. Development data is never touched.
#
# Usage, from the repository root:
#   loadtest/run.sh drivers                       200 drivers and their dispatchers for 10 minutes
#   loadtest/run.sh optimizations                 20 optimizations at once
#   SYNC_SECONDS=3 loadtest/run.sh drivers        any k6 variable of the script goes through the environment
#   loadtest/run.sh up                            only starts the stack (for security/checks.mjs)
#   loadtest/run.sh down                          stops the stack and deletes its data
# The summary lands in loadtest/results/<test>-<UTC time>.json.
set -eu

cd "$(dirname "$0")/.."
COMPOSE="docker compose -p route-planner-loadtest -f docker-compose.yml -f loadtest/compose.yml --profile app"
TEST="${1:?usage: loadtest/run.sh drivers|optimizations|up|down}"

if [ "$TEST" = down ]; then
    $COMPOSE down --volumes
    exit 0
fi
[ "$TEST" = up ] || [ -f "loadtest/$TEST.js" ] || { echo "No test loadtest/$TEST.js" >&2; exit 64; }

# Docker refuses a CPU limit above what it has, so a smaller machine gets all of its CPUs instead of the VM's 4.
# LOADTEST_BACKEND_CPUS set by hand wins
if [ -z "${LOADTEST_BACKEND_CPUS:-}" ]; then
    LOADTEST_BACKEND_CPUS="$(docker info --format '{{.NCPU}}')"
    if [ "$LOADTEST_BACKEND_CPUS" -gt 4 ]; then
        LOADTEST_BACKEND_CPUS=4
    fi
fi
export LOADTEST_BACKEND_CPUS
echo "Backend limited to $LOADTEST_BACKEND_CPUS CPUs"

$COMPOSE up -d --build --wait --wait-timeout 300 db storage
$COMPOSE up -d --build backend
printf 'Waiting for the backend'
READY=0
for _ in $(seq 1 90); do
    if curl -s -o /dev/null -w '%{http_code}' http://localhost:8090/api/v1/auth/me | grep -q 401; then
        echo ' ready'
        READY=1
        break
    fi
    printf '.'
    sleep 2
done
[ "$READY" = 1 ] || { echo ' the backend did not start: docker compose -p route-planner-loadtest logs backend' >&2; exit 1; }
[ "$TEST" = up ] && exit 0

mkdir -p loadtest/results
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
# Every variable the scripts read, passed on only when set here
ENV_ARGS=""
for name in ORGS DRIVERS_PER_ORG SYNC_SECONDS STOP_MINUTES DURATION ORDERS TRUCKS TIME_LIMIT OFFICE_DURATION; do
    eval "value=\${$name:-}"
    if [ -n "$value" ]; then
        ENV_ARGS="$ENV_ARGS -e $name=$value"
    fi
done
# shellcheck disable=SC2086
$COMPOSE --profile loadtest run --rm --no-deps $ENV_ARGS k6 run \
    --summary-export "results/$TEST-$STAMP.json" "$TEST.js"
