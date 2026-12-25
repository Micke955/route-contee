"""Crée les extraits de référence des voix d'essai (deux voix inventées, un enregistrement CC BY 4.0)."""
import pathlib, urllib.request
import soundfile as sf, torch
from qwen_tts import Qwen3TTSModel

out = pathlib.Path("refs"); out.mkdir(exist_ok=True)
TEXTE = ("Approchez, je vais vous raconter une histoire. Elle commence il y a très longtemps, "
         "au bord d'une rivière, dans un village que presque personne ne connaît. Et pourtant, ce qui s'y est passé est incroyable.")
VOIX = {
    "conteur": "A warm, deep male voice, about fifty years old. Native French speaker from France with a neutral Parisian "
               "accent and no foreign accent at all. A captivating radio storyteller: calm, lively, expressive, a hint of humour, natural pauses.",
    "conteuse": "A warm, bright female voice, about forty years old. Native French speaker from France with a neutral Parisian "
                "accent and no foreign accent at all. A captivating radio storyteller: intimate, lively, expressive, a smile in the voice, natural pauses.",
}
modele = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign", device_map="cpu", dtype=torch.float32, attn_implementation="sdpa")
for nom, description in VOIX.items():
    torch.manual_seed(42)
    wavs, sr = modele.generate_voice_design(text=TEXTE, language="French", instruct=description, max_new_tokens=400)
    sf.write(out / f"{nom}.wav", wavs[0], sr)
    (out / f"{nom}.txt").write_text(TEXTE, encoding="utf-8")
    print(nom, round(len(wavs[0]) / sr, 1), "s", flush=True)
# CML-TTS, sélection Kyutai, CC BY 4.0 : https://huggingface.co/kyutai/tts-voices
urllib.request.urlretrieve("https://huggingface.co/kyutai/tts-voices/resolve/main/cml-tts/fr/10087_11650_000028-0002_enhanced.wav", out / "lecteur.wav")
