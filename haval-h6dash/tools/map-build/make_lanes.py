"""Makes the lanes file H6 Dash reads, from an OpenStreetMap extract: which lanes to be in where a road splits.

    python make_lanes.py gcc-states-latest.osm.pbf uae-lanes.bin 20261225
    python make_lanes.py --test gcc-states-latest.osm.pbf      how often the worked-out lanes match the painted arrows

Few roads in the UAE have their painted arrows in the map (turn:lanes), but nearly all main roads have the number of
lanes. So where one road splits in two, the lanes for each side are taken from the arrows, or else worked out from the
numbers: 5 lanes that become 3 and 2 means the two on the right take the right-hand road. Only lanes that are sure are
given, so it can be one too few ("right lane" where the two on the right would do), never a lane that goes elsewhere.

The file (big-endian, as Java reads it):
    "H6LANES1", int date (yyyymmdd), int places
    per place: int lon, int lat (1e-5 degrees), short heading of the road coming in (degrees), byte lanes,
        byte kind (0 worked out, 1 painted arrows), short per lane (the arrows, bits as in TURN), byte roads
        per road (left to right, none at a crossing): short dx, dy to a point AHEAD metres along it (1e-5 degrees),
            short its lanes (bit 0 = the leftmost), byte length and UTF-8 text of its sign
"""
import math
import re
import struct
import sys
from collections import Counter, defaultdict

import osmium

BOX = (51.4, 22.6, 56.6, 26.5)      # the same box as the map
AHEAD = 120                         # metres
STUB = 60                           # metres between the end of the arrows and the split
MAIN = {'motorway', 'trunk', 'primary', 'secondary', 'tertiary', 'unclassified', 'residential', 'living_street'}
TURN = {'left': 1, 'slight_left': 2, 'sharp_left': 4, 'through': 8, 'right': 16, 'slight_right': 32, 'sharp_right': 64,
        'reverse': 128}
LEFT, THROUGH, RIGHT = 7, 8, 112


def arrows(v):
    """'through|through;right' -> [8, 24]; None when it's missing or has something unknown in it."""
    if not v:
        return None
    out = []
    for lane in v.split('|'):
        bits = 0
        for t in lane.split(';'):
            t = t.strip()
            if t in ('', 'none', 'merge_to_left', 'merge_to_right'):
                continue
            if t not in TURN:
                return None
            bits |= TURN[t]
        out.append(bits)
    return out if len(out) <= 12 and any(out) else None


def count(v):
    return int(v) if v and re.fullmatch(r'[1-9]|1[0-2]', v) else 0


def sign(t):
    """What the sign over the road says, in Latin letters where there are any."""
    for k in ('destination:en', 'destination', 'destination:ref'):
        parts = [p.strip() for p in re.split(r'[;|]', t.get(k, '')) if re.search('[A-Za-z0-9]', p)]
        if parts:
            s = ''
            for p in dict.fromkeys(parts):
                if s and len(s) + len(p) > 34:
                    break
                s += (', ' if s else '') + p
            return s[:60]
    return ''


class Road:
    """One direction of a way."""
    __slots__ = ('nodes', 'pts', 'n', 'turn', 'link', 'oneway', 'sign', 'kind')


def read(path, box):
    roads = []
    fp = osmium.FileProcessor(path, osmium.osm.NODE | osmium.osm.WAY).with_locations() \
        .with_filter(osmium.filter.KeyFilter('highway')).with_filter(osmium.filter.EntityFilter(osmium.osm.WAY))
    for w in fp:
        t = {k: v for k, v in w.tags}
        h = t['highway']
        kind = h.removesuffix('_link')
        if kind not in MAIN or t.get('area') == 'yes':
            continue
        ns = [(n.ref, n.location.lon, n.location.lat) for n in w.nodes if n.location.valid()]
        if len(ns) < 2 or box and not any(box[0] <= x <= box[2] and box[1] <= y <= box[3] for _, x, y in ns):
            continue
        one = t.get('oneway')
        oneway = one in ('yes', '1', 'true', '-1') or t.get('junction') in ('roundabout', 'circular') or (kind == 'motorway' and one != 'no')
        if one == '-1':
            ns.reverse()
        for way in ('forward',) if oneway else ('forward', 'backward'):
            r = Road()
            p = ns if way == 'forward' else ns[::-1]
            r.nodes, r.pts = [a[0] for a in p], [a[1:] for a in p]
            r.oneway, r.link, r.kind = oneway, h.endswith('_link'), kind
            r.n = count(t.get('lanes')) if oneway else count(t.get('lanes:' + way))
            r.turn = arrows(t.get('turn:lanes:' + way) or (t.get('turn:lanes') if oneway else None))
            r.sign = sign(t) if oneway else ''
            roads.append(r)
    return roads


