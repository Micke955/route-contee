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
ecrans("-sombre")
toucher("Plein soleil");time.sleep(2);ecrans("-soleil")
sh("settings put system accelerometer_rotation 0;settings put system user_rotation 1");time.sleep(3);ecrans("-soleil-paysage")
toucher("Sombre");time.sleep(2);ecrans("-sombre-paysage")
sh("settings put system user_rotation 0");time.sleep(3)
# Fiche écoutée seule, puis quittée
toucher("Trajet");time.sleep(1);toucher("Cluses");time.sleep(1.5);ecran("f-fiche")
toucher("Écouter");verifier("fiche : lecture",attendre(lambda:etat()[0]=="lecture" and en_lecture()),etat());time.sleep(9);ecran("f-fiche-lecture")
verifier("fiche : bon récit","Cluses" in etat()[1],etat())
sh("input tap 540 1312");verifier("fiche : pause",attendre(lambda:etat()[0]=="pause" and not en_lecture()),etat())
toucher("Accueil");verifier("fiche quittée : silence",attendre(lambda:etat()[0]=="absent" and not en_lecture()),etat())
toucher("Écouter sans rouler");verifier("simulation : lecture",attendre(lambda:etat()[0]=="lecture" and en_lecture()),etat());time.sleep(9);ecran("2-simulation")
sh("input tap 760 1760");time.sleep(1.5);ecran("2b-avance")
sh("settings put system user_rotation 1");time.sleep(3);ecran("2c-paysage");verifier("rotation : le récit continue",etat()[0]=="lecture" and en_lecture(),etat());sh("settings put system user_rotation 0");time.sleep(3)
toucher("Voir le trajet");time.sleep(1.5);ecran("2d-trajet");toucher("Conduite");time.sleep(1)
un=etat()[1]
sh(f"am broadcast -n {P}/.FauxMaps");time.sleep(2)
verifier("annonce type Maps : pause",etat()[0]=="pause" and not en_lecture(),etat());ecran("3-annonce")
verifier("annonce finie : reprise seule",attendre(lambda:etat()[0]=="lecture" and en_lecture(),8) and etat()[1]==un,etat())
adb("emu","gsm","call","5551234");time.sleep(6);print("info  sonnerie :",etat()[0]);ecran("3b-appel")
sh("input keyevent KEYCODE_CALL");verifier("appel décroché : pause",attendre(lambda:etat()[0]=="pause" and not en_lecture(),10),etat());time.sleep(3);ecran("3c-decroche")
print("info  mode",re.findall(r"Actual mode = \w+",sh("dumpsys audio")))
adb("emu","gsm","cancel","5551234");verifier("appel fini : reprise seule",attendre(lambda:etat()[0]=="lecture" and en_lecture(),20) and etat()[1]==un,etat())
sh(f"am start -n {P}/.MainActivity")
time.sleep(3);print("dispatch:",repr(sh("cmd media_session dispatch pause 2>&1")));verifier("touche pause",attendre(lambda:etat()[0]=="pause" and not en_lecture()),etat())
sh(f"am broadcast -n {P}/.FauxMaps");time.sleep(6);verifier("une annonce ne relance pas une pause voulue",etat()[0]=="pause" and not en_lecture(),etat())
sh("cmd media_session dispatch play");verifier("touche lecture",attendre(lambda:etat()[0]=="lecture" and en_lecture()),etat())
sh("cmd media_session dispatch next");verifier("touche suivant : autre récit",attendre(lambda:etat()[0]=="lecture" and etat()[1]!=un),etat())
deux=etat()[1];sh("cmd media_session dispatch previous");time.sleep(3);verifier("touche précédent : même récit relancé",etat()==("lecture",deux) and en_lecture(),etat())
toucher("Pause");verifier("bouton Pause",attendre(lambda:etat()[0]=="pause"),etat());time.sleep(1);ecran("4-pause")
toucher("Reprendre");verifier("bouton Reprendre",attendre(lambda:etat()[0]=="lecture" and en_lecture()),etat())
toucher("Passer");verifier("bouton Passer",attendre(lambda:etat()[0]=="lecture" and etat()[1]!=deux),etat())
trois=etat()[1];ecran("4b-nom-long");time.sleep(2);toucher("Réécouter");time.sleep(3);verifier("bouton Réécouter",etat()==("lecture",trois) and en_lecture(),etat())
sh("cmd statusbar expand-notifications");time.sleep(3);ecran("5-notification");sh("cmd statusbar collapse");time.sleep(1)
toucher("Quitter la visite");time.sleep(1);ecran("5b-confirmer");toucher("Arrêter");time.sleep(3);verifier("arrêt",etat()[0]=="absent" and not en_lecture(),etat())
import os
if os.path.exists('essai/court'):
    sh('settings put system font_scale 1.3');sh(f'am start -n {P}/.MainActivity');time.sleep(3);ecrans('-grand-texte');toucher('Accueil');sh('input swipe 540 1800 540 600');time.sleep(1);toucher('Écouter sans rouler');time.sleep(9);ecran('2-grand-texte');print('ECHECS :',echecs or 'aucun');sys.exit(bool(echecs))
