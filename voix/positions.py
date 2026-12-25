import json,urllib.parse,urllib.request
T="""Morillon|Chartreuse de Mélan|Cluses|Bonneville (Haute-Savoie)|La Roche-sur-Foron|Salève|Saint-Julien-en-Genevois|Fort l'Écluse|Valserhône|Bellegarde-sur-Valserine|Pertes du Rhône|Oyonnax|Lac de Sylans|Nantua|Lac de Nantua|Abbatiale Saint-Michel de Nantua|Viaduc de Nantua|Monastère royal de Brou|Bourg-en-Bresse|Mâcon|Roche de Solutré|Abbaye de Cluny|Cluny|Charolles|Basilique du Sacré-Cœur de Paray-le-Monial|Paray-le-Monial|Pont-canal de Digoin|Digoin|Moulins (Allier)|Jacquemart de Moulins|Souvigny|Prieuré Saint-Pierre de Souvigny|Commentry|Montluçon|Château des ducs de Bourbon (Montluçon)|Gare de Montluçon-Ville|Boussac (Creuse)|Château de Boussac|Étang des Landes|Guéret|Parc animalier des monts de Guéret|Les loups de Chabrières|Forêt de Chabrières|La Souterraine|Église Notre-Dame de La Souterraine|Magnac-Laval|Le Dorat|Collégiale Saint-Pierre du Dorat|Lussac-les-Châteaux|Grotte de La Marche|Civaux|Centrale nucléaire de Civaux|Nécropole mérovingienne de Civaux|Nouaillé-Maupertuis|Bataille de Poitiers (1356)|Poitiers|Église Sainte-Radegonde de Poitiers|Lusignan (Vienne)|Château de Lusignan|Sanxay|Site gallo-romain de Sanxay|Théâtre antique de Sanxay|Nécropole de Bougon|Tumulus de Bougon|Saint-Maixent-l'École|Niort|Donjon de Niort|Marais poitevin|Coulon (Deux-Sèvres)|Nieul-sur-l'Autise|Abbaye de Nieul-sur-l'Autise|Abbaye Saint-Vincent de Nieul-sur-l'Autise|Maillezais|Abbaye de Maillezais|Abbaye Saint-Pierre de Maillezais|Fontenay-le-Comte|Sainte-Hermine|Taninges""".split("|")
r={}
for i in range(0,len(T),40):
    u="https://fr.wikipedia.org/w/api.php?"+urllib.parse.urlencode(dict(action="query",format="json",prop="coordinates",redirects=1,colimit="max",titles="|".join(T[i:i+40])))
    d=json.load(urllib.request.urlopen(urllib.request.Request(u,headers={"User-Agent":"RouteContee/1.0 (https://github.com/Micke955/route-contee)"})))["query"]
    al={x["from"]:x["to"] for x in d.get("redirects",[])}
    pos={p["title"]:p.get("coordinates") for p in d["pages"].values()}
    for t in T[i:i+40]:
        c=pos.get(al.get(t,t));r[t]=[c[0]["lat"],c[0]["lon"]] if c else None
print("POS "+json.dumps(r,ensure_ascii=False))
