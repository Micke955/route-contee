import json,re,sys,time,urllib.parse,urllib.request
def api(**k):
    u="https://fr.wikipedia.org/w/api.php?"+urllib.parse.urlencode(dict(format="json",action="query",**k))
    for i in range(12):
        try:
            return json.load(urllib.request.urlopen(urllib.request.Request(u,headers={"User-Agent":"RouteContee/1.0 (https://github.com/Micke955/route-contee)"}),timeout=60))
        except Exception: time.sleep(min(30,4*(i+1)))
    return {}
def art(t):
    x=next(iter(api(prop="extracts",redirects=1,explaintext=1,titles=t).get("query",{}).get("pages",{"":{}}).values()))
    return x.get("title"),x.get("extract","")
o=[]
for l in open("sujets.txt"):
    d,s=l.strip().split("|")
    for t in s.split(";"):
        a,x=art(t);h=[]
        if len(x)<300:
            r=[z["title"] for z in api(list="search",srsearch=t,srlimit=4).get("query",{}).get("search",[])];h=r
            if r:a,x=art(r[0])
        o.append(dict(dep=d,sujet=t,titre=a,autres=h,texte=x));time.sleep(.3)
json.dump(o,open("faits.json","w"),ensure_ascii=False)
