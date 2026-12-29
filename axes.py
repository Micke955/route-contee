"""Usage : axes.py <bibliothèque>. Routes entre villes voisines, avec la vitesse de chaque tronçon."""
import json, math, sys, time, urllib.parse, urllib.request
V = """Paris:75 Lille:59 Dunkerque:59 Valenciennes:59 Maubeuge:59 Calais:62 Boulogne-sur-Mer:62 Arras:62 Amiens:80 Abbeville:80 Péronne:80 Beauvais:60 Compiègne:60 Laon:02 Saint-Quentin:02 Soissons:02 Charleville-Mézières:08 Reims:51 Châlons-en-Champagne:51 Épernay:51 Troyes:10 Bar-sur-Aube:10 Chaumont:52 Langres:52 Saint-Dizier:52 Bar-le-Duc:55 Verdun:55 Metz:57 Sarreguemines:57 Thionville:57 Nancy:54 Lunéville:54 Épinal:88 Saint-Dié-des-Vosges:88 Strasbourg:67 Haguenau:67 Colmar:68 Mulhouse:68 Belfort:90 Montbéliard:25 Besançon:25 Pontarlier:25 Vesoul:70 Dole:39 Lons-le-Saunier:39 Dijon:21 Beaune:21 Montbard:21 Chalon-sur-Saône:71 Mâcon:71 Autun:71 Paray-le-Monial:71 Nevers:58 Clamecy:58 Cosne-Cours-sur-Loire:58 Auxerre:89 Sens:89 Avallon:89 Orléans:45 Montargis:45 Pithiviers:45 Chartres:28 Châteaudun:28 Dreux:28 Blois:41 Vendôme:41 Romorantin-Lanthenay:41 Tours:37 Chinon:37 Loches:37 Bourges:18 Vierzon:18 Saint-Amand-Montrond:18 Châteauroux:36 Argenton-sur-Creuse:36 Melun:77 Provins:77 Meaux:77 Rouen:76 "Le Havre":76 Dieppe:76 Évreux:27 Caen:14 Lisieux:14 Bayeux:14 Cherbourg-en-Cotentin:50 Saint-Lô:50 Avranches:50 Alençon:61 Argentan:61 Flers:61 "Le Mans":72 Sablé-sur-Sarthe:72 Laval:53 Mayenne:53 Rennes:35 Saint-Malo:35 Fougères:35 Redon:35 Saint-Brieuc:22 Guingamp:22 Dinan:22 Loudéac:22 Brest:29 Quimper:29 Morlaix:29 Carhaix-Plouguer:29 Vannes:56 Lorient:56 Pontivy:56 Ploërmel:56 Nantes:44 Saint-Nazaire:44 Châteaubriant:44 Angers:49 Cholet:49 Saumur:49 "La Roche-sur-Yon":85 "Les Sables-d'Olonne":85 Fontenay-le-Comte:85 Niort:79 Bressuire:79 Poitiers:86 Châtellerault:86 Montmorillon:86 "La Rochelle":17 Saintes:17 Royan:17 Angoulême:16 Confolens:16 Limoges:87 Bellac:87 Guéret:23 Aubusson:23 Tulle:19 Brive-la-Gaillarde:19 Ussel:19 Périgueux:24 Bergerac:24 Bordeaux:33 Arcachon:33 Libourne:33 Langon:33 Mont-de-Marsan:40 Dax:40 Bayonne:64 Pau:64 Agen:47 Marmande:47 Villeneuve-sur-Lot:47 Cahors:46 Figeac:46 Montauban:82 Toulouse:31 Saint-Gaudens:31 Auch:32 Condom:32 Tarbes:65 Lannemezan:65 Foix:09 Saint-Girons:09 Albi:81 Castres:81 Rodez:12 Millau:12 Villefranche-de-Rouergue:12 Carcassonne:11 Narbonne:11 Perpignan:66 Prades:66 Font-Romeu-Odeillo-Via:66 Béziers:34 Montpellier:34 Lodève:34 Nîmes:30 Alès:30 Mende:48 Saint-Chély-d'Apcher:48 Aurillac:15 Saint-Flour:15 "Le Puy-en-Velay":43 Brioude:43 Clermont-Ferrand:63 Thiers:63 Montluçon:03 Moulins:03 Vichy:03 Roanne:42 Saint-Étienne:42 Lyon:69 Villefranche-sur-Saône:69 Bourg-en-Bresse:01 Oyonnax:01 Annecy:74 Thonon-les-Bains:74 Chamonix-Mont-Blanc:74 Chambéry:73 Albertville:73 Saint-Jean-de-Maurienne:73 Bourg-Saint-Maurice:73 Grenoble:38 Bourgoin-Jallieu:38 "La Mure":38 Valence:26 Montélimar:26 Die:26 Privas:07 Aubenas:07 Annonay:07 Gap:05 Briançon:05 Digne-les-Bains:04 Manosque:04 Barcelonnette:04 Castellane:04 Avignon:84 Carpentras:84 Apt:84 Arles:13 Aix-en-Provence:13 Marseille:13 Toulon:83 Draguignan:83 Brignoles:83 Cannes:06 Nice:06 Ajaccio:2A Porto-Vecchio:2A Sartène:2A Bastia:2B Corte:2B Calvi:2B"""
import shlex
noms = [x.rsplit(":", 1) for x in shlex.split(V.replace("'", "\\'"))]
UA = {"User-Agent": "RouteContee/1.0 (https://github.com/Micke955/route-contee)"}
def lire(u):
    for i in range(8):
        try: return json.load(urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=60))
        except Exception as e: print("essai", e, flush=True); time.sleep(4 * (i + 1))
    return None
