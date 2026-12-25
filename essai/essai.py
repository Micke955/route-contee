import re,subprocess,sys,time,pathlib
P="com.routecontee.app";out=pathlib.Path("resultats");out.mkdir(exist_ok=True);echecs=[]
def adb(*a):return subprocess.run(["adb",*a],capture_output=True,text=True).stdout
def sh(c):return adb("shell",c)
def ecran(n):open(out/(n+".png"),"wb").write(subprocess.run(["adb","exec-out","screencap","-p"],capture_output=True).stdout)
def toucher(texte):
    for _ in range(6):
        sh("uiautomator dump /sdcard/u.xml");x=sh("cat /sdcard/u.xml")
        for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x):
            if m[1]==texte or (len(texte)>12 and texte in m[1]):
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
sh("settings put secure location_mode 3");sh(f"am start -W -n {P}/.MainActivity");time.sleep(4);ecran("1-accueil")
toucher("Simulation Morillon");verifier("simulation : lecture",attendre(lambda:etat()[0]=="lecture" and en_lecture()),etat());time.sleep(4);ecran("2-simulation")
un=etat()[1]
sh(f"am broadcast -n {P}/.FauxMaps");time.sleep(2)
verifier("annonce type Maps : pause",etat()[0]=="pause" and not en_lecture(),etat());ecran("3-annonce")
verifier("annonce finie : reprise seule",attendre(lambda:etat()[0]=="lecture" and en_lecture(),8) and etat()[1]==un,etat())
def diag(t):
    a=sh("dumpsys audio");print("--",t);print("  mode",re.findall(r"(?i)^.*(?:mMode|mode owner|requested mode|actual mode).*$",a,re.M)[:4])
    i=a.find("Audio Focus stack");print(a[i:i+1100]);print("  tel",re.findall(r"mCallState=\d|mCallIncomingNumber=.*",sh("dumpsys telephony.registry"))[:3],flush=True)
print("gsm:",adb("emu","gsm","call","5551234"));time.sleep(5);diag("pendant appel");ecran("3b-appel")
verifier("appel : pause",attendre(lambda:etat()[0]=="pause" and not en_lecture(),10),etat())
adb("emu","gsm","cancel","5551234");verifier("appel fini : reprise seule",attendre(lambda:etat()[0]=="lecture" and en_lecture(),15) and etat()[1]==un,etat())
time.sleep(3);diag("après appel");print("dispatch:",repr(sh("cmd media_session dispatch pause 2>&1")));verifier("touche pause",attendre(lambda:etat()[0]=="pause" and not en_lecture()),etat())
sh(f"am broadcast -n {P}/.FauxMaps");time.sleep(6);verifier("une annonce ne relance pas une pause voulue",etat()[0]=="pause" and not en_lecture(),etat())
sh("cmd media_session dispatch play");verifier("touche lecture",attendre(lambda:etat()[0]=="lecture" and en_lecture()),etat())
sh("cmd media_session dispatch next");verifier("touche suivant : autre récit",attendre(lambda:etat()[0]=="lecture" and etat()[1]!=un),etat())
deux=etat()[1];sh("cmd media_session dispatch previous");time.sleep(3);verifier("touche précédent : même récit relancé",etat()==("lecture",deux) and en_lecture(),etat())
toucher("Pause");verifier("bouton Pause",attendre(lambda:etat()[0]=="pause"),etat());time.sleep(1);ecran("4-pause")
toucher("Reprendre");verifier("bouton Reprendre",attendre(lambda:etat()[0]=="lecture" and en_lecture()),etat())
toucher("Passer");verifier("bouton Passer",attendre(lambda:etat()[0]=="lecture" and etat()[1]!=deux),etat())
trois=etat()[1];time.sleep(2);toucher("Réécouter");time.sleep(3);verifier("bouton Réécouter",etat()==("lecture",trois) and en_lecture(),etat())
sh("cmd statusbar expand-notifications");time.sleep(3);ecran("5-notification");sh("cmd statusbar collapse");time.sleep(1)
toucher("Arrêter la simulation");time.sleep(3);verifier("arrêt",etat()[0]=="absent" and not en_lecture(),etat())
# Vraie visite : GPS joué le long de l'itinéraire, 60 m/s
src=open("app/src/main/java/com/routecontee/app/SimulationRoute.java").read()
R=[tuple(map(float,m)) for m in re.findall(r"\{\s*(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)\s*\}",src)]
import math
def dist(a,b):return math.hypot((b[0]-a[0])*111195,(b[1]-a[1])*111195*math.cos(math.radians(a[0])))
pts=[];reste=0
for a,b in zip(R,R[1:]):
    L=dist(a,b);x=reste
    while x<L:pts.append((a[0]+(b[0]-a[0])*x/L,a[1]+(b[1]-a[1])*x/L));x+=60
    reste=x-L
    if len(pts)>400:break
adb("emu","geo","fix",str(pts[0][1]),str(pts[0][0]))
open(out/"logcat.txt","w").write(adb("logcat","-d"))
toucher("Démarrer la visite");time.sleep(3);sh("input keyevent KEYCODE_HOME");vus=[];t0=time.time();dernier=0
while time.time()-t0<330:
    k=int(time.time()-t0)
    if k<len(pts):adb("emu","geo","fix",str(pts[k][1]),str(pts[k][0]))
    e=etat()
    if e[0]=="lecture" and not e[1].startswith("Route Contée") and (not vus or vus[-1][1]!=e[1]):
        vus.append((round(k*.06,1),e[1]));print("  km",*vus[-1],flush=True)
        if len(vus)==1:ecran("6-visite-arriere-plan")
    time.sleep(1)
verifier("vraie visite : Morillon se lance malgré la simulation",bool(vus) and "Morillon" in vus[0][1],vus)
verifier("vraie visite : plusieurs récits, app en arrière-plan",len(vus)>=3)
log=adb("logcat","-d");open(out/"logcat.txt","a").write(log)
verifier("aucun plantage","FATAL EXCEPTION" not in log or P not in log.split("FATAL EXCEPTION",1)[1][:600])
print("ECHECS :",echecs or "aucun");sys.exit(bool(echecs))
