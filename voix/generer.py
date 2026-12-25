"""Usage : generer.py <voix> <début du titre> <sortie.wav>"""
import pathlib, re, sys, time
import numpy as np, soundfile as sf, torch
from qwen_tts import Qwen3TTSModel

voix, titre, sortie = sys.argv[1:4]
source = pathlib.Path("app/src/main/assets/recits-morillon-sainte-hermine.txt").read_text(encoding="utf-8")
blocs = [b.split("\n", 1) for b in re.split(r"^## ", source, flags=re.M)[1:]]
texte = next(" ".join(c.split()) for t, c in blocs if t.startswith(titre))
# Groupes de phrases d'environ 280 caractères : assez longs pour garder le ton, assez courts pour rester stables.
morceaux = [""]
for phrase in re.split(r"(?<=[.!?])\s+", texte):
    if morceaux[-1] and len(morceaux[-1]) + len(phrase) > 280: morceaux.append("")
    morceaux[-1] = (morceaux[-1] + " " + phrase).strip()
assert " ".join(morceaux) == texte
modele = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-Base", device_map="cpu", dtype=torch.float32, attn_implementation="sdpa")
ref = pathlib.Path("refs") / f"{voix}.wav"; transcription = ref.with_suffix(".txt")
if transcription.exists():
    prompt = modele.create_voice_clone_prompt(ref_audio=str(ref), ref_text=transcription.read_text(encoding="utf-8"))
else:
    prompt = modele.create_voice_clone_prompt(ref_audio=str(ref), x_vector_only_mode=True)
parties, debut = [], time.time()
for i, morceau in enumerate(morceaux):
    for essai in range(3):
        torch.manual_seed(42 + 100 * essai + i)
        wavs, sr = modele.generate_voice_clone(text=morceau, language="French", voice_clone_prompt=prompt, max_new_tokens=600)
        duree = len(wavs[0]) / sr
        rythme = len(morceau) / duree
        print(f"morceau {i+1}/{len(morceaux)} essai {essai+1} : {duree:.1f} s, {rythme:.1f} car/s, écoulé {time.time()-debut:.0f} s", flush=True)
        if 9 <= rythme <= 22: break  # sinon : texte sauté ou répétition
    parties += [np.asarray(wavs[0], dtype=np.float32), np.zeros(int(sr * 0.35), dtype=np.float32)]
audio = np.concatenate(parties[:-1])
sf.write(sortie, audio, sr)
total = len(audio) / sr
print(f"TOTAL {total:.1f} s d'audio, {time.time()-debut:.0f} s de calcul, rapport {(time.time()-debut)/total:.1f}")
