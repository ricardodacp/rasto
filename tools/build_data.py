"""Builds the data bundled in app/src/main/assets from open sources.

Usage: python3 -I tools/build_data.py DOWNLOADS_FOLDER

The folder holds:
  airports.csv  https://davidmegginson.github.io/ourairports-data/airports.csv (public domain)
  mwgg.json     https://raw.githubusercontent.com/mwgg/Airports/master/airports.json (MIT, time zones)
  routes.gz     https://vrs-standing-data.adsb.lol/routes.csv.gz (vradarserver/standing-data, CC0)
  vrs_air       airlines/schema-01/airlines.csv of github.com/vradarserver/standing-data (CC0)

cities.tsv is not written here: it is edited by hand.
"""
import csv, gzip, json, re, sys, unicodedata
from collections import defaultdict
from pathlib import Path

src, out = Path(sys.argv[1]), Path(__file__).resolve().parent.parent / "app/src/main/assets"
clean = lambda s: (s or "").replace("\t", " ").replace("\n", " ").strip()

fold = lambda s: "".join(c for c in unicodedata.normalize("NFD", s.lower()) if unicodedata.category(c) != "Mn")
first = lambda s: re.split(r"[,/(]", clean(s))[0].strip()


def served_city(name, municipality, other):
    """The city an airport serves: Lyon airport is in Colombier-Saugnieu, but it is called Lyon."""
    town, alt = first(municipality), first(other)
    return alt if alt and fold(alt) in fold(name) and not (town and fold(town) in fold(name)) else town


mwgg = json.loads((src / "mwgg.json").read_text("utf-8"))
tz = {k: v.get("tz", "") for k, v in mwgg.items()}
airports = {}
with open(src / "airports.csv", encoding="utf-8") as f:
    for r in csv.DictReader(f):
        icao = clean(r.get("icao_code") or r.get("gps_code") or r["ident"])
        if not r["iata_code"] or r["scheduled_service"] != "yes" or len(icao) != 4:
            continue
        size = {"large_airport": 3, "medium_airport": 2}.get(r["type"], 1)
        airports[icao] = [icao, clean(r["iata_code"]), clean(r["name"]), served_city(r["name"], r["municipality"], mwgg.get(icao, {}).get("city", "")),
                          r["iso_country"], f'{float(r["latitude_deg"]):.4f}', f'{float(r["longitude_deg"]):.4f}',
                          str(size), tz.get(icao, ""), clean(r["municipality"])]
# Without a known time zone, use the one of the nearest airport in the same country.
known = [a for a in airports.values() if a[8]]
for a in airports.values():
    if not a[8]:
        near = [k for k in known if k[4] == a[4]] or known
        a[8] = min(near, key=lambda k: (float(k[5]) - float(a[5])) ** 2 + (float(k[6]) - float(a[6])) ** 2)[8]
(out / "airports.tsv").write_text("\n".join("\t".join(a) for a in airports.values()), "utf-8")

airlines = {}
with open(src / "vrs_air", encoding="utf-8-sig") as f:
    for r in csv.DictReader(f):
        if len(r["ICAO"]) == 3 and len(r["IATA"]) == 2:
            airlines[r["ICAO"]] = (r["ICAO"], r["IATA"], clean(r["Name"]))
(out / "airlines.tsv").write_text("\n".join("\t".join(a) for a in airlines.values()), "utf-8")

legs = defaultdict(lambda: defaultdict(set))
with gzip.open(src / "routes.gz", "rt", encoding="utf-8-sig") as f:
    for r in csv.DictReader(f):
        if r["AirlineCode"] not in airlines or not r["Number"].isdigit():
            continue
        stops = r["AirportCodes"].split("-")
        for a, b in zip(stops, stops[1:]):
            if a != b and a in airports and b in airports:
                legs[(a, b)][r["AirlineCode"]].add(int(r["Number"]))
lines = []
for (a, b), by in sorted(legs.items()):
    lines.append(f"{a}\t{b}\t" + ";".join(f"{al}:" + ",".join(map(str, sorted(n)[:12])) for al, n in sorted(by.items())))
raw = "\n".join(lines).encode()
(out / "routes.bin").write_bytes(gzip.compress(raw, 9, mtime=0))
print(len(airports), "airports;", sum(1 for a in airports.values() if not a[8]), "without a time zone;", len(airlines), "airlines;", len(lines), "routes;", (out / "routes.bin").stat().st_size, "bytes")
for k in [("EGLL", "EHAM"), ("LPPT", "KJFK")]:
    print(k, {a: sorted(n)[:6] for a, n in legs[k].items()})
