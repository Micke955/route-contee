"""Usage : index.py <département> <nom>. Écrit la liste des récits enregistrés, lue par l'application."""
import glob, json, pathlib, subprocess, sys
dep, nom = sys.argv[1:3]
lieux = json.load(open(f"bibliotheque/lieux-{dep}.json")); lignes = []; sources = [f"# Sources, {nom}\n", ("Histoires courtes écrites pour Route Contée. Pour en savoir plus, les articles de Wikipédia sur chaque sujet (licence CC BY-SA 4.0).\n" if dep.startswith("R") else "Récits écrits à partir d'articles de Wikipédia (textes sous licence CC BY-SA 4.0, https://creativecommons.org/licenses/by-sa/4.0/deed.fr), partagés sous la même licence.\n")]
for b in pathlib.Path(f"bibliotheque/recits-{dep}.txt").read_text(encoding="utf-8").split("## ")[1:]:
    tete, corps = b.split("\n", 1); ident, titre = [x.strip() for x in tete.split(" | ")]
    f = pathlib.Path(f"audio/{ident}.ogg")
    if not f.exists(): print("sans audio", titre); continue
    s = round(float(subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", str(f)], capture_output=True, text=True).stdout))
    l = lieux[ident]; lignes.append((l["lat"], l["lon"], "\t".join([ident, f"{l['lat']:.5f}", f"{l['lon']:.5f}", str(s), titre, " ".join(corps.split())])))
    sources.append(f"- {titre} : {'https://fr.wikipedia.org/wiki/' + l['article'].replace(' ', '_') if ident.startswith(('9000000', '910')) else 'https://fr.wikipedia.org/?curid=' + ident} ({l['article']})")
out = pathlib.Path("sortie"); out.mkdir(exist_ok=True)
(out / f"{dep}.tsv").write_text("\n".join(x[2] for x in lignes) + "\n", encoding="utf-8")
(out / f"SOURCES-{dep}.md").write_text("\n".join(sources) + "\n", encoding="utf-8")
t = out / ("regions.tsv" if dep.startswith("R") else "departements.tsv"); reste = [x for x in t.read_text(encoding="utf-8").split("\n") if x and not x.startswith(dep + "\t")] if t.exists() else []
la, lo = [x[0] for x in lignes], [x[1] for x in lignes]
reste.append("\t".join([dep, nom, *(f"{v:.4f}" for v in (min(la), max(la), min(lo), max(lo))), str(len(lignes))]))
t.write_text("\n".join(sorted(reste)) + "\n", encoding="utf-8"); print(len(lignes), "récits")
