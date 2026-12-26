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
for p in ("ACCESS_FINE_LOCATION","ACCESS_COARSE_LOCATION","POST_NOTIFICATIONS"):sh(f"pm grant {P} android.permission.{p}")
sh("wm size 1080x2400;wm density 480;settings put secure location_mode 3");sh(f"am start -W -n {P}/.MainActivity");time.sleep(4);ecran("1-accueil")
def ecrans(suffixe):
    for e in ("Accueil","Trajet","Conduite","Réglages"):
        toucher(e);time.sleep(1.5);ecran("e-"+e.lower().replace("é","e")+suffixe)
M="musique.ogg";sautes=0
toucher("Écouter sans rouler");time.sleep(5)
for n in range(24):
    sh("logcat -c")
    if n%2:sh("input tap 890 2100")
    else:sh("cmd media_session dispatch next")
    time.sleep(1.2+(n%8)*.35)
    sh("cmd media_session dispatch pause");time.sleep(1+n%3)
    t1=etat();sh("cmd media_session dispatch play");time.sleep(4);t2=etat()
    ok=t1[1]==t2[1] and t2[0]=="lecture"
    print("  tour",n,"ok" if ok else "SAUT",t1,t2,flush=True)
    if not ok:
        sautes+=1;print(sh("logcat -d -v time | grep -E 'RC  |RC\\(|MediaPlayer|AudioFocus|MediaSession' | tail -60"),flush=True)
verifier("24 pauses pendant la musique : aucun récit sauté",sautes==0,sautes)
log=adb("logcat","-d")
print("ECHECS :",echecs or "aucun");sys.exit(bool(echecs))
