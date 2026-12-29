import math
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

A=(47.0810,2.4000)
sh(f"pm grant {P} android.permission.POST_NOTIFICATIONS");sh(f"pm grant {P} android.permission.ACCESS_FINE_LOCATION");sh(f"pm grant {P} android.permission.ACCESS_COARSE_LOCATION")
sh("wm size 1080x2400;wm density 480;settings put secure location_mode 3;settings put system accelerometer_rotation 0")
def gps(k=0):adb("emu","geo","fix",str(A[1]),str(A[0]+k*.00015),"60","9","30")
def vue():sh("uiautomator dump /sdcard/u.xml");return sh("cat /sdcard/u.xml")
def bouton(d):
    m=re.search(r'content-desc="'+d+r'"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',vue())
    if not m:return False
    a,b,c,e=map(int,m.groups());print("  bouton",d,m.groups());sh(f"input tap {(a+c)//2} {(b+e)//2}");return True
def texte(x):return re.findall(r'text="([^"]+)"',x)
def devant():return sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'").strip()
def carte_info():
    return [t for t in texte(vue()) if re.search(r"(min|h \d\d) · .*km · \d\d:\d\d",t)]
import json
W=json.load(open("essai/route.json"));sh("settings put global window_animation_scale 0")
def fix(k):
    a,b=W[min(k,len(W)-1)],W[min(k+1,len(W)-1)];d=math.hypot((b[0]-a[0])*111195,(b[1]-a[1])*79000)
    adb("emu","geo","fix",str(a[1]),str(a[0]),"60","9",str(round(d*1.944)))
fix(0);sh("logcat -c");sh(f"am start -W -n {P}/.MainActivity")
for k in range(25):fix(0);time.sleep(1)
toucher("Démarrer la visite");t0=time.time();time.sleep(3);bouton("Revenir à la conduite");vu=None;avant=None
while time.time()-t0<450:
    k=int(time.time()-t0);fix(k);time.sleep(.6)
    if k%12<2 or 250<k<350:
        x=texte(vue());l=[t for t in x if t not in("Accueil","Explorer","Trajet","Réglages")]
        if k%60<2 or 285<k<330:print(k,l,flush=True)
        if k>240 and any(re.search(r"km$",t) for t in l) or any("Tallard" in t for t in l):
            if k<295 and avant is None:avant=k;ecran("1-annonce")
            if any(re.search(r"(droite|gauche|devant).*km",t) for t in l) and vu is None:vu=k;time.sleep(1);ecran("2-au-loin")
        if vu and k>vu+20:break
print("annoncé",avant,"raconté",vu)
verifier("récit au loin raconté",vu is not None and vu>=290,str(vu))
a=sh("dumpsys audio | grep -iE 'state:started' | head -12");print(a);verifier("le son joue","started" in a)
l=sh("logcat -d");open(out/"logcat.txt","w").write(l)
verifier("aucun plantage","FATAL EXCEPTION" not in l)
if "FATAL EXCEPTION" in l:print(l[l.index("FATAL EXCEPTION"):][:3000])
(out/"bilan.txt").write_text("\n".join(echecs) or "tout va bien");sys.exit(bool(echecs))
