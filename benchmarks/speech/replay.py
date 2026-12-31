"""Replay locked PCM fixtures on Android and measure VAD and native ASR candidates."""
import argparse
from collections import defaultdict
import hashlib
import json
from pathlib import Path
import re
import subprocess
import uuid

from benchmark import APP, CORPUS, distance, fixtures, load, normalize, write

BASELINE = dict(threshold=0.5, min_speech_ms=250, min_silence_ms=500,
                pre_roll_ms=200, retain_short_continuation=False,
                forced_cut_overlap_ms=0, threads=2, whisper_tail_padding_frames=1_000)
PROFILES = {
    "baseline": BASELINE,
    "sensitive": BASELINE | {"threshold": 0.4},
    "strict": BASELINE | {"threshold": 0.6},
    "short-speech": BASELINE | {"min_speech_ms": 160},
    "quick-endpoint": BASELINE | {"min_silence_ms": 350},
    "long-endpoint": BASELINE | {"min_silence_ms": 650},
    "long-preroll": BASELINE | {"pre_roll_ms": 320},
    "retain-tail": BASELINE | {"retain_short_continuation": True},
    "forced-cut-overlap": BASELINE | {"retain_short_continuation": True, "forced_cut_overlap_ms": 320},
    "quiet-tuned": BASELINE | {"min_silence_ms": 480, "retain_short_continuation": True, "forced_cut_overlap_ms": 320},
    "live-dutch": BASELINE | {"min_speech_ms": 160, "min_silence_ms": 300,
                             "retain_short_continuation": True, "forced_cut_overlap_ms": 320,
                             "max_segment_ms": 5_000, "whisper_tail_padding_frames": 500},
    "noisy": BASELINE | {"threshold": 0.6, "min_speech_ms": 300, "min_silence_ms": 450,
                         "pre_roll_ms": 250, "retain_short_continuation": True, "forced_cut_overlap_ms": 320},
    "one-thread": BASELINE | {"threads": 1},
    "four-threads": BASELINE | {"threads": 4},
}


def replay(args):
    clips = fixtures(args.corpus, verify=True)
    ids = args.clip or list(clips)
    if len(set(ids)) != len(ids) or any(id not in clips or not re.fullmatch(r"[a-zA-Z0-9_-]+", id) for id in ids):
        raise ValueError("Select distinct fixture IDs from the corpus.")
    if args.output.exists():
        raise ValueError(f"Output already exists: {args.output}")
    adb = [args.adb] + (["-s", args.serial] if args.serial else [])

    if any(not re.fullmatch(r"[a-zA-Z0-9_-][a-zA-Z0-9_.-]*", value)
           for value in (args.model_id, args.encoder, args.decoder, args.tokens)):
        raise ValueError("Use simple model directory and file names.")
    config = {
        "run_id": uuid.uuid4().hex, "profile": PROFILES[args.profile], "model_id": args.model_id,
        "encoder": args.encoder, "decoder": args.decoder, "tokens": args.tokens,
        "fixtures": [], "vad_only": args.vad_only,
    }
    if args.pin_local_model and not args.vad_only:
        config["local_model_sha256"] = {
            name: subprocess.check_output(adb + ["shell", "run-as", APP, "sha256sum",
                                                f"files/models/{args.model_id}/{name}"],
                                          text=True, timeout=30).split()[0]
            for name in (args.encoder, args.decoder, args.tokens)
        }
    cache = f"cache/speech-replay/{config['run_id']}"

    def push(name, content):
        subprocess.run(adb + ["shell", "-T", f"run-as {APP} tee {cache}/{name} > /dev/null"],
                       input=content, check=True, timeout=30)

    subprocess.run(adb + ["shell", "run-as", APP, "mkdir", "-p", cache], check=True, timeout=20)
    try:
        for id in ids:
            audio = subprocess.check_output(["ffmpeg", "-nostdin", "-v", "error", "-i",
                                             str(args.corpus / clips[id]["file"]), "-f", "s16le",
                                             "-ac", "1", "-ar", "16000", "-"], timeout=30)
            push(f"{id}.pcm", audio)
            config["fixtures"].append({"id": id, "language": clips[id]["language"],
                                       "pcm_sha256": hashlib.sha256(audio).hexdigest()})
        push("input.json", json.dumps(config).encode("utf-8"))
        result = subprocess.check_output(adb + ["shell", "am", "instrument", "-w", "-e", "class",
                                                 APP + ".SpeechReplayTest", "-e", "phase4Replay", config["run_id"],
                                                 APP + ".test/androidx.test.runner.AndroidJUnitRunner"],
                                         text=True, timeout=args.timeout)
        if "OK (1 test)" not in result:
            raise RuntimeError(f"Replay test failed:\n{result}")
        report = json.loads(subprocess.check_output(adb + ["exec-out", "run-as", APP, "cat",
                                                           f"{cache}/result.json"], timeout=20))
        if report["run_id"] != config["run_id"]:
            raise RuntimeError("The Android result is from an earlier run.")
        for row in report["results"]:
            row["audio_sha256"] = clips[row["id"]]["sha256"]
        report.update(profile=args.profile, config=config, corpus_version=load(args.corpus / "manifest.json")["version"],
                      fingerprint=subprocess.check_output(adb + ["shell", "getprop", "ro.build.fingerprint"],
                                                          text=True, timeout=20).strip())
        write(args.output, report)
        print(json.dumps(summarize(report, clips), indent=2))
    finally:
        subprocess.run(adb + ["shell", "run-as", APP, "rm", f"{cache}/input.json",
                              f"{cache}/result.json", *(f"{cache}/{id}.pcm" for id in ids)],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20, check=False)
        subprocess.run(adb + ["shell", "run-as", APP, "rmdir", cache], stdout=subprocess.DEVNULL,
                       stderr=subprocess.DEVNULL, timeout=20, check=False)


