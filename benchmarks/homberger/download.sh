#!/usr/bin/env sh
# Downloads the 60 Gehring & Homberger VRPTW instances with 200 customers from SINTEF into instances/.
# Not kept in git: run it once before ./mvnw test -Pbenchmark -Dbenchmark.set=homberger.
set -eu

here=$(cd "$(dirname "$0")" && pwd)
url="https://www.sintef.no/globalassets/project/top/vrptw/homberger/200/homberger_200_customer_instances.zip"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

curl -fsSL "$url" -o "$work/homberger-200.zip"
mkdir -p "$work/unzipped"
unzip -q "$work/homberger-200.zip" -d "$work/unzipped"

mkdir -p "$here/instances"
# Upper-case names in the zip (C1_2_1.TXT); kept lower-case like the Solomon ones
find "$work/unzipped" -type f -iname '*.txt' | while read -r file; do
    name=$(basename "$file" | tr '[:upper:]' '[:lower:]')
    cp "$file" "$here/instances/$name"
done
echo "$(find "$here/instances" -name '*.txt' | wc -l) instances in $here/instances"
