"""Usage : histoires.py <département>. Ajoute aux communes le début de leur section Histoire."""
import json, re, sys, time, importlib.util, urllib.request
dep = sys.argv[1]
d = json.load(open(f"{dep}.json"))
def lire(i):
    for n in range(6):
        try:
            r = urllib.request.Request(f"https://fr.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&prop=extracts&explaintext=1&exsectionformat=wiki&pageids={i}", headers={"User-Agent": "RouteContee/1.0 (https://github.com/Micke955/route-contee)"})
            return json.load(urllib.request.urlopen(r, timeout=60))["query"]["pages"][0].get("extract", "")
        except Exception as e: time.sleep(4 * (n + 1))
    return ""
for p in d:
    if not p["est_commune"]: continue
    t = lire(p["id"]); time.sleep(.15)
    m = re.search(r"\n== (?:Histoire|Histoire et .*?|Géographie et histoire) ==\n(.*?)(?=\n== [^=]|\Z)", t, re.S)
    if m: p["histoire"] = [l.strip() for l in m[1].split("\n") if l.strip()][:40]
    m = re.search(r"\n== (?:Lieux et monuments|Culture locale et patrimoine|Patrimoine.*?|Culture et patrimoine) ==\n(.*?)(?=\n== [^=]|\Z)", t, re.S)
    if m: p["patrimoine"] = [l.strip() for l in m[1].split("\n") if l.strip()][:40]
json.dump(d, open(f"{dep}.json", "w"), ensure_ascii=False, indent=0)