def metres(a, b):
    return math.hypot((b[0] - a[0]) * 111320 * math.cos(math.radians(a[1])), (b[1] - a[1]) * 110574)


def bearing(a, b):
    return math.degrees(math.atan2((b[0] - a[0]) * math.cos(math.radians(a[1])), b[1] - a[1])) % 360


def turn(a, b):
    return (b - a + 540) % 360 - 180


def along(road, i, out, want):
    """The point `want` metres down the road from its node i, on into the next road while there's only one."""
    here, seen = road.pts[i], 0
    for _ in range(12):
        for q in road.pts[i + 1:]:
            m = metres(here, q)
            if m >= want:
                f = want / m
                return here[0] + (q[0] - here[0]) * f, here[1] + (q[1] - here[1]) * f
            want -= m
            here = q
        nxt = [(r, k) for r, k in out.get(road.nodes[-1], ()) if r.nodes[k + 1] != road.nodes[-2]]
        if len(nxt) != 1:
            break
        road, i = nxt[0]
    return here


def behind(road, i, want=30):
    """Where the road came from, `want` metres before its node i (or its start)."""
    here = road.pts[i]
    for q in reversed(road.pts[:i]):
        m = metres(here, q)
        if m >= want:
            f = want / m
            return here[0] + (q[0] - here[0]) * f, here[1] + (q[1] - here[1]) * f
        want -= m
        here = q
    return here


def painted(turns, left, right):
    """The lanes of each side from the arrows, or None when they don't say."""
    has = lambda bits: any(a & bits for a in turns)
    if right.link and not left.link:
        mid = 'L'
    elif left.link and not right.link:
        mid = 'R'
    elif has(LEFT) and not has(RIGHT):
        mid = 'R'
    elif has(RIGHT) and not has(LEFT):
        mid = 'L'
    elif any(a == 0 or a & THROUGH for a in turns):
        return None
    else:
        mid = ''
    l = r = 0
    for i, a in enumerate(turns):
        straight = a == 0 or a & THROUGH
        if a & LEFT or straight and mid == 'L':
            l |= 1 << i
        if a & RIGHT or straight and mid == 'R':
            r |= 1 << i
    return (l, r) if l and r else None


def worked_out(n, left, right):
    """The lanes sure to lead to each side, from how many each has; None when a number is missing."""
    if not (n and left and right) or n < 2:
        return None
    l, r = min(left, max(1, n - right)), min(right, max(1, n - left))
    return (1 << l) - 1, ((1 << r) - 1) << (n - r)


def places(roads):
    """Every split and every crossing with arrows: (road in, index of the node, [(road, index)] left to right, real)."""
    into, out = defaultdict(list), defaultdict(list)
    for r in roads:
        for i, n in enumerate(r.nodes):
            if i:
                into[n].append((r, i))
            if i < len(r.nodes) - 1:
                out[n].append((r, i))
    for n, ins in into.items():
        outs = out.get(n, ())
        for r, i in ins:
            if len(ins) == 1 and r.oneway and len(outs) == 2 and all(o.oneway for o, _ in outs):
                a = bearing(behind(r, i), r.pts[i])
                ends = [along(o, k, out, AHEAD) for o, k in outs]
                near = [along(o, k, out, 40) for o, k in outs]
                t = [turn(a, bearing(r.pts[i], q)) for q in near]
                if max(map(abs, t)) < 75 and abs(t[0] - t[1]) > 2:
                    order = sorted(range(2), key=lambda j: t[j])
                    yield r, i, a, [(outs[j][0], ends[j]) for j in order], approach(r, i, into, out)
                    continue
            if r.turn and i == len(r.nodes) - 1 and outs:
                nxt = [o for o, k in outs if o.nodes[k + 1] != r.nodes[-2]]
                if len(nxt) == 1 and nxt[0].turn and len(ins) == 1:
                    continue        # the same approach goes on
                yield r, i, bearing(behind(r, i), r.pts[i]), [], r


