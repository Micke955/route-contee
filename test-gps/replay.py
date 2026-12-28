import subprocess, time, math, json, pathlib, re, xml.etree.ElementTree as ET
OUT=pathlib.Path("observations"); OUT.mkdir(exist_ok=True)
PKG="com.routecontee.app"
def adb(*args, check=True, timeout=30):
    r=subprocess.run(["adb",*args],capture_output=True,timeout=timeout,check=check)
    return r.stdout.decode(errors="replace")
def snap(name):
    try:
        adb("shell","uiautomator","dump","/sdcard/route-test.xml",timeout=15)
        xml=adb("shell","cat","/sdcard/route-test.xml")
        (OUT/f"{name}.xml").write_text(xml)
        nodes=ET.fromstring(xml).iter("node")
        labels=[n.attrib["text"] for n in nodes if n.attrib.get("text")]
        print(name, ": ", " | ".join(labels), flush=True)
        return labels,xml
    except Exception as e:
        print("Capture impossible", name, type(e).__name__,flush=True)
        return [],""
def shot(name):
    with open(OUT/f"{name}.png","wb") as f:
        subprocess.run(["adb","exec-out","screencap","-p"],stdout=f,check=True)
def tap(text):
    _,xml=snap("avant-clic")
    for n in ET.fromstring(xml).iter("node"):
        if n.attrib.get("text")==text:
            x1,y1,x2,y2=map(int,re.findall(r"\d+",n.attrib["bounds"]))
            adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2)); return
    raise RuntimeError("Bouton introuvable : "+text)
def geo(lon,lat,speed):
    x=adb("emu","geo","fix",f"{lon:.7f}",f"{lat:.7f}","35","10",f"{speed/0.514444:.2f}")
    if "OK" not in x: raise RuntimeError(x)
def meters(a,b):
    return math.hypot((a[0]-b[0])*111195*math.cos(math.radians((a[1]+b[1])/2)),(a[1]-b[1])*111195)
# Route de test OSRM, données cartographiques © contributeurs OpenStreetMap (ODbL).
coords=json.load(open("test-gps/route.json"))["routes"][0]["geometry"]["coordinates"]
cum=[0.]
for a,b in zip(coords,coords[1:]):cum.append(cum[-1]+meters(a,b))
def point(d):
    import bisect
    i=min(len(coords)-1,max(1,bisect.bisect_left(cum,d)))
    f=(d-cum[i-1])/max(0.001,cum[i]-cum[i-1])
    return [coords[i-1][j]+f*(coords[i][j]-coords[i-1][j]) for j in range(2)]
def session(t):
    s=adb("shell","dumpsys","media_session")
    # Keep the app's media session only.
    groups=s.split("Sessions Stack")
    lines=s.splitlines()
    matching=[]
    for i,line in enumerate(lines):
        if PKG in line or "Route Contée" in line:
            matching.extend(lines[max(0,i-1):i+12])
    with (OUT/"media.txt").open("a") as f:f.write(f"\n--- {t} ---\n"+"\n".join(dict.fromkeys(matching))+"\n")
    for line in dict.fromkeys(matching):
        if "description=" in line or "state=PlaybackState" in line:print(t,line.strip(),flush=True)
adb("shell","pm","grant",PKG,"android.permission.ACCESS_COARSE_LOCATION")
adb("shell","pm","grant",PKG,"android.permission.ACCESS_FINE_LOCATION")
adb("shell","pm","grant",PKG,"android.permission.POST_NOTIFICATIONS")
adb("shell","cmd","location","set-location-enabled","true")
adb("shell","settings","put","system","screen_off_timeout","2147483647")
adb("shell","svc","power","stayon","true")
adb("shell","wm","size","1080x2400")
adb("shell","wm","density","420")
adb("shell","input","keyevent","KEYCODE_WAKEUP")
adb("shell","wm","dismiss-keyguard")
geo(*coords[0],0)
adb("shell","am","start","-n",PKG+"/.MainActivity")
time.sleep(4); shot("01-accueil")
tap("Démarrer la visite")
time.sleep(4); shot("02-depart"); snap("02-depart")
s=adb("shell","dumpsys","activity","services",PKG)
(OUT/"service-depart.txt").write_text(s)
if "TourService" not in s or "isForeground=true" not in s:raise RuntimeError("Service de visite non démarré au premier plan")
for i in range(9): geo(*coords[0],0); time.sleep(3)
snap("03-attente"); shot("03-attente")
# 12 minutes environ, à une vitesse variable et réaliste. Aucun itinéraire fourni à l'application.
# L'émulateur reçoit uniquement des positions successives, espacées de 3 secondes.
start=time.monotonic(); d=0.; sleeping=False
for i in range(500):
    t=i*3
    speed=9 if d<650 or d>cum[-1]-1400 else 17 if d<2200 else 21
    geo(*point(d),speed)
    d=min(cum[-1],d+speed*3)
    if i%10==0:
        print(f"GPS t={t}s distance={d/1000:.2f}km position={point(d)}",flush=True)
        session(t)
    if i in (20,60,160,200,239,280):
        if not sleeping:
            snap(f"route-{t:04d}");shot(f"route-{t:04d}")
    if i==235:
        adb("shell","input","keyevent","KEYCODE_SLEEP");sleeping=True
    if i==275:
        adb("shell","input","keyevent","KEYCODE_WAKEUP");adb("shell","wm","dismiss-keyguard");sleeping=False
    if d>=cum[-1]:
        geo(*coords[-1],0)
        break
    time.sleep(max(0,start+(i+1)*3-time.monotonic()))
for _ in range(20):
    geo(*coords[-1],0); time.sleep(3)
session("arrivée")
snap("04-fin");shot("04-fin")
(OUT/"service-fin.txt").write_text(adb("shell","dumpsys","activity","services",PKG))
(OUT/"notification.txt").write_text(adb("shell","dumpsys","notification"))
# Quitter comme un utilisateur, puis vérifier que le service s'arrête.
tap("Quitter la visite");time.sleep(1);tap("Arrêter");time.sleep(2)
snap("05-arret");shot("05-arret")
if "isForeground=true" in adb("shell","dumpsys","activity","services",PKG):raise RuntimeError("Service actif après arrêt")
print("Séquence utilisateur terminée. Les traces audio et GPS restent à examiner.",flush=True)