# Vraie visite : GPS joué autour de Mâcon et Solutré, à l'aller puis au retour, 60 m/s
import math
src=open("app/src/main/java/com/routecontee/app/SimulationRoute.java").read()
R=[tuple(map(float,m)) for m in re.findall(r"\{\s*(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)\s*\}",src)]
def dist(a,b):return math.hypot((b[0]-a[0])*111195,(b[1]-a[1])*111195*math.cos(math.radians(a[0])))
pts=[];reste=0
for a,b in zip(R,R[1:]):
    L=dist(a,b);x=reste
    while x<L:pts.append((a[0]+(b[0]-a[0])*x/L,a[1]+(b[1]-a[1])*x/L));x+=60
    reste=x-L
def statut():
    d=sh("dumpsys notification --noredact");i=d.find("pkg="+P);m=re.search(r"android.text=\S+ \((.*?)\)\n",d[i:],re.S);return m[1] if m else ""
def rouler(route,duree,nom):
    adb("emu","geo","fix",str(route[0][1]),str(route[0][0]));time.sleep(3)
    sh(f"am start -n {P}/.MainActivity");time.sleep(2);toucher("Démarrer la visite");time.sleep(2);sh("input keyevent KEYCODE_HOME")
    vus={};t0=time.time()
    while time.time()-t0<duree:
        k=int(time.time()-t0)
        if k<len(route):adb("emu","geo","fix",str(route[k][1]),str(route[k][0]))
        s=statut()
        if k in (6,95,130,165,200):sh(f"am start -n {P}/.MainActivity");time.sleep(1.5);ecran(f"9-{nom}-{k}");sh("input keyevent KEYCODE_HOME")
        if "\U0001F449" in s:
            t,o=s.split("\U0001F449",1);t=t.strip()
            if t not in vus:vus[t]=o.strip();print("  "+nom,"|",t,"|",vus[t],flush=True);ecran("6-"+nom)
        time.sleep(1)
    sh(f"am start -n {P}/.MainActivity");time.sleep(2);ecran("7-ecran-"+nom);toucher("Voir le trajet");time.sleep(2);ecran("8-trajet-"+nom);toucher("Conduite");time.sleep(1);toucher("Quitter la visite");time.sleep(1);toucher("Arrêter");time.sleep(2)
    return vus
def de(v,n):return next((o for t,o in v.items() if n in t),"")
km=lambda a,b:pts[int(a*1000/60):int(b*1000/60)]
aller=rouler(km(191,209),300,"aller")
verifier("aller : Mâcon à droite",de(aller,"Mâcon").startswith("Sur votre droite"),de(aller,"Mâcon"))
verifier("aller : Solutré à gauche","votre gauche" in de(aller,"Solutré"),de(aller,"Solutré"))
# Oublier l'historique pour rejouer les mêmes récits au retour
sh("am force-stop "+P);sh(f"pm clear {P}")
for p in ("ACCESS_FINE_LOCATION","ACCESS_COARSE_LOCATION","POST_NOTIFICATIONS"):sh(f"pm grant {P} android.permission.{p}")
retour=rouler(km(191,209)[::-1],300,"retour")
verifier("retour : Solutré à droite",de(retour,"Solutré").startswith("Sur votre droite"),de(retour,"Solutré"))
verifier("retour : Mâcon à gauche",de(retour,"Mâcon").startswith("Sur votre gauche"),de(retour,"Mâcon"))
sh('settings put system font_scale 1.3');sh(f'am start -n {P}/.MainActivity');time.sleep(3);ecrans('-grand-texte');toucher('Accueil');toucher('Écouter sans rouler');time.sleep(8);ecran('2-grand-texte')
log=adb("logcat","-d");open(out/"logcat.txt","a").write(log)
verifier("aucun plantage","FATAL EXCEPTION" not in log or P not in log.split("FATAL EXCEPTION",1)[1][:600])
print("ECHECS :",echecs or "aucun");sys.exit(bool(echecs))
