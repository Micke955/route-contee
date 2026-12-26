"""Usage : generer.py <département> <lot> <lots>. Récits lus par le conteur, vérifiés à l'oreille par Whisper."""
import difflib, json, pathlib, re, sys, unicodedata
import numpy as np, soundfile as sf, torch, torchaudio
from faster_whisper import WhisperModel
from num2words import num2words
from qwen_tts import Qwen3TTSModel
dep, lot, lots = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
blocs = [b.split("\n", 1) for b in pathlib.Path(f"bibliotheque/recits-{dep}.txt").read_text(encoding="utf-8").split("## ")[1:]]
# Ce qui est déjà publié avec le même texte n'est pas refait.
deja = pathlib.Path(f"deja/{dep}.tsv")
fait = {l.split("\t")[0]: l.split("\t")[5] for l in deja.read_text(encoding="utf-8").split("\n") if l} if deja.exists() else {}
blocs = [b for b in blocs if fait.get(b[0].split(" | ")[0].strip()) != " ".join(b[1].split())]
print(len(blocs), "récits à enregistrer")
sortie = pathlib.Path("audio"); sortie.mkdir(exist_ok=True); rapport = []
if lot >= len(blocs): sys.exit()
def lettres(s):
    s = re.sub(r"(\d) (\d{3})\b", r"\1\2", s)
    s = re.sub(r"\d+", lambda m: num2words(int(m[0]), lang="fr"), s)
    s = unicodedata.normalize("NFD", s.lower().replace("œ", "oe")); s = "".join(c for c in s if not unicodedata.combining(c))
    return "".join(re.findall(r"[a-z]+", s))
def decouper(t):
    # Une phrase trop courte, seule, sort muette : elle reste avec sa voisine.
    m = [""]
    for p in re.split(r"(?<=[.!?])\s+", t):
        if m[-1] and len(m[-1]) + len(p) > 260 and len(p) >= 45: m.append("")
        m[-1] = (m[-1] + " " + p).strip()
    return m
modele = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-Base", device_map="cpu", dtype=torch.float32, attn_implementation="sdpa")
oreille = WhisperModel("small", device="cpu", compute_type="int8")
prompt = modele.create_voice_clone_prompt(ref_audio="refs/conteur.wav", ref_text=pathlib.Path("refs/conteur.txt").read_text(encoding="utf-8"))
for n, (tete, corps) in enumerate(blocs):
    if n % lots != lot: continue
    ident, titre = [x.strip() for x in tete.split(" | ")]; parties, notes = [], []
    # Une ligne vide dans le texte = un silence plus long.
    morceaux = [(m, .8 if k == len(d) - 1 else .35) for p in re.split(r"\n\s*\n", corps.strip()) for d in [decouper(" ".join(p.split()))] for k, m in enumerate(d)]
    for i, (m, silence) in enumerate(morceaux):
        meilleur = None
        for essai in range(4):
            torch.manual_seed(42 + 100 * essai + i)
            wavs, sr = modele.generate_voice_clone(text=m, language="French", voice_clone_prompt=prompt, max_new_tokens=600)
            onde = np.asarray(wavs[0], dtype=np.float32); rythme = len(m) / (len(onde) / sr)
            entendu = " ".join(s.text for s in oreille.transcribe(torchaudio.functional.resample(torch.from_numpy(onde.copy()), sr, 16000).numpy(), language="fr", beam_size=3)[0]).strip()
            score = difflib.SequenceMatcher(None, lettres(m), lettres(entendu), autojunk=False).ratio(); note = score - (.2 if not 10 <= rythme <= 21 else 0)
            if meilleur is None or note > meilleur[0]: meilleur = (note, score, rythme, onde, entendu, essai + 1)
            if note >= .95: break
        note, score, rythme, onde, entendu, essais = meilleur
        notes.append(dict(score=round(score, 3), rythme=round(rythme, 1), essais=essais, texte=m, entendu=entendu)); parties += [onde, np.zeros(int(sr * silence), dtype=np.float32)]
    audio = np.concatenate(parties); sf.write(sortie / f"{ident}.wav", audio, sr)
    rapport.append(dict(id=int(ident), titre=titre, duree=round(len(audio) / sr, 1), parties=notes)); print(titre, [x["score"] for x in notes], flush=True)
(sortie / f"rapport-{lot}.json").write_text(json.dumps(rapport, ensure_ascii=False), encoding="utf-8")
