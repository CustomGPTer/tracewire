#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
"""
Builds Tracewire's offline data files from public datasets.

  python3 build.py <ip-location-db folder> <trackers.json> <companies.json> <countries-50m.json> <out folder> <yyyymmdd>

Inputs (all free to redistribute):
  ip-location-db  https://github.com/sapics/ip-location-db  (main branch)
                    server-country/server-country-ipv4.csv, -ipv6.csv  (PDDL 1.0)
                    origin-asn/origin-asn-ipv4.csv, -ipv6.csv           (PDDL 1.0)
                  Built from Route Views, RIPE RIS, the five RIRs / NRO and public geofeeds.
  AdGuard companies DB  https://github.com/AdguardTeam/companiesdb  dist/trackers.json, dist/companies.json
                  (CC BY-SA 4.0; based on WhoTracks.me)
  world-atlas     https://www.npmjs.com/package/world-atlas  countries-50m.json  (Natural Earth, public domain)
  overrides.tsv   Tracewire's own labels (this folder)

Outputs:
  geo.bin       country + network owner for any IPv4/IPv6 address (binary search tables)
  trackers.tsv  domain -> company + category
  world.bin     country outlines and centres for the map
"""
import csv, ipaddress, json, os, struct, sys

ipdb, trackers_json, companies_json, world_json, out, version = sys.argv[1:7]
version = int(version)
os.makedirs(out, exist_ok=True)

# ------------------------------------------------------------------ geo.bin

def breakpoints(rows, key_bits):
    """rows: (start, end, value) sorted. Returns [(start, value)] with gaps as value None, merged."""
    out = []
    prev_end = -1
    for s, e, v in rows:
        if key_bits == 64:
            s, e = s >> 64, e >> 64
        if s > prev_end + 1:
            if not out or out[-1][1] is not None:
                out.append((prev_end + 1, None))
        if s <= prev_end:           # overlap after truncation: start after what we already have
            s = prev_end + 1
            if s > e:
                continue
        if out and out[-1][1] == v and s == prev_end + 1:
            pass                    # same value, contiguous: extend
        else:
            out.append((s, v))
        prev_end = max(prev_end, e)
    return out

def read(path, v6, cols):
    rows = []
    with open(path, newline='', encoding='utf-8') as f:
        for r in csv.reader(f):
            s = int(ipaddress.ip_address(r[0])); e = int(ipaddress.ip_address(r[1]))
            rows.append((s, e, cols(r)))
    rows.sort()
    return rows

c4 = read(os.path.join(ipdb, 'server-country/server-country-ipv4.csv'), False, lambda r: r[2].strip().upper())
c6 = read(os.path.join(ipdb, 'server-country/server-country-ipv6.csv'), True, lambda r: r[2].strip().upper())
a4 = read(os.path.join(ipdb, 'origin-asn/origin-asn-ipv4.csv'), False, lambda r: (int(r[2]), r[3].strip()))
a6 = read(os.path.join(ipdb, 'origin-asn/origin-asn-ipv6.csv'), True, lambda r: (int(r[2]), r[3].strip()))

countries = ['']
cidx = {'': 0}
def ci(c):
    if c is None or len(c) != 2: return 0
    if c not in cidx: cidx[c] = len(countries); countries.append(c)
    return cidx[c]

ases = [(0, '')]
aidx = {}
orgs = {}
def ai(v):
    if v is None: return 0
    if v not in aidx: aidx[v] = len(ases); ases.append(v)
    return aidx[v]

bc4 = breakpoints(c4, 32); bc6 = breakpoints(c6, 64)
ba4 = breakpoints(a4, 32); ba6 = breakpoints(a6, 64)

org_blob = bytearray()
org_off = {}
def org(name):
    if name not in org_off:
        b = name.encode('utf-8')[:255]
        org_off[name] = len(org_blob)
        org_blob.extend(struct.pack('<B', len(b))); org_blob.extend(b)
    return org_off[name]

body = bytearray()
body += b'TWG1' + struct.pack('<I', version)
def u32table(bp, f):
    global body
    body += struct.pack('<I', len(bp))
    body += b''.join(struct.pack('<I', s) for s, _ in bp)
    body += bytes(f(v) for _, v in bp) if f is ci else b''.join(struct.pack('<I', f(v)) for _, v in bp)
def u64table(bp, f):
    global body
    body += struct.pack('<I', len(bp))
    body += b''.join(struct.pack('<Q', s) for s, _ in bp)
    body += bytes(f(v) for _, v in bp) if f is ci else b''.join(struct.pack('<I', f(v)) for _, v in bp)
u32table(bc4, ci); u64table(bc6, ci); u32table(ba4, ai); u64table(ba6, ai)
body += struct.pack('<H', len(countries)) + b''.join((c or '--').encode() for c in countries)
body += struct.pack('<I', len(ases)) + b''.join(struct.pack('<II', asn, org(name)) for asn, name in ases)
body += struct.pack('<I', len(org_blob)) + org_blob
open(os.path.join(out, 'geo.bin'), 'wb').write(body)
print('geo.bin', len(body), 'bytes;', len(bc4), len(bc6), 'country breaks;', len(ba4), len(ba6), 'network breaks;', len(ases), 'networks')

