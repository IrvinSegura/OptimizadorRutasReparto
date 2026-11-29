#!/bin/sh
# Checks that a deployed version answers as it should, from outside (through Caddy and TLS) and from inside (the
# private health port). Read-only: it signs nobody in and writes nothing.
#
# Usage: scripts/smoke-test.sh, run from deploy/ (hosts come from .env)
set -eu

cd "$(dirname "$0")/.."
# shellcheck disable=SC1091
. ./.env

FAILED=0
check() {
    description="$1"
    shift
    if "$@" > /dev/null 2>&1; then
        echo "ok    $description"
    else
        echo "FAIL  $description" >&2
        FAILED=1
    fi
}

status_is() {
    expected="$1"
    url="$2"
    [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$url")" = "$expected" ]
}

body_has() {
    text="$1"
    url="$2"
    curl -sf --max-time 10 "$url" | grep -q "$text"
}

body_lacks() {
    text="$1"
    url="$2"
    ! curl -s --max-time 10 "$url" | grep -q "$text"
}

# Inside: the backend is ready (database reached, migrations applied)
check "backend ready" docker compose exec -T web wget -q -O - http://backend:8081/actuator/health/readiness

# Panel: the app loads and the API answers under its origin, asking for a session
check "panel serves the app" body_has '<div id="root">' "https://$PANEL_HOST/"
check "panel deep links fall back to the app" body_has '<div id="root">' "https://$PANEL_HOST/monitoreo"
check "API asks for a session" status_is 401 "https://$PANEL_HOST/api/v1/auth/me"
# Caddy never passes /actuator on (it answers the app instead): the health JSON must not show up
check "actuator is not public" body_lacks '"status"' "https://$PANEL_HOST/actuator/health"

# Driver app: the PWA and its manifest
check "driver app serves the app" body_has '<div id="root">' "https://$DRIVER_HOST/"
check "driver app manifest" status_is 200 "https://$DRIVER_HOST/manifest.webmanifest"

# Tracking page: an unknown link is a clean 404, and nothing but the public API is reachable there
check "tracking page serves the app" body_has '<div id="root">' "https://$TRACKING_HOST/s/x"
check "unknown tracking link" status_is 404 "https://$TRACKING_HOST/api/v1/public/track/not-a-real-token"
check "private API closed on the tracking site" status_is 404 "https://$TRACKING_HOST/api/v1/auth/me"

if [ "$FAILED" -ne 0 ]; then
    echo "Smoke test failed" >&2
    exit 1
fi
echo "Smoke test passed"
