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
print("Maps :",sh("pm path com.google.android.apps.maps").strip()[:60])
sh("settings put global window_animation_scale 0")
A=(47.0810,2.4000);gps();sh("logcat -c");sh(f"am start -W -n {P}/.MainActivity");time.sleep(8);ecran("1-accueil")
verifier("bouton sur l'accueil",toucher("Où allez-vous ?"));time.sleep(3);gps()
toucher("Ville, adresse ou lieu") or bouton("");sh("input text Vierzon");time.sleep(1);sh("input keyevent 111");toucher("Chercher")
ok=attendre(lambda:"Choisissez votre destination" in vue(),40);ecran("2-resultats");print(texte(vue()))
verifier("recherche par nom",ok)
x=vue();c=[t for t in texte(x) if "Vierzon" in t and "France" in t]
if c:toucher(c[0])
def pret():
    gps();return "même sans réseau" in vue()
t0=time.time();verifier("récits de la route prêts",attendre(pret,150),f"{time.time()-t0:.0f} s");ecran("3-destination");print(texte(vue()))
toucher("Y aller avec Maps");time.sleep(8);d=devant();print(d);ecran("4-maps")
verifier("Maps s'ouvre","com.google.android.apps.maps" in d)
verifier("la visite tourne derrière","TourService" in sh(f"dumpsys activity services {P}"))
for k in range(6):gps(k);time.sleep(1)
sh(f"am start -W -n {P}/.MainActivity");time.sleep(3)
for k in range(6,14):gps(k);time.sleep(1)
i1=carte_info();ecran("5-carte");print(i1);verifier("durée sur la carte",bool(i1))
for k in range(8):A=(47.0810+.0117*(k+1),2.4000-.02*(k+1));adb("emu","geo","fix",str(A[1]),str(A[0]),"60","9","50");time.sleep(12)
i2=carte_info();ecran("6-carte-plus-loin");print(i2);verifier("la durée diminue ou change",bool(i2) and i2!=i1)
# partage d'un lieu lointain, avec un lien aux coordonnées exactes
A=(47.0810,2.4000);sh("am force-stop "+P);gps()
sh(f"am start -W -a android.intent.action.SEND -t text/plain -n {P}/.DestinationActivity --es android.intent.extra.TEXT 'Place_de_Jaude https://maps.google.com/?q=45.7766,3.0823'")
t0=time.time();verifier("partage : récits prêts",attendre(pret,240),f"{time.time()-t0:.0f} s");ecran("7-partage");print(texte(vue()))
sh(f"am start -W -a android.intent.action.SEND -t text/plain -n {P}/.DestinationActivity --es android.intent.extra.TEXT 'Zoo-de-Beauval,41110,Saint-Aignan'");time.sleep(12);ecran("8-partage-adresse");print(texte(vue()))
toucher("Y aller avec Waze");time.sleep(4);ecran("9-waze-absent");verifier("Waze absent signalé",any("Waze n" in t for t in texte(vue())))
l=sh("logcat -d");open(out/"logcat.txt","w").write(l)
verifier("aucun plantage","FATAL EXCEPTION" not in l)
if "FATAL EXCEPTION" in l:print(l[l.index("FATAL EXCEPTION"):][:3000])
(out/"bilan.txt").write_text("\n".join(echecs) or "tout va bien");sys.exit(bool(echecs))
