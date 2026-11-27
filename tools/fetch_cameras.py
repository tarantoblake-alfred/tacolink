#!/usr/bin/env python3
"""Download license-plate camera (ALPR) locations from OpenStreetMap for New Jersey plus ~30 miles past its borders.
Writes CSV: '# updated DATE', then lat,lon,maker. If every server fails, the existing file is left alone."""
import datetime, json, sys, time, urllib.parse, urllib.request

OUT = sys.argv[1]
# NJ spans 38.93..41.36 N, 75.56..73.89 W; 30 miles is ~0.44 deg of latitude and ~0.57 deg of longitude here.
BBOX = "38.49,-76.13,41.80,-73.32"
QUERY = '[out:json][timeout:120];(node["surveillance:type"="ALPR"](%s);way["surveillance:type"="ALPR"](%s););out center tags;' % (BBOX, BBOX)
SERVERS = ["https://overpass-api.de/api/interpreter",
           "https://overpass.private.coffee/api/interpreter",
           "https://overpass.kumi.systems/api/interpreter"]

def fetch():
    body = urllib.parse.urlencode({"data": QUERY}).encode()
    for attempt in range(3):
        for url in SERVERS:
            try:
                req = urllib.request.Request(url, data=body, headers={"User-Agent": "TacoLink-build (github.com/tarantoblake-alfred/tacolink)"})
                with urllib.request.urlopen(req, timeout=180) as r:
                    return json.load(r)
            except Exception as e:
                print("  %s failed: %s" % (url, e))
        time.sleep(20)
    return None

data = fetch()
if not data or "elements" not in data:
    print("Camera download failed; keeping the existing list.")
    sys.exit(0)
rows = set()
for el in data["elements"]:
    lat = el.get("lat", el.get("center", {}).get("lat"))
    lon = el.get("lon", el.get("center", {}).get("lon"))
    if lat is None or lon is None:
        continue
    t = el.get("tags", {})
    maker = (t.get("manufacturer") or t.get("brand") or t.get("operator") or "").replace(",", " ").strip()
    rows.add((round(lat, 6), round(lon, 6), maker))
with open(OUT, "w") as f:
    f.write("# updated %s\nlat,lon,maker\n" % datetime.date.today().isoformat())
    for lat, lon, m in sorted(rows):
        f.write("%s,%s,%s\n" % (lat, lon, m))
flock = sum(1 for r in rows if "flock" in r[2].lower())
print("Wrote %d cameras (%d Flock) to %s" % (len(rows), flock, OUT))