def summarize(report, clips):
    groups = defaultdict(list)
    for row in report["results"]:
        clip = clips[row["id"]]
        groups[clip["language"], clip["condition"]].append((row, clip))
    result = []
    vad_only = report["config"].get("vad_only", False)
    for (language, condition), rows in sorted(groups.items()):
        errors = words = false_alarms = cuts = decode_ms = audio_ms = endpoints = peak_pss = 0
        for row, clip in rows:
            ref = normalize(clip["source"])
            hyp = normalize(" ".join(segment.get("stabilized_source", segment["source"]) for segment in row["segments"]))
            words += len(ref)
            errors += distance(ref, hyp) if ref else 0
            false_alarms += len(hyp) if not ref else 0
            cuts += sum(segment["forced_cut"] for segment in row["segments"])
            endpoints += len(row["segments"])
            decode_ms += row["decode_ms"]
            audio_ms += row["audio_ms"]
            peak_pss = max(peak_pss, row.get("peak_sampled_pss_kib", 0))
        result.append(dict(language=language, condition=condition,
                           wer=errors / words if words and not vad_only else None,
                           false_alarm_words=None if vad_only else false_alarms,
                           endpoints=endpoints, forced_cuts=cuts,
                           decode_to_fixture_audio=None if vad_only else decode_ms / audio_ms,
                           peak_sampled_pss_kib=peak_pss))
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("profile", choices=PROFILES)
    parser.add_argument("output", type=Path)
    parser.add_argument("--corpus", type=Path, default=CORPUS)
    parser.add_argument("--clip", action="append")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial")
    parser.add_argument("--timeout", type=int, default=900)
    parser.add_argument("--vad-only", action="store_true", help="Measure endpointing without running the recognizer.")
    parser.add_argument("--model-id", default="whisper-tiny-multilingual-int8")
    parser.add_argument("--pin-local-model", action="store_true",
                        help="Replay existing local candidate files using recorded SHA-256 pins.")
    parser.add_argument("--encoder", default="tiny-encoder.int8.onnx")
    parser.add_argument("--decoder", default="tiny-decoder.int8.onnx")
    parser.add_argument("--tokens", default="tiny-tokens.txt")
    replay(parser.parse_args())


if __name__ == "__main__":
    main()
