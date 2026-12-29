import re,subprocess,sys,time,pathlib
P="com.routecontee.app";out=pathlib.Path("resultats");out.mkdir(exist_ok=True);echecs=[]
def adb(*a):return subprocess.run(["adb",*a],capture_output=True,text=True).stdout
def sh(c):return adb("shell",c)
def ecran(n):open(out/(n+".png"),"wb").write(subprocess.run(["adb","exec-out","screencap","-p"],capture_output=True).stdout)
def toucher(texte):
    for _ in range(6):
        sh("uiautomator dump /sdcard/u.xml");x=sh("cat /sdcard/u.xml")
        for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x):
            if m[1].lower()==texte.lower() or (len(texte)>12 and texte in m[1]):
                a,b,c,d=map(int,m.groups()[1:]);sh(f"input tap {(a+c)//2} {(b+d)//2}");return True
        time.sleep(1)
    print("  introuvable :",texte);return False
def etat():
    d=sh("dumpsys media_session");i=d.find("RouteContee "+P);b=d[i:i+2500] if i>=0 else ""
    s=re.search(r"state=(?:\w+\()?(\d)",b.split("PlaybackState",1)[-1]);t=re.search(r"description=(.*)",b)
    return ({"1":"arret","2":"pause","3":"lecture"}.get(s[1],s[1]) if s else "absent",(t[1] if t else "").strip())
def verifier(nom,ok,info=""):
    print(("OK    " if ok else "ECHEC ")+nom,info,flush=True)
    if not ok:echecs.append(nom)
def attendre(f,s=12):
    fin=time.time()+s
    while time.time()<fin:
        if f():return True
        time.sleep(.5)
    return False
def en_lecture():
    # vérifie le lecteur audio lui-même, pas seulement l'affichage
    return bool(re.search(r"state:started",'\n'.join(l for l in sh("dumpsys audio").split("\n") if "AudioPlaybackConfiguration" in l and "SPEECH" in l)))
adb("logcat","-G","8M")
ATTENDUS=42

import math
A,M,B=(46.72,-1.03),(46.688,-1.0494),(46.44,-1.175)
sh(f"pm grant {P} android.permission.POST_NOTIFICATIONS")
sh("wm size 1080x2400;wm density 480;settings put secure location_mode 3")
adb("emu","geo","fix",str(A[1]),str(A[0]))
def voix():return sh(f"run-as {P} ls files/bibliotheque").count(".ogg")
sh("logcat -c")
# 1. Première ouverture : la position est demandée, puis tout se télécharge sans démarrer de visite
sh(f"am start -W -n {P}/.MainActivity");time.sleep(5);ecran("1-premiere-ouverture")
def autoriser():
    sh("uiautomator dump /sdcard/u.xml");x=sh("cat /sdcard/u.xml")
    m=re.search(r'permission_allow_foreground_only_button"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x)
    if not m:return False
    a,b,c,d=map(int,m.groups());sh(f"input tap {(a+c)//2} {(b+d)//2}");return True
verifier("position demandée à la première ouverture",attendre(autoriser,20))
t0=time.time();fixe=0
while time.time()-t0<240:
    adb("emu","geo","fix",str(A[1]),str(A[0]));n=voix();print("  voix",n,round(time.time()-t0),"s",flush=True)
    if n>=ATTENDUS:break
    time.sleep(6)
verifier("récits à moins de 50 km téléchargés sans rien toucher",voix()>=ATTENDUS,f"{voix()}/{ATTENDUS} en {time.time()-t0:.0f} s");ecran("2-accueil-pret")
sh("am force-stop "+P);sh(f"am start -W -n {P}/.MainActivity");time.sleep(4)
# 2. Pire cas : aucune voix sur le téléphone au moment du départ
sh(f"run-as {P} sh -c 'rm files/bibliotheque/*.ogg'")
toucher("Démarrer la visite")
def dist(a,b):return math.hypot((b[0]-a[0])*111195,(b[1]-a[1])*111195*math.cos(math.radians(a[0])))
pts=[]
for a,b in ((A,M),(M,B)):
    n=int(dist(a,b)/30);pts+=[(a[0]+(b[0]-a[0])*k/n,a[1]+(b[1]-a[1])*k/n) for k in range(n)]
def statut():
    d=sh("dumpsys notification --noredact");i=d.find("pkg="+P);m=re.search(r"android.text=\S+ \((.*?)\)\n",d[i:],re.S);return m[1] if m else ""
vus={};t0=time.time();sons=0
while True:
    k=int(time.time()-t0)
    if k>=len(pts):break
    p=pts[k];adb("emu","geo","fix",str(p[1]),str(p[0]),"60","9","58")
    if k in (4,15,30,60,120,300,500,800,1000):ecran(f"3-carte-{k:04d}")
    s=statut()
    if "\U0001F50A" in s:
        t=s.split("\U0001F50A",1)[1].split("\n")[0].strip()
        if t not in vus:
            time.sleep(6);ok=en_lecture();vus[t]=ok;print(f"  {k:4d} s | {t} | son {ok} | voix {voix()}",flush=True);ecran(f"4-recit-{len(vus):02d}")
    time.sleep(.6)
print("raconté :",list(vus))
sur=[n for n in ("Chantonnay","Luçon") if not any(n in t for t in vus)]
verifier("les lieux de la route sont racontés",len([t for t in vus if "blague" not in t.lower()])>=4,str(len(vus)))
verifier("chaque récit s'entend",all(vus.values()),str([t for t,o in vus.items() if not o]))
verifier("nouveaux récits chargés en roulant",voix()>=20,str(voix()))
l=sh("logcat -d");open(out/"logcat.txt","w").write(l)
verifier("aucune voix Android",not re.search(r"TextToSpeech.*(Connected|bound|Set up)",l))
verifier("aucun plantage","FATAL EXCEPTION" not in l)
print("ECHECS :",echecs);(out/"bilan.txt").write_text(("\n".join(echecs) or "tout va bien")+"\n"+"\n".join(f"{t} : {o}" for t,o in vus.items()));sys.exit(bool(echecs))
