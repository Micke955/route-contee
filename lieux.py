import json, time, urllib.parse, urllib.request
UA = {"User-Agent": "RouteContee/1.0 (https://github.com/Micke955/route-contee)"}
def lire(q):
    u = "https://fr.wikipedia.org/w/api.php?format=json&formatversion=2&action=query&" + urllib.parse.urlencode(q)
    for i in range(12):
        try:
            d = json.load(urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=60))
            if "error" in d: raise IOError(d["error"])
            return d
        except Exception as e: time.sleep(4 * (i + 1))
    return {"query": {"geosearch": [], "pages": []}}
P = {}
for a, b in json.load(open("points.json")):
    for g in lire(dict(list="geosearch", gscoord=f"{a}|{b}", gsradius=5000, gslimit=200))["query"]["geosearch"]:
        P[g["pageid"]] = dict(id=g["pageid"], titre=g["title"], lat=g["lat"], lon=g["lon"])
    time.sleep(.6)
I = list(P); print(len(I), "lieux")
for i in range(0, len(I), 20):
    q = dict(prop="extracts|info|pageviews", exintro=1, explaintext=1, exsentences=3, exlimit=20, pvipdays=60, pageids="|".join(map(str, I[i:i + 20]))); c = {}
    for _ in range(6):
        d = lire({**q, **c})
        for p in d["query"]["pages"]:
            o = P[p["pageid"]]
            if "extract" in p: o["texte"] = p["extract"][:300]
            if "length" in p: o["long"] = p["length"]
            if "pageviews" in p: o["vues"] = sum(v or 0 for v in p["pageviews"].values())
        if "continue" not in d: break
        c = d["continue"]
    time.sleep(.6)
json.dump(list(P.values()), open("candidats.json", "w"), ensure_ascii=False)
