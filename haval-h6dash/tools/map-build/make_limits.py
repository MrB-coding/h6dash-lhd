"""Makes the speed limits file H6 Dash reads, from an OpenStreetMap extract.

    python make_limits.py gcc-states-latest.osm.pbf uae-limits.bin 20261225

Roads without a limit are kept when they run close to one that has it. Without them the car would be matched to
the nearest road that does have a limit, and show the main road's limit on the service road beside it.

The file (big-endian, as Java reads it):
    "H6SPEED1", int date (yyyymmdd), int cells
    per cell, sorted by key: int key (row * 65536 + col), int offset of its first road piece, int pieces
    per piece, 12 bytes: short x1, y1, x2, y2 (1e-5 degrees from the cell's centre), byte limit going 1 to 2,
        byte limit going 2 to 1 (km/h, 0 = not known), byte class (0 motorway .. 7 service, +128 = one way), byte 0
A cell is 0.02 degrees; row = floor(lat / 0.02), col = floor(lon / 0.02). A piece is listed in every cell it touches.
"""
import array
import math
import re
import struct
import sys
from collections import defaultdict

import osmium

BOX = (51.4, 22.6, 56.6, 26.5)      # the same box as the map
CELL = 2000                         # in 1e-5 degrees
NEAR = 60                           # about 60 m, in 1e-5 degrees
RANK = {'motorway': 0, 'trunk': 1, 'primary': 2, 'secondary': 3, 'tertiary': 4, 'unclassified': 5, 'residential': 6,
        'living_street': 6, 'service': 7}
SKIP_SERVICE = {'parking_aisle', 'driveway', 'drive-through', 'emergency_access', 'slipway', 'parking'}


def kmh(v):
    """'80' -> 80, '50 mph' -> 80, anything unclear ('80;60', 'signals') -> 0."""
    m = re.fullmatch(r'(\d{1,3})(?: ?(km/h|kmh|kph|mph))?', (v or '').strip())
    if not m:
        return 0
    n = int(m.group(1))
    if m.group(2) == 'mph':
        n = round(n * 1.609344 / 5) * 5
    return n if 5 <= n <= 160 else 0


def limits(tags):
    both = kmh(tags.get('maxspeed'))
    return kmh(tags.get('maxspeed:forward')) or both, kmh(tags.get('maxspeed:backward')) or both


def thin(p, tol=1.5):
    """Drops points that sit within tol of the straight line (Douglas-Peucker)."""
    keep, stack = {0, len(p) - 1}, [(0, len(p) - 1)]
    while stack:
        a, b = stack.pop()
        (x1, y1), (x2, y2) = p[a], p[b]
        dx, dy = x2 - x1, y2 - y1
        n = dx * dx + dy * dy
        far, at = tol, 0
        for i in range(a + 1, b):
            x, y = p[i]
            t = max(0, min(1, ((x - x1) * dx + (y - y1) * dy) / n)) if n else 0
            d = math.hypot(x - x1 - t * dx, y - y1 - t * dy)
            if d > far:
                far, at = d, i
        if at:
            keep.add(at)
            stack += [(a, at), (at, b)]
    return [p[i] for i in sorted(keep)]


def steps(x1, y1, x2, y2, size):
    """The grid squares a straight piece passes, sampled closer than one square."""
    n = max(1, int(max(abs(x2 - x1), abs(y2 - y1)) / (size * 0.4)) + 1)
    return {((y1 + (y2 - y1) * i / n) // size, (x1 + (x2 - x1) * i / n) // size) for i in range(n + 1)}


def read(path):
    x0, y0, x1, y1 = (round(v * 1e5) for v in BOX)
    ways = []
    fp = osmium.FileProcessor(path, osmium.osm.NODE | osmium.osm.WAY).with_locations() \
        .with_filter(osmium.filter.KeyFilter('highway')).with_filter(osmium.filter.EntityFilter(osmium.osm.WAY))
    for w in fp:
        t = w.tags
        kind = t['highway'].removesuffix('_link')
        if kind not in RANK or t.get('service') in SKIP_SERVICE or t.get('area') == 'yes':
            continue
        p = [(round(n.location.lon * 1e5), round(n.location.lat * 1e5)) for n in w.nodes if n.location.valid()]
        if len(p) < 2 or not any(x0 <= x <= x1 and y0 <= y <= y1 for x, y in p):
            continue
        one = t.get('oneway')
        f, b = limits(t)
        if one == '-1':
            p.reverse()
            f, b = b, f
        oneway = one in ('yes', '1', 'true', '-1') or t.get('junction') == 'roundabout' \
            or (kind == 'motorway' and one != 'no')
        ways.append((thin(p), f, 0 if oneway else b, RANK[kind] | (128 if oneway else 0)))
    return ways


def build(ways, out, date):
    near = set()
    for p, f, b, _ in ways:
        if f or b:
            for a, z in zip(p, p[1:]):
                for r, c in steps(*a, *z, NEAR):
                    near.update((r + i, c + j) for i in (-1, 0, 1) for j in (-1, 0, 1))
    cells = defaultdict(lambda: array.array('B'))
    kept = 0
    for p, f, b, k in ways:
        for a, z in zip(p, p[1:]):
            if a == z or not (f or b) and near.isdisjoint(steps(*a, *z, NEAR)):
                continue
            kept += 1
            for r, c in steps(*a, *z, CELL):
                cx, cy = c * CELL + CELL // 2, r * CELL + CELL // 2
                cells[int(r) * 65536 + int(c)].frombytes(struct.pack(
                    '>4h4B', *(max(-32768, min(32767, int(v))) for v in (a[0] - cx, a[1] - cy, z[0] - cx, z[1] - cy)), f, b, k, 0))
    keys = sorted(cells)
    at = 16 + 12 * len(keys)
    with open(out, 'wb') as o:
        o.write(b'H6SPEED1' + struct.pack('>2i', date, len(keys)))
        for k in keys:
            o.write(struct.pack('>3i', k, at, len(cells[k]) // 12))
            at += len(cells[k])
        for k in keys:
            o.write(cells[k].tobytes())
    return kept, len(keys), at


if __name__ == '__main__':
    roads = read(sys.argv[1])
    known = sum(1 for w in roads if w[1] or w[2])
    kept, n, size = build(roads, sys.argv[2], int(sys.argv[3]))
    print(f'{len(roads)} roads, {known} with a limit, {kept} pieces, {n} cells, {size / 1e6:.1f} MB')
    if known < 40000:
        sys.exit('Far fewer limits than expected (about 60,000): not usable')
