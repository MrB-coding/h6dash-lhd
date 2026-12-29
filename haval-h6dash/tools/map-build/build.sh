#!/usr/bin/env bash
# Makes this week's UAE map, speed limits and lanes, and map.json that tells the car about them.
#   build.sh <work folder> <https address the files will be downloaded from>
# Needs pmtiles, curl and python with osmium (PMTILES and PYTHON can point elsewhere). The files end up in <work folder>/out.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); work=$1; base=$2
pm=${PMTILES:-pmtiles}; py=${PYTHON:-python3}
box=51.4,22.6,56.6,26.5                      # the same box as in make_limits.py
mkdir -p "$work/out"; cd "$work"; rm -f out/*

# the map: Protomaps' newest daily world map, only our part of it
for back in 0 1 2 3 4 5 6; do
  day=$(date -u -d "$back days ago" +%Y%m%d)
  if curl -sfI -o /dev/null "https://build.protomaps.com/$day.pmtiles"; then break; fi
  day=
done
[ -n "$day" ] || { echo "No map from Protomaps this week"; exit 1; }
"$pm" extract "https://build.protomaps.com/$day.pmtiles" out/uae.pmtiles --bbox=$box --maxzoom=15 --quiet
"$pm" verify out/uae.pmtiles
made=$("$pm" show out/uae.pmtiles --metadata | grep -oE '"planetiler:osm:osmosisreplicationtime": *"[0-9-]{10}' | grep -oE '[0-9]{4}-[0-9]{2}-[0-9]{2}$' | tr -d -)

# the speed limits, from Geofabrik's Gulf extract
geo=https://download.geofabrik.de/asia/gcc-states-latest.osm.pbf
curl -sfL --retry 3 -o gcc.osm.pbf "$geo"
[ "$(curl -sfL --retry 3 "$geo.md5" | cut -c1-32)" = "$(md5sum gcc.osm.pbf | cut -c1-32)" ] || { echo "The Gulf extract arrived damaged"; exit 1; }
roads=$("$py" -c "import osmium,sys; print(osmium.io.Reader(sys.argv[1]).header().get('osmosis_replication_timestamp')[:10].replace('-',''))" gcc.osm.pbf)
"$py" "$here/make_limits.py" gcc.osm.pbf out/uae-limits.bin "$roads"

# the lanes for turns, from the same extract
"$py" "$here/make_lanes.py" gcc.osm.pbf out/uae-lanes.bin "$roads"

# nothing goes out that is much smaller or bigger than it should be
size() { wc -c < "$1" | tr -d ' '; }
m=$(size out/uae.pmtiles); l=$(size out/uae-limits.bin); n=$(size out/uae-lanes.bin)
[ "$m" -gt 80000000 ] && [ "$m" -lt 400000000 ] || { echo "Map is $m bytes: not right"; exit 1; }
[ "$l" -gt 5000000 ] && [ "$l" -lt 50000000 ] || { echo "Speed limits are $l bytes: not right"; exit 1; }
[ "$n" -gt 400000 ] && [ "$n" -lt 8000000 ] || { echo "Lanes are $n bytes: not right"; exit 1; }
[[ $made =~ ^20[0-9]{6}$ && $roads =~ ^20[0-9]{6}$ ]] || { echo "No date in the data"; exit 1; }

mv out/uae.pmtiles "out/uae-$made.pmtiles"; mv out/uae-limits.bin "out/limits-$roads.bin"; mv out/uae-lanes.bin "out/lanes-$roads.bin"
sha() { sha256sum "$1" | cut -c1-64; }
cat > out/map.json <<J
{"map": {"date": $made, "url": "$base/uae-$made.pmtiles", "size": $m, "sha256": "$(sha "out/uae-$made.pmtiles")"},
 "limits": {"date": $roads, "url": "$base/limits-$roads.bin", "size": $l, "sha256": "$(sha "out/limits-$roads.bin")"},
 "lanes": {"date": $roads, "url": "$base/lanes-$roads.bin", "size": $n, "sha256": "$(sha "out/lanes-$roads.bin")"}}
J
cat out/map.json
