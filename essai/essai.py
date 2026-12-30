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
sh("settings put global window_animation_scale 0")
def fix(a,o,v=0):adb("emu","geo","fix",str(o),str(a),"200","9",str(round(v*1.944)))
def visibles():return [t for t in texte(vue()) if t not in("Accueil","Explorer","Trajet","Réglages")]
La,Lo=47.10,2.42
fix(La,Lo);sh("logcat -c");sh(f"am start -W -n {P}/.MainActivity")
for k in range(20):fix(La,Lo);time.sleep(1)
toucher("Démarrer la visite");time.sleep(3);bouton("Revenir à la conduite");time.sleep(2)
for k in range(60):fix(La,Lo);time.sleep(1)
print(visibles(),flush=True)
if "Raconte-moi quelque chose" not in visibles():sh("input tap 900 2200");time.sleep(3);print("passé",visibles())
toucher("Raconte-moi quelque chose");time.sleep(3);x=visibles();print(x,flush=True);ecran("1-bourges")
s=sh("dumpsys audio | grep -iE 'state:started' | head");verifier("un lieu raconté à l'arrêt","started" in s and "Raconte-moi quelque chose" not in x and not any("histoire du pays" in t.lower() for t in x),str(x))
time.sleep(2);sh("input keyevent 4") if False else None
sh(f"am start -W -n {P}/.LibraryActivity");time.sleep(3);print(visibles()[:25])
if toucher("Cher"):
    time.sleep(6);print(visibles()[:25]);ecran("2-explorer")
    for k in range(40):
        if any("Les birettes" in t for t in visibles()):break
        sh("input swipe 540 1900 540 500 150")
    verifier("histoires du pays dans Explorer",any("Les birettes" in t for t in visibles()),str(visibles()[:12]));ecran("3-explorer-bas")
    if toucher("Les birettes"):time.sleep(3);print(visibles()[:12]);ecran("4-recit")
l=sh("logcat -d");open(out/"logcat.txt","w").write(l)
verifier("aucun plantage","FATAL EXCEPTION" not in l)
if "FATAL EXCEPTION" in l:print(l[l.index("FATAL EXCEPTION"):][:3000])
(out/"bilan.txt").write_text("\n".join(echecs) or "tout va bien");sys.exit(bool(echecs))
