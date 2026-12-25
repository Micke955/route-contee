"""Usage : generer_tout.py <lot> <nombre de lots>. Génère les récits du lot dans audio/<empreinte du texte>.wav."""
import difflib, hashlib, json, pathlib, re, sys, time, unicodedata
import numpy as np, soundfile as sf, torch, torchaudio
from faster_whisper import WhisperModel
from qwen_tts import Qwen3TTSModel

lot, lots = int(sys.argv[1]), int(sys.argv[2])
source = pathlib.Path("app/src/main/assets/recits-morillon-sainte-hermine.txt").read_text(encoding="utf-8")
blocs = [b.split("\n", 1) for b in re.split(r"^## ", source, flags=re.M)[1:]]
recits = [(t.split("|")[0].strip(), " ".join(c.split())) for t, c in blocs]
sortie = pathlib.Path("audio"); sortie.mkdir(exist_ok=True)

def decouper(texte):
    m = [""]
    for phrase in re.split(r"(?<=[.!?])\s+", texte):
        if m[-1] and len(m[-1]) + len(phrase) > 280: m.append("")
        m[-1] = (m[-1] + " " + phrase).strip()
    assert " ".join(m) == texte
    return m

def mots(s):
    s = unicodedata.normalize("NFD", s.lower().replace("œ", "oe")); s = "".join(c for c in s if not unicodedata.combining(c))
    return re.findall(r"[a-z0-9]+", s)

modele = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-Base", device_map="cpu", dtype=torch.float32, attn_implementation="sdpa")
oreille = WhisperModel("small", device="cpu", compute_type="int8")
prompt = modele.create_voice_clone_prompt(ref_audio="refs/conteur.wav", ref_text=pathlib.Path("refs/conteur.txt").read_text(encoding="utf-8"))
rapport = []
for numero, (titre, texte) in enumerate(recits):
    if numero % lots != lot: continue
    parties, notes, debut = [], [], time.time()
    morceaux = decouper(texte)
    for i, morceau in enumerate(morceaux):
        meilleur = None
        for essai in range(4):
            torch.manual_seed(42 + 100 * essai + i)
            wavs, sr = modele.generate_voice_clone(text=morceau, language="French", voice_clone_prompt=prompt, max_new_tokens=600)
            onde = np.asarray(wavs[0], dtype=np.float32); rythme = len(morceau) / (len(onde) / sr)
            # Tableau 16 kHz plutôt qu'un fichier : évite le décodeur PyAV, incompatible ici.
            seize = torchaudio.functional.resample(torch.from_numpy(onde.copy()), sr, 16000).numpy()
            entendu = " ".join(s.text for s in oreille.transcribe(seize, language="fr", beam_size=3)[0])
            score = difflib.SequenceMatcher(None, "".join(mots(morceau)), "".join(mots(entendu)), autojunk=False).ratio()
            note = score - (0.2 if not 10 <= rythme <= 21 else 0)
            if meilleur is None or note > meilleur[0]: meilleur = (note, score, rythme, onde, entendu)
            if note >= 0.93: break
        note, score, rythme, onde, entendu = meilleur
        notes.append({"score": round(score, 3), "rythme": round(rythme, 1), "essais": essai + 1, "texte": morceau, "entendu": entendu.strip()})
        parties += [onde, np.zeros(int(sr * 0.35), dtype=np.float32)]
    empreinte = hashlib.sha256(texte.encode("utf-8")).hexdigest()[:16]
    audio = np.concatenate(parties[:-1]); sf.write(sortie / f"{empreinte}.wav", audio, sr)
    rapport.append({"numero": numero + 1, "titre": titre, "fichier": empreinte, "duree": round(len(audio) / sr, 1), "morceaux": notes})
    print(f"{numero+1} {titre} : {len(audio)/sr:.0f} s, scores {[n['score'] for n in notes]}, essais {[n['essais'] for n in notes]}, calcul {time.time()-debut:.0f} s", flush=True)
(sortie / f"rapport-{lot}.json").write_text(json.dumps(rapport, ensure_ascii=False, indent=1), encoding="utf-8")
