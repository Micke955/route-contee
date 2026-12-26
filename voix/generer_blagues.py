"""Usage : generer_blagues.py <lot> <lots>. Blagues du conteur : mise en place, silence, chute."""
import difflib, hashlib, json, pathlib, re, sys, unicodedata
import numpy as np, soundfile as sf, torch, torchaudio
from faster_whisper import WhisperModel
from qwen_tts import Qwen3TTSModel

lot, lots = int(sys.argv[1]), int(sys.argv[2])
lignes = [l.strip() for l in pathlib.Path("voix/blagues.txt").read_text(encoding="utf-8").split("\n")]
textes = [[p.strip() for p in l.lstrip("> ").split("|")] for l in lignes if l and l[0] != "#"]

def lettres(s):
    s = unicodedata.normalize("NFD", s.lower().replace("œ", "oe")); s = "".join(c for c in s if not unicodedata.combining(c))
    return "".join(re.findall(r"[a-z0-9]+", s))

modele = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-Base", device_map="cpu", dtype=torch.float32, attn_implementation="sdpa")
oreille = WhisperModel("small", device="cpu", compute_type="int8")
prompt = modele.create_voice_clone_prompt(ref_audio="refs/conteur.wav", ref_text=pathlib.Path("refs/conteur.txt").read_text(encoding="utf-8"))
sortie = pathlib.Path("audio"); sortie.mkdir(exist_ok=True); rapport = []

def dire(texte):
    meilleur = None
    for essai in range(8):
        torch.manual_seed(42 + 100 * essai)
        wavs, sr = modele.generate_voice_clone(text=texte, language="French", voice_clone_prompt=prompt, max_new_tokens=260)
        onde = np.asarray(wavs[0], dtype=np.float32)
        fort = np.flatnonzero(np.abs(onde) > 0.012)
        if not len(fort): continue
        onde = onde[max(0, fort[0] - int(.05 * sr)): fort[-1] + int(.12 * sr)]
        rythme = len(texte) / (len(onde) / sr)
        entendu = " ".join(s.text for s in oreille.transcribe(torchaudio.functional.resample(torch.from_numpy(onde.copy()), sr, 16000).numpy(), language="fr", beam_size=3)[0]).strip()
        score = difflib.SequenceMatcher(None, lettres(texte), lettres(entendu), autojunk=False).ratio()
        note = score - (0.2 if not 7 <= rythme <= 21 else 0)
        if meilleur is None or note > meilleur[0]: meilleur = (note, score, rythme, onde, entendu, sr, essai + 1)
        if note >= 0.95: break
    return meilleur

for n, parties in enumerate(textes):
    if n % lots != lot: continue
    texte = " ".join(parties); morceaux = []; notes = []
    for i, p in enumerate(parties):
        note, score, rythme, onde, entendu, sr, essais = dire(p)
        if i: morceaux.append(np.zeros(int(sr * .9), dtype=np.float32))  # le temps de chercher la réponse
        morceaux.append(onde); notes.append({"texte": p, "entendu": entendu, "score": round(score, 3), "rythme": round(rythme, 1), "essais": essais})
    nom = hashlib.sha256(texte.encode("utf-8")).hexdigest()[:16]
    audio = np.concatenate(morceaux + [np.zeros(int(sr * .35), dtype=np.float32)])
    sf.write(sortie / f"{nom}.wav", audio, sr)
    rapport.append({"fichier": nom, "duree": round(len(audio) / sr, 1), "parties": notes})
    print("BLAGUE", json.dumps(rapport[-1], ensure_ascii=False), flush=True)
(sortie / f"rapport-{lot}.json").write_text(json.dumps(rapport, ensure_ascii=False), encoding="utf-8")
