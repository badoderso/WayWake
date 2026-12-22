#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Build the compact global ski resort index from OpenSkiMap data.

Downloads https://tiles.openskimap.org/geojson/ski_areas.geojson, filters
operating downhill resorts with at least one aerial lift (gondola / cable car /
mixed lift / funitel / funicular / chair lift), and writes a compact gzip JSON
asset to app/src/main/assets/global_ski_resorts.json.gz.

No third-party dependencies; Python 3.8+ standard library only.
"""

import gzip
import json
import math
import os
import sys
import urllib.request

SOURCE_URL = "https://tiles.openskimap.org/geojson/ski_areas.geojson"
USER_AGENT = "WayWakeIndexBuilder/4.2 (+https://github.com/badoderso/WayWake)"
OUTPUT_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))),
    "app", "src", "main", "assets", "global_ski_resorts.json.gz",
)

# Lifts that count toward the "aerial lift" filter and the `g` counter.
GONDOLA_TYPES = ("gondola", "cable_car", "mixed_lift", "funitel", "funicular")
CHAIR_TYPE = "chair_lift"
FILTER_LIFT_TYPES = GONDOLA_TYPES + (CHAIR_TYPE,)

ISO2_COUNTRY_DE = {
    "AT": "Österreich", "CH": "Schweiz", "IT": "Italien", "FR": "Frankreich",
    "DE": "Deutschland", "US": "USA", "CA": "Kanada", "JP": "Japan",
    "NO": "Norwegen", "SE": "Schweden", "FI": "Finnland", "PL": "Polen",
    "CZ": "Tschechien", "ES": "Spanien", "AD": "Andorra", "SI": "Slowenien",
    "SK": "Slowakei", "BG": "Bulgarien", "RO": "Rumänien", "AU": "Australien",
    "NZ": "Neuseeland", "CL": "Chile", "AR": "Argentinien", "KR": "Südkorea",
    "CN": "China", "GB": "Großbritannien", "RU": "Russland", "TR": "Türkei",
    "GE": "Georgien", "UA": "Ukraine", "BA": "Bosnien", "RS": "Serbien",
    "ME": "Montenegro", "MK": "Nordmazedonien", "HR": "Kroatien",
    "KZ": "Kasachstan", "IR": "Iran", "LB": "Libanon", "ZA": "Südafrika",
    "MA": "Marokko",
}

POLYGON_PADDING_DEG = 0.003  # ~330 m
POINT_PADDING_M = 4500.0


def fetch_geojson():
    req = urllib.request.Request(
        SOURCE_URL,
        headers={"Accept-Encoding": "gzip", "User-Agent": USER_AGENT},
    )
    with urllib.request.urlopen(req, timeout=120) as resp:
        raw = resp.read()
        if resp.headers.get("Content-Encoding", "").lower() == "gzip":
            raw = gzip.decompress(raw)
    return json.loads(raw.decode("utf-8"))


def iter_coords(geometry):
    """Yield (lon, lat) pairs from Point/MultiPoint/LineString/Polygon geometries."""
    gtype = geometry.get("type")
    coords = geometry.get("coordinates")

    def walk(c):
        if not c:
            return
        if isinstance(c[0], (int, float)):
            yield c[0], c[1]
        else:
            for part in c:
                yield from walk(part)

    if gtype == "GeometryCollection":
        for g in geometry.get("geometries", []):
            yield from iter_coords(g)
    elif coords:
        yield from walk(coords)


def bbox_from_geometry(geometry):
    lons, lats = [], []
    for lon, lat in iter_coords(geometry):
        lons.append(lon)
        lats.append(lat)
    if not lats:
        return None
    pad = POLYGON_PADDING_DEG
    return [
        round(min(lats) - pad, 4), round(min(lons) - pad, 4),
        round(max(lats) + pad, 4), round(max(lons) + pad, 4),
    ]


def bbox_from_viewport_hint(props):
    hint = props.get("viewportHint")
    if isinstance(hint, list):
        candidates = hint
    elif isinstance(hint, dict):
        candidates = [hint]
    else:
        return None
    for hint in candidates:
        if not isinstance(hint, dict):
            continue
        center = hint.get("center")
        rw = hint.get("rotatedWidthMeters")
        rh = hint.get("rotatedHeightMeters")
        if (
            isinstance(center, list) and len(center) == 2
            and isinstance(rw, (int, float)) and isinstance(rh, (int, float))
        ):
            lon, lat = float(center[0]), float(center[1])
            half_m = min(max(max(rw, rh) * 0.65, 2500.0), 25000.0)
            d_lat = half_m / 111320.0
            d_lon = half_m / (111320.0 * max(math.cos(math.radians(lat)), 0.15))
            return [
                round(lat - d_lat, 4), round(lon - d_lon, 4),
                round(lat + d_lat, 4), round(lon + d_lon, 4),
            ]
    return None


def compute_bbox(feature, props):
    geometry = feature.get("geometry") or {}
    gtype = geometry.get("type")
    if gtype in ("Polygon", "MultiPolygon"):
        bbox = bbox_from_geometry(geometry)
        if bbox:
            return bbox
    bbox = bbox_from_viewport_hint(props)
    if bbox:
        return bbox
    if gtype == "Point":
        coords = geometry.get("coordinates")
        if isinstance(coords, list) and len(coords) >= 2:
            lon, lat = float(coords[0]), float(coords[1])
            d_lat = POINT_PADDING_M / 111320.0
            d_lon = POINT_PADDING_M / (
                111320.0 * max(math.cos(math.radians(lat)), 0.15)
            )
            return [
                round(lat - d_lat, 4), round(lon - d_lon, 4),
                round(lat + d_lat, 4), round(lon + d_lon, 4),
            ]
    return None


def extract_region(props):
    places = props.get("places")
    if isinstance(places, list) and places:
        first = places[0] or {}
        localized = first.get("localized") or {}
        en = localized.get("en") or {}
        region = en.get("region") or en.get("locality")
        if isinstance(region, str) and region.strip():
            return region.strip()
    return ""


def extract_country(props):
    places = props.get("places")
    iso2 = ""
    fallback = ""
    if isinstance(places, list) and places:
        first = places[0] or {}
        code = first.get("iso3166_1Alpha2")
        if isinstance(code, str):
            iso2 = code.strip().upper()
        localized = first.get("localized") or {}
        en = localized.get("en") or {}
        country = en.get("country")
        if isinstance(country, str):
            fallback = country.strip()
    if iso2 and iso2 in ISO2_COUNTRY_DE:
        return iso2, ISO2_COUNTRY_DE[iso2]
    return iso2, fallback or "Weltweit"


def build_resort(feature):
    props = feature.get("properties") or {}

    if props.get("status") != "operating":
        return None
    activities = props.get("activities")
    if not isinstance(activities, list) or "downhill" not in activities:
        return None
    name = props.get("name")
    if not isinstance(name, str) or not name.strip():
        return None

    stats = props.get("statistics") or {}
    lifts = (stats.get("lifts") or {}).get("byType") or {}
    if not isinstance(lifts, dict):
        return None

    def lift_count(t):
        v = lifts.get(t)
        # OpenSkiMap stores per-type objects with a "count" field; tolerate plain ints.
        if isinstance(v, dict):
            v = v.get("count")
        return v if isinstance(v, int) and not isinstance(v, bool) and v > 0 else 0

    g = sum(lift_count(t) for t in GONDOLA_TYPES)
    ch = lift_count(CHAIR_TYPE)
    if g + ch < 1:
        return None

    raw_id = props.get("id")
    if raw_id is None:
        return None
    resort_id = "osm-" + str(raw_id)[:12]

    bbox = compute_bbox(feature, props)
    if bbox is None:
        return None
    center = [round((bbox[0] + bbox[2]) / 2.0, 4), round((bbox[1] + bbox[3]) / 2.0, 4)]

    cc, country = extract_country(props)

    resort = {
        "id": resort_id,
        "n": name.strip()[:90],
        "r": extract_region(props),
        "cc": cc,
        "c": country,
        "bbox": bbox,
        "center": center,
        "g": g,
        "ch": ch,
    }

    max_e = stats.get("maxElevation")
    if isinstance(max_e, (int, float)) and not isinstance(max_e, bool) and math.isfinite(max_e):
        resort["maxE"] = int(round(max_e))

    return resort


def main():
    print("Fetching %s ..." % SOURCE_URL)
    data = fetch_geojson()
    features = data.get("features") or []
    print("Features downloaded: %d" % len(features))

    resorts = {}
    for feature in features:
        resort = build_resort(feature)
        if resort is None:
            continue
        # Deduplicate by id; keep the first occurrence deterministically.
        if resort["id"] not in resorts:
            resorts[resort["id"]] = resort

    ordered = sorted(
        resorts.values(),
        key=lambda r: (-r["g"], -r["ch"], r["n"], r["id"]),
    )

    import time
    payload = {
        "version": 1,
        "generatedAt": int(time.time() * 1000),
        "resorts": ordered,
    }

    os.makedirs(os.path.dirname(OUTPUT_PATH), exist_ok=True)
    body = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    with open(OUTPUT_PATH, "wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as gz:
            gz.write(body)

    countries = {r["c"] for r in ordered}
    size = os.path.getsize(OUTPUT_PATH)
    print("Resorts: %d" % len(ordered))
    print("Countries: %d" % len(countries))
    print("Output: %s (%d bytes, %.1f KB)" % (OUTPUT_PATH, size, size / 1024.0))
    return 0


if __name__ == "__main__":
    sys.exit(main())
