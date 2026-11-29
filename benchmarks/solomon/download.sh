#!/usr/bin/env sh
# Downloads the 56 Solomon VRPTW instances (100 customers) from SINTEF into instances/.
# Not kept in git: run it once before ./mvnw test -Pbenchmark.
set -eu

here=$(cd "$(dirname "$0")" && pwd)
url="https://www.sintef.no/globalassets/project/top/vrptw/solomon/solomon-100.zip"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

curl -fsSL "$url" -o "$work/solomon-100.zip"
mkdir -p "$work/unzipped"
unzip -q "$work/solomon-100.zip" -d "$work/unzipped"

mkdir -p "$here/instances"
# The zip may nest the files in a folder; keep only the instance text files, lower-case names
find "$work/unzipped" -type f -iname '*.txt' | while read -r file; do
    name=$(basename "$file" | tr '[:upper:]' '[:lower:]')
    cp "$file" "$here/instances/$name"
done
echo "$(find "$here/instances" -name '*.txt' | wc -l) instances in $here/instances"
