"""Usage : articles.py <département> <nombre> | articles.py <département> 0 <identifiants ou Titres_avec_traits…>. Texte complet des lieux."""
import json, sys, time, urllib.parse, urllib.request
dep, n = sys.argv[1], int(sys.argv[2]); d = [dict(id=i) for i in sys.argv[3:]] if n == 0 else json.load(open(f"{dep}.json"))[:n]; out = {}
for p in d:
    u = "https://fr.wikipedia.org/w/api.php?" + urllib.parse.urlencode(dict(action="query", format="json", prop="extracts|coordinates", redirects=1, explaintext=1, **({"pageids": p["id"]} if str(p["id"]).isdigit() else {"titles": p["id"]})))
    for i in range(25):
        try:
            r = urllib.request.Request(u, headers={"User-Agent": "RouteContee/1.0 (https://github.com/Micke955/route-contee)"})
            x = next(iter(json.load(urllib.request.urlopen(r, timeout=60))["query"]["pages"].values())); c = (x.get("coordinates") or [{}])[0]
            out[p["id"]] = x.get("extract", "") if str(p["id"]).isdigit() else dict(id=x.get("pageid"), titre=x["title"], lat=c.get("lat"), lon=c.get("lon"), texte=x.get("extract", "")); break
        except Exception: time.sleep(min(30, 4 * (i + 1)))
    time.sleep(.5)
json.dump(out, open(f"{dep}-articles.json", "w"), ensure_ascii=False)
