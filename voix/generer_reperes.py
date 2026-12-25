"""Usage : generer_reperes.py <lot> <lots>. Annonces courtes « où regarder », voix du conteur."""
import difflib, hashlib, json, pathlib, re, sys, unicodedata
import numpy as np, soundfile as sf, torch, torchaudio
from faster_whisper import WhisperModel
from qwen_tts import Qwen3TTSModel

lot, lots = int(sys.argv[1]), int(sys.argv[2])
source = pathlib.Path("app/src/main/assets/recits-morillon-sainte-hermine.txt").read_text(encoding="utf-8")
phrases = pathlib.Path("voix/reperes.txt").read_text(encoding="utf-8").split("\n")
phrases = [p.strip() for p in phrases if p.strip()] + [l.split("|")[4].strip() for l in source.split("\n") if l.startswith("## ")]
assert len(phrases) == 18 + 49
CHIFFRES = {"1": "un", "2": "deux", "3": "trois", "4": "quatre", "5": "cinq", "6": "six", "7": "sept", "8": "huit", "9": "neuf", "10": "dix", "15": "quinze", "km": "kilometres"}

def lettres(s):
    s = unicodedata.normalize("NFD", s.lower().replace("œ", "oe")); s = "".join(c for c in s if not unicodedata.combining(c))
    return "".join(CHIFFRES.get(m, m) for m in re.findall(r"[a-z]+|\d+", s))

modele = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-Base", device_map="cpu", dtype=torch.float32, attn_implementation="sdpa")
oreille = WhisperModel("small", device="cpu", compute_type="int8")
prompt = modele.create_voice_clone_prompt(ref_audio="refs/conteur.wav", ref_text=pathlib.Path("refs/conteur.txt").read_text(encoding="utf-8"))
sortie = pathlib.Path("audio"); sortie.mkdir(exist_ok=True); rapport = []
for n, phrase in enumerate(phrases):
    if n % lots != lot: continue
    meilleur = None
    for essai in range(6):
        torch.manual_seed(42 + 100 * essai)
        wavs, sr = modele.generate_voice_clone(text=phrase, language="French", voice_clone_prompt=prompt, max_new_tokens=160)
        onde = np.asarray(wavs[0], dtype=np.float32)
        # Coupe les blancs de début et de fin.
        fort = np.flatnonzero(np.abs(onde) > 0.012)
        if len(fort): onde = onde[max(0, fort[0] - int(.05 * sr)): fort[-1] + int(.12 * sr)]
        rythme = len(phrase) / (len(onde) / sr)
        entendu = " ".join(s.text for s in oreille.transcribe(torchaudio.functional.resample(torch.from_numpy(onde.copy()), sr, 16000).numpy(), language="fr", beam_size=3)[0]).strip()
        score = difflib.SequenceMatcher(None, lettres(phrase), lettres(entendu), autojunk=False).ratio()
        note = score - (0.2 if not 8 <= rythme <= 21 else 0)
        if meilleur is None or note > meilleur[0]: meilleur = (note, score, rythme, onde, entendu)
        if note >= 0.95: break
    note, score, rythme, onde, entendu = meilleur
    nom = hashlib.sha256(phrase.encode("utf-8")).hexdigest()[:16]
    sf.write(sortie / f"{nom}.wav", np.concatenate([onde, np.zeros(int(sr * .35), dtype=np.float32)]), sr)
    rapport.append({"phrase": phrase, "fichier": nom, "score": round(score, 3), "rythme": round(rythme, 1), "essais": essai + 1, "entendu": entendu})
    print("REPERE", json.dumps(rapport[-1], ensure_ascii=False), flush=True)
(sortie / f"rapport-{lot}.json").write_text(json.dumps(rapport, ensure_ascii=False), encoding="utf-8")