P = {}
for n, d in noms:
    r = lire("https://geo.api.gouv.fr/communes?" + urllib.parse.urlencode(dict(nom=n, codeDepartement=d, fields="nom,centre,mairie", boost="population", limit=1)))
    if not r: print("absente", n, d); continue
    c = (r[0].get("mairie") or r[0]["centre"])["coordinates"]; P[n] = (c[1], c[0], d)
def dist(a, b):
    k = math.cos(math.radians((a[0] + b[0]) / 2)); return math.hypot((a[0] - b[0]) * 111.2, (a[1] - b[1]) * 111.2 * k)
L = list(P); paires = []
for i, a in enumerate(L):
    for b in L[i + 1:]:
        A, B = P[a], P[b]
        if (A[2] in ("2A", "2B")) != (B[2] in ("2A", "2B")): continue
        D = dist(A, B)
        # Voisines : aucune autre ville nettement entre les deux.
        if D < 190 and not any(c not in (a, b) and dist(A, P[c]) ** 2 + dist(P[c], B) ** 2 < .92 * D * D for c in L): paires.append((a, b))
print(len(P), "villes,", len(paires), "routes", flush=True)
out = []
for a, b in paires:
    A, B = P[a], P[b]
    r = lire("https://routing.openstreetmap.de/routed-car/route/v1/driving/%f,%f;%f,%f?overview=full&geometries=geojson&steps=true&annotations=duration,distance" % (A[1], A[0], B[1], B[0]))
    time.sleep(1.1)
    if not r or r.get("code") != "Ok": print("raté", a, b); continue
    r = r["routes"][0]; c = r["geometry"]["coordinates"]; t = r["legs"][0]["annotation"]["duration"]
    # Un point toutes les 5 secondes environ.
    pts = [[round(c[0][1], 5), round(c[0][0], 5), 0]]; s = 0
    for (x, y), d in zip(c[1:], t):
        s += d
        if s - pts[-1][2] >= 5: pts.append([round(y, 5), round(x, 5), round(s, 1)])
    noms_r = []; s = 0
    for e in r["legs"][0]["steps"]:
        noms_r.append([round(s), e.get("ref") or e.get("name", "")]); s += e["duration"]
    out.append(dict(de=a, a=b, km=round(r["distance"] / 1000), min=round(r["duration"] / 60), pts=pts, routes=noms_r))
json.dump(out, open("axes.json", "w"), ensure_ascii=False)
print(len(out), "routes enregistrées")