# ------------------------------------------------------------------ trackers.tsv

CAT = {'advertising': 'A', 'pornvertising': 'A', 'site_analytics': 'N', 'mobile_analytics': 'N', 'telemetry': 'N',
       'social_media': 'S', 'comments': 'S', 'audio_video_player': 'M', 'cdn': 'C', 'hosting': 'C'}
t = json.load(open(trackers_json)); comp = json.load(open(companies_json))['companies']
cats = t['categories']; tr = t['trackers']
entries = {}
for d, tid in t['trackerDomains'].items():
    x = tr.get(tid)
    if not x: continue
    cname = comp.get(x.get('companyId') or '', {}).get('name') or x['name']
    entries[d.lower()] = (cname, CAT.get(cats.get(str(x['categoryId'])), 'V'))
here = os.path.dirname(os.path.abspath(__file__))
for line in open(os.path.join(here, 'overrides.tsv'), encoding='utf-8'):
    if not line.strip() or line.startswith('#'): continue
    d, c, k = line.rstrip('\n').split('\t')
    entries[d.lower()] = (c, k)
with open(os.path.join(out, 'trackers.tsv'), 'w', encoding='utf-8') as f:
    f.write('# Tracewire tracker list %d. Based on the AdGuard companies database (CC BY-SA 4.0, from WhoTracks.me) with Tracewire labels.\n' % version)
    for d in sorted(entries):
        c, k = entries[d]
        f.write('%s\t%s\t%s\n' % (d, c.replace('\t', ' '), k))
print('trackers.tsv', len(entries), 'domains')

# ------------------------------------------------------------------ world.bin

import pycountry
w = json.load(open(world_json))
sx, sy = w['transform']['scale']; tx, ty = w['transform']['translate']
arcs = []
for a in w['arcs']:
    x = y = 0; pts = []
    for dx, dy in a:
        x += dx; y += dy
        pts.append((x * sx + tx, y * sy + ty))
    arcs.append(pts)
def ring(ids):
    pts = []
    for i in ids:
        a = arcs[i] if i >= 0 else list(reversed(arcs[~i]))
        pts.extend(a if not pts else a[1:])
    return pts
def simplify(pts, tol=0.12):
    out = [pts[0]]
    for p in pts[1:-1]:
        if abs(p[0] - out[-1][0]) + abs(p[1] - out[-1][1]) >= tol: out.append(p)
    out.append(pts[-1])
    return out
def area_centroid(pts):
    a = cx = cy = 0.0
    for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
        k = x0 * y1 - x1 * y0; a += k; cx += (x0 + x1) * k; cy += (y0 + y1) * k
    if abs(a) < 1e-9: return abs(a), pts[0]
    return abs(a) / 2, (cx / (3 * a), cy / (3 * a))
EXTRA = {'N. Cyprus': 'CY', 'Somaliland': 'SO', 'Kosovo': 'XK'}
CENTRE = {'US': (-98.6, 39.8), 'FR': (2.4, 46.6), 'NO': (9.0, 61.0), 'RU': (96.0, 61.5), 'CA': (-106.0, 56.0),
          'GB': (-2.0, 53.5), 'NL': (5.3, 52.2), 'NZ': (172.5, -41.5), 'GR': (22.0, 39.3), 'IT': (12.5, 42.8),
          'JP': (138.0, 36.5), 'ID': (117.0, -2.5), 'MY': (102.5, 4.0), 'CL': (-71.0, -33.0), 'DK': (9.5, 56.0)}
recs = []
for g in w['objects']['countries']['geometries']:
    num = g.get('id'); name = g['properties']['name']
    cc = EXTRA.get(name)
    if not cc and num:
        c = pycountry.countries.get(numeric=str(num).zfill(3))
        cc = c.alpha_2 if c else None
    if not cc: continue
    polys = g['arcs'] if g['type'] == 'MultiPolygon' else [g['arcs']] if g['type'] == 'Polygon' else []
    rings = []
    best = (0, None)
    for poly in polys:
        for k, r in enumerate(poly):
            pts = ring(r)
            if k == 0:
                ar, c = area_centroid(pts)
                if ar > best[0]: best = (ar, c)
            sp = simplify(pts)
            if len(sp) >= 4: rings.append(sp)
    if not rings: continue
    cen = CENTRE.get(cc, best[1])
    recs.append((cc, cen, rings))
blob = bytearray(b'TWW1') + struct.pack('<H', len(recs))
for cc, (lon, lat), rings in recs:
    blob += cc.encode() + struct.pack('<ffH', lon, lat, len(rings))
    for r in rings:
        blob += struct.pack('<H', len(r)) + b''.join(struct.pack('<hh', round(x * 100), round(y * 100)) for x, y in r)
open(os.path.join(out, 'world.bin'), 'wb').write(blob)
print('world.bin', len(blob), 'bytes;', len(recs), 'countries;', sum(len(r) for _, _, rs in recs for r in rs), 'points')