def approach(r, i, into, out):
    """The road with the arrows for a split at node i of r: often they stop a few metres before it, on the piece before."""
    if i != len(r.nodes) - 1:
        return r
    q, gone = r, 0
    while not q.turn:
        gone += sum(metres(a, b) for a, b in zip(q.pts, q.pts[1:]))
        before = into.get(q.nodes[0], ())
        if gone > STUB or len(before) != 1 or len(out.get(q.nodes[0], ())) != 1:
            return r
        q, k = before[0]
        if k != len(q.nodes) - 1 or not q.oneway:
            return r
    return q


def both(r, i, roads_out, q):
    """(from the arrows on q, worked out) for a split."""
    left, right = roads_out[0][0], roads_out[1][0]
    real = painted(q.turn, left, right) if q.turn and (q is not r or i == len(r.nodes) - 1) else None
    return real, worked_out(r.n, left.n, right.n)


def test(roads):
    c, bad = Counter(), []
    for r, i, _, o, q in places(roads):
        if not o or q is not r:
            continue
        real, hint = both(r, i, o, q)
        if not real or not hint:
            continue
        if len(r.turn) != r.n:
            c['lane numbers disagree'] += 1
            continue
        big = r.kind in ('motorway', 'trunk')
        diff = r.n - o[0][0].n - o[1][0].n
        for side in (0, 1):
            ok = 'exact' if hint[side] == real[side] else 'safe' if not hint[side] & ~real[side] else 'WRONG'
            exit_ = 'exit' if o[side][0].link and not o[1 - side][0].link else 'on' if o[1 - side][0].link and not o[side][0].link else 'fork'
            c['big' if big else 'small', exit_, max(-3, min(3, diff)), ok] += 1
            if ok == 'WRONG':
                bad.append((r.pts[i][::-1], r.kind, r.turn, r.n, o[0][0].n, o[1][0].n, exit_))
    for k, v in sorted(c.items(), key=str):
        print(k, v)
    for b in bad[:: max(1, len(bad) // 25)]:
        print(b)


def build(roads, path, date):
    x0, y0, x1, y1 = BOX
    done, c = [], Counter()
    for r, i, a, o, q in places(roads):
        x, y = r.pts[i]
        if not (x0 <= x <= x1 and y0 <= y <= y1):
            continue
        real, hint = both(r, i, o, q) if o else (None, None)
        if o and real:
            lanes, kind, masks, n = q.turn, 1, real, len(q.turn)
        elif o and hint:
            lanes, kind, masks, n = [0] * r.n, 0, hint, r.n
        elif o and not any(w[0].sign for w in o):
            continue
        elif o:
            lanes, kind, masks, n = [], 0, (0, 0), 0
        else:
            lanes, kind, masks, n = r.turn, 1, (), len(r.turn)
        c['splits with arrows' if o and real else 'splits worked out' if o and hint else 'splits with only a sign' if o else 'crossings with arrows'] += 1
        b = struct.pack('>2ih2B', round(x * 1e5), round(y * 1e5), round(a) % 360, n, kind)
        b += b''.join(struct.pack('>h', v) for v in lanes) + bytes([len(o)])
        for (road, end), m in zip(o, masks):
            s = road.sign.encode()
            b += struct.pack('>3hB', round((end[0] - x) * 1e5), round((end[1] - y) * 1e5), m, len(s)) + s
        done.append(b)
    done.sort()
    with open(path, 'wb') as f:
        f.write(b'H6LANES1' + struct.pack('>2i', date, len(done)) + b''.join(done))
    return c, 16 + sum(map(len, done))


if __name__ == '__main__':
    if sys.argv[1] == '--test':
        test(read(sys.argv[2], None))
        sys.exit()
    found, size = build(read(sys.argv[1], BOX), sys.argv[2], int(sys.argv[3]))
    print(dict(found), f'{size / 1e6:.2f} MB')
    if found['splits worked out'] < 4000:
        sys.exit('Far fewer splits than expected: not usable')
