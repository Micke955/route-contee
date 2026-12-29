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
vues=[]
def barre(n):
    x=vue();m=re.search(r'text="Récits des environs"',x);d=re.search(r'text="(\d+) / (\d+)"',x)
    ok=bool(m and d);print("  barre",n,ok,d[0] if d else "",flush=True)
    if ok:vues.append(n);ecran(n)
    return ok
gps();sh("logcat -c");sh(f"am start -W -n {P}/.MainActivity")
def cherche(n,s=25):
    for k in range(s):
        gps(k)
        if barre(n):return True
    return False
verifier("barre à l'accueil",cherche("1-accueil-barre"))
sh("am force-stop "+P);sh(f"run-as {P} sh -c 'rm files/bibliotheque/*.ogg'");sh(f"am start -W -n {P}/.MainActivity")
toucher("Démarrer la visite")
verifier("barre sur la carte",cherche("2-carte-barre"))
if bouton("Revenir à la conduite"):
    time.sleep(1);verifier("rien sur l'écran de conduite","Récits des environs" not in vue());ecran("3-conduite");toucher("Voir le trajet")
def finie():return "Récits des environs" not in vue()
verifier("la barre disparaît à la fin",attendre(finie,180));time.sleep(2);ecran("4-carte-finie")
l=sh("logcat -d");open(out/"logcat.txt","w").write(l)
verifier("aucun plantage","FATAL EXCEPTION" not in l)
(out/"bilan.txt").write_text("\n".join(echecs) or "tout va bien");sys.exit(bool(echecs))
