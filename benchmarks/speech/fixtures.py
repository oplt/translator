"""Generate the v1 synthetic speech evaluation set (espeak-ng 1.52, ffmpeg)."""
import argparse
import hashlib
import json
import math
import subprocess
import tempfile
import wave
from pathlib import Path

PHRASES = {
    "en": ["Good morning.", "The train leaves at half past nine.", "Please bring the blue folder to the meeting, and tell Maria that we can call her after lunch."],
    "nl": ["Goedemorgen.", "De trein vertrekt om half tien.", "Neem de blauwe map mee naar de vergadering en zeg tegen Maria dat we haar na de lunch kunnen bellen."],
    "tr": ["Günaydın.", "Tren saat dokuz buçukta kalkıyor.", "Lütfen mavi dosyayı toplantıya getir ve Maria'ya öğle yemeğinden sonra onu arayabileceğimizi söyle."],
    "de": ["Guten Morgen.", "Der Zug fährt um halb zehn ab.", "Bitte bring die blaue Mappe zur Besprechung und sag Maria, dass wir sie nach dem Mittagessen anrufen können."],
    "fr": ["Bonjour.", "Le train part à neuf heures et demie.", "Apporte le dossier bleu à la réunion et dis à Maria que nous pouvons l’appeler après le déjeuner."],
    "es": ["Buenos días.", "El tren sale a las nueve y media.", "Trae la carpeta azul a la reunión y dile a María que podemos llamarla después del almuerzo."],
    "it": ["Buongiorno.", "Il treno parte alle nove e mezza.", "Porta la cartella blu alla riunione e dì a Maria che possiamo chiamarla dopo pranzo."],
    "pt": ["Bom dia.", "O trem parte às nove e meia.", "Traga a pasta azul para a reunião e diga à Maria que podemos ligar para ela depois do almoço."],
}


def audio(path, language, text, noise, target_seconds):
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "voice.wav"
        command = ["ffmpeg", "-nostdin", "-v", "error", "-y"]
        if text:
            voice = {"en": "en-us", "pt": "pt-br"}.get(language, language)
            subprocess.run(["espeak-ng", "-v", voice, "-w", str(wav), text], check=True)
            with wave.open(str(wav)) as pcm:
                tempo = math.sqrt(pcm.getnframes() / pcm.getframerate() / target_seconds)
            command += ["-i", str(wav)]
        else:
            command += ["-f", "lavfi", "-i", "anullsrc=r=16000:cl=mono", "-t", "10"]
        if text and noise:
            command += ["-f", "lavfi", "-i", "anoisesrc=color=pink:amplitude=0.07:r=16000:seed=17",
                        "-filter_complex", f"[0:a]atempo={tempo:.6f},atempo={tempo:.6f},aresample=16000[voice];[voice][1:a]amix=duration=first:normalize=0,adelay=300,apad=pad_dur=0.8"]
        # Add silence at both edges without truncating speech. Nominal durations are labels.
        if text and not noise:
            command += ["-af", f"atempo={tempo:.6f},atempo={tempo:.6f},adelay=300,apad=pad_dur=0.8"]
        subprocess.run(command + ["-ar", "16000", "-ac", "1", str(path)], check=True)
    return float(subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries", "format=duration",
        "-of", "default=noprint_wrappers=1:nokey=1", str(path),
    ], text=True).strip())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    clips = []
    for language, phrases in PHRASES.items():
        cases = [(f"{n}s", text, PHRASES["en"][i], False)
                 for i, (n, text) in enumerate(zip((1, 3, 10), phrases))]
        cases += [("noise", phrases[1], PHRASES["en"][1], True),
                  ("continuous", " ".join((phrases[2], phrases[1], phrases[2])),
                   " ".join((PHRASES["en"][2], PHRASES["en"][1], PHRASES["en"][2])), False)]
        for label, source, english, noisy in cases:
            clips.append((f"{language}-{label}", language, label, source, english, noisy))
    clips.append(("silence", "en", "silence", "", "", False))
    manifest = []
    for clip, language, condition, source, english, noisy in clips:
        path = args.output / f"{clip}.flac"
        target = {"1s": 1, "3s": 3, "10s": 10, "noise": 3, "continuous": 24, "silence": 10}[condition]
        duration = audio(path, language, source, noisy, target)
        manifest.append(dict(id=clip, language=language, condition=condition, source=source,
                             english=english, file=path.name, duration_s=duration,
                             sha256=hashlib.sha256(path.read_bytes()).hexdigest()))
    (args.output / "manifest.json").write_text(json.dumps({
        "version": "synthetic-v1", "provenance": "Original prompts and synthesized voices. No human recordings.",
        "clips": manifest
    }, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()
