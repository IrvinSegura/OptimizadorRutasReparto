#!/bin/sh
# Downloads OpenStreetMap roads and prepares them for OSRM with the MLD algorithm, leaving routing/data/region.osrm*
# for the osrm service in docker-compose.yml. Everything runs in containers: only Docker and curl are needed.
#
# Usage: routing/prepare-region.sh [bbox]
#   bbox  min_lon,min_lat,max_lon,max_lat to cut a metro area out of the extract. Omitted keeps the whole extract,
#         which for all of Mexico needs about 8 GB of RAM and half an hour; a metro area takes a couple of minutes.
#
# Examples:
#   routing/prepare-region.sh -100.65,25.45,-99.95,25.95    # Monterrey metro area
#   routing/prepare-region.sh -99.40,19.15,-98.90,19.65     # Mexico City metro area
#   routing/prepare-region.sh -103.55,20.50,-103.20,20.80   # Guadalajara metro area
#
# Environment:
#   OSM_EXTRACT_URL  Geofabrik extract to download (default: Mexico)
#   OSRM_IMAGE       OSRM image; keep it equal to the one in docker-compose.yml, files are not portable across versions
#   OSRM_PROFILE     routing profile inside the image (default: /opt/car.lua)
#   FORCE_DOWNLOAD   1 downloads the extract again even if it is already there
#
# Map data © OpenStreetMap contributors, available under the Open Database License (ODbL). Anything that shows routes
# or maps built from it must credit OpenStreetMap.
set -eu

OSM_EXTRACT_URL="${OSM_EXTRACT_URL:-https://download.geofabrik.de/north-america/mexico-latest.osm.pbf}"
OSRM_IMAGE="${OSRM_IMAGE:-ghcr.io/project-osrm/osrm-backend:v6.0.0}"
OSRM_PROFILE="${OSRM_PROFILE:-/opt/car.lua}"
FORCE_DOWNLOAD="${FORCE_DOWNLOAD:-0}"
BBOX="${1:-}"

if [ -n "$BBOX" ] && ! printf '%s' "$BBOX" | grep -Eq '^-?[0-9.]+,-?[0-9.]+,-?[0-9.]+,-?[0-9.]+$'; then
    echo "bbox must be min_lon,min_lat,max_lon,max_lat, e.g. -100.65,25.45,-99.95,25.95" >&2
    exit 64
fi

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
DATA_DIR="$SCRIPT_DIR/data"
mkdir -p "$DATA_DIR"

# Git Bash on Windows rewrites paths such as /data in arguments and needs the Windows form of the host folder
export MSYS_NO_PATHCONV=1
HOST_DATA_DIR="$(cd "$DATA_DIR" && (pwd -W 2>/dev/null || pwd))"

SOURCE="$DATA_DIR/source.osm.pbf"
if [ "$FORCE_DOWNLOAD" = "1" ] || [ ! -s "$SOURCE" ]; then
    echo "Downloading $OSM_EXTRACT_URL"
    curl --fail --location --retry 3 --output "$SOURCE.part" "$OSM_EXTRACT_URL"
    mv "$SOURCE.part" "$SOURCE"
else
    echo "Using the extract already in $SOURCE (FORCE_DOWNLOAD=1 downloads it again)"
fi

# Earlier results would be mixed with the new ones
rm -f "$DATA_DIR"/region.osm.pbf "$DATA_DIR"/region.osrm*

if [ -n "$BBOX" ]; then
    echo "Cutting $BBOX out of the extract"
    # complete_ways keeps roads that cross the edge whole, so routes near the border don't break off
    docker run --rm -v "$HOST_DATA_DIR:/data" debian:bookworm-slim sh -c \
        "apt-get update -qq && apt-get install -y -qq osmium-tool >/dev/null \
         && osmium extract --strategy complete_ways --bbox '$BBOX' /data/source.osm.pbf -o /data/region.osm.pbf"
else
    cp "$SOURCE" "$DATA_DIR/region.osm.pbf"
fi

echo "Building the road graph with $OSRM_PROFILE"
docker run --rm -v "$HOST_DATA_DIR:/data" "$OSRM_IMAGE" osrm-extract -p "$OSRM_PROFILE" /data/region.osm.pbf
docker run --rm -v "$HOST_DATA_DIR:/data" "$OSRM_IMAGE" osrm-partition /data/region.osrm
docker run --rm -v "$HOST_DATA_DIR:/data" "$OSRM_IMAGE" osrm-customize /data/region.osrm

echo "Ready. Start it with: docker compose --profile routing up -d osrm"
echo "Try it: curl 'http://localhost:5000/route/v1/driving/-100.3161,25.6866;-100.2895,25.6488?overview=false'"
