"""Usage : choisir.py <département> <nombre>. Lieux Wikipédia du département, triés comme dans l'application."""
import json, math, re, subprocess, sys, time, urllib.parse, urllib.request
dep, maxi = sys.argv[1], int(sys.argv[2])
def lire(url):
    for i in range(25):
        try:
            r = urllib.request.Request(url, headers={"User-Agent": "RouteContee/1.0 (https://github.com/Micke955/route-contee)"})
            d = json.load(urllib.request.urlopen(r, timeout=60))
            if isinstance(d, dict) and "error" in d: raise IOError(d["error"].get("code"))
            return d
        except Exception as e:
            print("nouvel essai", e, file=sys.stderr); time.sleep(min(30, 4 * (i + 1)))
    raise SystemExit("échec " + url)
geo = lire(f"https://geo.api.gouv.fr/departements/{dep}/communes?fields=nom,contour&format=geojson&geometry=contour")
polys = []
for f in geo["features"]:
    g = f["geometry"]
    for p in (g["coordinates"] if g["type"] == "MultiPolygon" else [g["coordinates"]]):
        xs = [c[0] for c in p[0]]; ys = [c[1] for c in p[0]]; polys.append((min(xs), max(xs), min(ys), max(ys), p[0], f["properties"]["nom"]))
communes = {f["properties"]["nom"] for f in geo["features"]}
def dedans(lat, lon):
    for x0, x1, y0, y1, p, nom in polys:
        if not (x0 <= lon <= x1 and y0 <= lat <= y1): continue
        ok = False
        for (xa, ya), (xb, yb) in zip(p, p[1:]):
            if (ya > lat) != (yb > lat) and lon < (xb - xa) * (lat - ya) / (yb - ya) + xa: ok = not ok
        if ok: return nom
    return None
x0, x1, y0, y1 = min(p[0] for p in polys), max(p[1] for p in polys), min(p[2] for p in polys), max(p[3] for p in polys)
pages = {}
lat = y0; pas = 9.0
while lat < y1 + .1:
    lon = x0
    while lon < x1 + .1:
        d = lire("https://fr.wikipedia.org/w/api.php?action=query&format=json&list=geosearch&gsradius=7500&gslimit=500&gsnamespace=0&gscoord=%.4f%%7C%.4f" % (lat, lon))
        for g in d["query"]["geosearch"]:
            c = dedans(g["lat"], g["lon"])
            if c: pages[g["pageid"]] = dict(id=g["pageid"], titre=g["title"], lat=g["lat"], lon=g["lon"], commune=c)
        lon += pas / (111.2 * math.cos(math.radians(lat))); time.sleep(1)
    lat += pas / 111.2
print(len(pages), "articles géolocalisés", file=sys.stderr)
ids = list(pages)
for i in range(0, len(ids), 20):
    base = "https://fr.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&prop=extracts%7Cinfo%7Cpageviews&exintro=1&explaintext=1&exsentences=8&exlimit=20&pvipdays=60&pageids=" + "%7C".join(map(str, ids[i:i + 20])); suite = ""
    for _ in range(8):
        d = lire(base + suite)
        for p in d["query"]["pages"]:
            q = pages[p["pageid"]]
            if "extract" in p: q["texte"] = " ".join(p["extract"].split())
            if "length" in p: q["longueur"] = p["length"]; q["rev"] = p["lastrevid"]
            if "pageviews" in p: q["vues"] = sum(v or 0 for v in p["pageviews"].values())
        if "continue" not in d: break
        suite = "".join("&" + k + "=" + urllib.parse.quote(str(v)) for k, v in d["continue"].items())
    time.sleep(1)
liste = [p for p in pages.values() if p.get("texte") and p.get("longueur")]
r = subprocess.run(["java", "-Dfile.encoding=UTF-8", "-cp", "classes", "com.routecontee.app.Trier"], input="".join(f"{p['titre']}\t{p['longueur']}\t{p['texte']}\n" for p in liste), capture_output=True, text=True, check=True).stdout.rstrip("\n").split("\n")
garde = []
for p, l in zip(liste, r):
    ok, t = l.split("\t", 1)
    if ok == "1" and len(t) >= 140:
        p["texte"] = t; p["est_commune"] = p["titre"] in communes or " est une commune" in t[:120]
        p["score"] = math.log(p["longueur"]) * 2 + math.log(1 + p.get("vues", 0)) * 1.5 - (4 if p["est_commune"] else 0) + (1 if len(t) > 300 else 0)
        garde.append(p)
garde.sort(key=lambda p: -p["score"])
print(len(garde), "acceptés comme dans l'application", file=sys.stderr)
json.dump(garde[:maxi], open(f"{dep}.json", "w"), ensure_ascii=False, indent=0)
