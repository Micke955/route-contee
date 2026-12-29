import difflib, hashlib, json, pathlib, re, unicodedata
import numpy as np, soundfile as sf, torch, torchaudio
from faster_whisper import WhisperModel
from qwen_tts import Qwen3TTSModel
D = ["à quelques kilomètres", "à sept kilomètres environ", "à une dizaine de kilomètres", "à une douzaine de kilomètres", "à une quinzaine de kilomètres"]
P = [f"Plus loin, {c}, {d}." for c in ("sur votre droite", "sur votre gauche", "droit devant vous") for d in D]
def L(s):
    s = unicodedata.normalize("NFD", s.lower().replace("7", "sept").replace("10", "dix").replace("15", "quinze").replace(" km", " kilometres"))
    return "".join(re.findall("[a-z]+", "".join(c for c in s if not unicodedata.combining(c))))
m = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-Base", device_map="cpu", dtype=torch.float32, attn_implementation="sdpa")
o = WhisperModel("small", device="cpu", compute_type="int8")
v = m.create_voice_clone_prompt(ref_audio="refs/conteur.wav", ref_text=pathlib.Path("refs/conteur.txt").read_text(encoding="utf-8"))
pathlib.Path("audio").mkdir(exist_ok=True); R = []
for t in P:
    b = None
    for e in range(6):
        torch.manual_seed(42 + 100 * e)
        w, sr = m.generate_voice_clone(text=t, language="French", voice_clone_prompt=v, max_new_tokens=200)
        x = np.asarray(w[0], dtype=np.float32); r = len(t) / (len(x) / sr)
        h = " ".join(s.text for s in o.transcribe(torchaudio.functional.resample(torch.from_numpy(x.copy()), sr, 16000).numpy(), language="fr", beam_size=3)[0]).strip()
        s = difflib.SequenceMatcher(None, L(t), L(h), autojunk=False).ratio(); n = s - (.2 if not 10 <= r <= 21 else 0)
        if b is None or n > b[0]: b = (n, s, r, x, h, e + 1)
        if n >= .97: break
    n, s, r, x, h, e = b
    sf.write("audio/" + hashlib.sha256(t.encode()).hexdigest()[:16] + ".wav", np.concatenate([x, np.zeros(int(sr * .35), dtype=np.float32)]), sr)
    R.append(dict(texte=t, entendu=h, score=round(s, 3), rythme=round(r, 1), duree=round(len(x) / sr, 1), essais=e)); print(R[-1], flush=True)
json.dump(R, open("audio/rapport.json", "w"), ensure_ascii=False, indent=0)
