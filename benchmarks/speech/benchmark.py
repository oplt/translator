"""Collect device runs and score the same locked speech fixtures locally."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import subprocess
import threading
import time
import unicodedata

APP = "com.livecaption.app"
CORPUS = Path(__file__).with_name("corpus")
TAG = "CaptionMetrics"
STRATEGIES = ("whisper-audio", "offline-asr-text", "streaming-asr-text", "whisper-audio-dual")


def load(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write(path, data):
    with path.open("x", encoding="utf-8") as handle:
        json.dump(data, handle, ensure_ascii=False, indent=2)
        handle.write("\n")


def fixtures(root, verify=False):
    manifest = load(root / "manifest.json")
    if manifest["version"] != "synthetic-v1" and not manifest.get("provenance"):
        raise ValueError("A private corpus requires a version and consent/provenance record.")
    clips = {}
    for clip in manifest["clips"]:
        path = root / clip["file"]
        if clip["id"] in clips or path.resolve().parent != root.resolve():
            raise ValueError("Duplicate fixture ID or invalid audio path.")
        if verify and hashlib.sha256(path.read_bytes()).hexdigest() != clip["sha256"]:
            raise ValueError(f"Fixture checksum mismatch: {path}")
        clips[clip["id"]] = clip
    return clips


def adb(args, *command):
    prefix = [args.adb] + (["-s", args.serial] if args.serial else [])
    return subprocess.check_output(prefix + list(command), text=True, timeout=20).strip()


def summaries(log):
    sessions = {}
    for line in log.splitlines():
        if not line.startswith("session="):
            continue
        fields = dict(field.split("=", 1) for field in line.split())
        session = sessions.setdefault(fields.pop("session"), {})
        if "metric" in fields:
            metric = fields.pop("metric")
            session[metric] = {key: int(value) for key, value in fields.items()}
        elif fields.get("complete") == "1":
            session["complete"] = True
    return {key: value for key, value in sessions.items() if value.get("complete")}


def logcat(args):
    return adb(args, "logcat", "-d", "-v", "raw", "-s", TAG + ":D", "*:S")


def sample_device(args):
    result = {"seconds": time.monotonic()}
    for service in ("battery", "thermalservice", "meminfo"):
        try:
            extra = (APP,) if service == "meminfo" else ()
            result[service] = adb(args, "shell", "dumpsys", service, *extra)
        except (subprocess.SubprocessError, OSError):
            result[service] = None
    return result


def numeric_summary(metrics, samples):
    for stage in ("recognition", "translation"):
        for kind in ("final", "partial"):
            prefix = f"{stage}_{kind}"
            audio = metrics.get(prefix + "_decoded_audio_ms", {}).get("total", 0)
            if audio:
                metrics[prefix + "_rtf"] = metrics[prefix + "_decode_ms"]["sum"] / audio
    duration = metrics.get("session_duration_ms", {}).get("sum", 0)
    if duration:
        metrics["mean_process_cpu_percent_of_one_core"] = 100 * metrics["process_cpu_ms"]["total"] / duration
    pss = []
    charge = []
    thermal = []
    for sample in samples:
        for field, regex, values in (
            ("meminfo", r"TOTAL PSS:\s*(\d+)", pss),
            ("battery", r"Charge counter:\s*(\d+)", charge),
            ("thermalservice", r"Thermal Status:\s*(\d+)", thermal),
        ):
            match = re.search(regex, sample[field] or "", re.I)
            if match:
                values.append(int(match.group(1)))
    return {
        "sampled_peak_pss_kib": max(pss, default=None),
        "charge_delta_uah": charge[-1] - charge[0] if len(charge) > 1 else None,
        "max_thermal_status": max(thermal, default=None),
    }


def collect(args):
    clips = fixtures(args.corpus, verify=True)
    clip = clips[args.clip]
    if args.output.exists():
        raise ValueError(f"Output already exists: {args.output}")
    previous_property = adb(args, "shell", "getprop", "log.tag." + TAG)
    adb(args, "shell", "setprop", "log.tag." + TAG, "DEBUG")
    try:
        if args.start == "cold":
            adb(args, "shell", "am", "force-stop", APP)
        before = summaries(logcat(args))
        partials = "on" if args.translate_partials else "off"
        print(f"Select {clip['language']} to English. Turn partial translation {partials} and clear caption history.")
        input("Press Enter before tapping Start. Device sampling will begin. ")
        stop = threading.Event()
        samples = []

        def poll():
            while not stop.is_set():
                samples.append(sample_device(args))
                stop.wait(args.sample_interval)

        sampler = threading.Thread(target=poll)
        sampler.start()
        try:
            input("Tap Start, wait until Listening, then press Enter to play the fixture. ")
            for _ in range(args.repeats):
                subprocess.run(["ffplay", "-v", "error", "-nodisp", "-autoexit",
                                str(args.corpus / clip["file"])], check=True)
            input("Tap Stop, wait for the drain to finish, then press Enter. ")
        finally:
            stop.set()
            sampler.join()
        result = {key: val for key, val in summaries(logcat(args)).items() if key not in before}
        if len(result) != 1:
            raise ValueError(f"Expected one completed instrumented session, found {len(result)}")
        session, metrics = result.popitem()
        write(args.output, {
            "fixture": clip["id"], "fixture_sha256": clip["sha256"],
            "corpus_version": load(args.corpus / "manifest.json")["version"],
            "device": adb(args, "shell", "getprop", "ro.product.model"),
            "build_fingerprint": adb(args, "shell", "getprop", "ro.build.fingerprint"),
            "app_build": args.app_build, "tier": args.tier, "start": args.start,
            "strategy": args.strategy, "sample_interval_s": args.sample_interval,
            "translate_partials": args.translate_partials,
            "repeats": args.repeats, "session": session, "metrics": metrics,
            "resources": numeric_summary(metrics, samples), "resource_samples": samples,
        })
    finally:
        adb(args, "shell", "setprop", "log.tag." + TAG, previous_property or '""')


def normalize(text):
    text = unicodedata.normalize("NFC", text).casefold()
    return "".join(char if char.isalnum() or unicodedata.category(char).startswith("M") else " "
                   for char in text).split()


def distance(reference, hypothesis):
    row = list(range(len(hypothesis) + 1))
    for i, expected in enumerate(reference, 1):
        next_row = [i]
        for j, actual in enumerate(hypothesis, 1):
            next_row.append(min(row[j] + 1, next_row[-1] + 1, row[j - 1] + (expected != actual)))
        row = next_row
    return row[-1]


def chrf(pairs):
    precision, recall = [], []
    for n in range(1, 7):
        totals = [0, 0, 0]
        for ref, hyp in pairs:
            ref, hyp = "".join(normalize(ref)), "".join(normalize(hyp))
            a, b = (Counter(text[i:i+n] for i in range(len(text) - n + 1)) for text in (ref, hyp))
            for i, value in enumerate((sum((a & b).values()), sum(a.values()), sum(b.values()))):
                totals[i] += value
        matches, refs, hyps = totals
        if refs:
            precision.append(matches / hyps if hyps else 0)
            recall.append(matches / refs)
    p = sum(precision) / len(precision) if precision else 0
    r = sum(recall) / len(recall) if recall else 0
    return 100 * 5 * p * r / (4 * p + r) if p and r else 0


def score_observations(clips, observations):
    if set(observations) != set(clips):
        raise ValueError("Provide one observation for every fixture, including misses and silence.")
    word_errors = words = char_errors = chars = 0
    false_alarm_words = missed = clipped = 0
    translation_pairs = []
    human = Counter()
    for key, clip in clips.items():
        obs = observations[key]
        ref, hyp = normalize(clip["source"]), normalize(obs["source"])
        if not ref:
            false_alarm_words += len(hyp)
            continue
        missed += not hyp
        if type(obs["clipped"]) is not bool:
            raise ValueError(f"Provide a Boolean clipping annotation for {key}")
        clipped += obs["clipped"]
        word_errors += distance(ref, hyp)
        words += len(ref)
        ref_chars, hyp_chars = "".join(ref), "".join(hyp)
        char_errors += distance(ref_chars, hyp_chars)
        chars += len(ref_chars)
        if clip["language"] != "en":
            if obs["review"] not in {"accurate", "minor", "major", "missing"}:
                raise ValueError(f"Missing human translation review for {key}")
            human[obs["review"]] += 1
            translation_pairs.append((clip["english"], obs["english"]))
    return {
        "wer": word_errors / words, "cer": char_errors / chars,
        "chrf2": chrf(translation_pairs), "human_translation_review": human,
        "missed_clips": missed, "clipped_clips": clipped,
        "silence_false_alarm_words": false_alarm_words,
    }


def score(args):
    print(json.dumps(score_observations(fixtures(args.corpus), load(args.observations)), indent=2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--corpus", type=Path, default=CORPUS)
    commands = parser.add_subparsers(dest="command", required=True)
    run = commands.add_parser("collect")
    run.add_argument("clip")
    run.add_argument("output", type=Path)
    run.add_argument("--adb", default="adb")
    run.add_argument("--serial")
    run.add_argument("--tier", choices=["low", "mid", "high", "emulator"], required=True)
    run.add_argument("--start", choices=["cold", "warm"], required=True)
    run.add_argument("--app-build", required=True)
    run.add_argument("--strategy", choices=STRATEGIES, default=STRATEGIES[0])
    run.add_argument("--translate-partials", action="store_true")
    run.add_argument("--sample-interval", type=float, default=2)
    run.add_argument("--repeats", type=int, default=1)
    results = commands.add_parser("score")
    results.add_argument("observations", type=Path)
    verify = commands.add_parser("verify")
    verify.set_defaults(action=lambda args: print(f"Verified {len(fixtures(args.corpus, verify=True))} clips"))
    run.set_defaults(action=collect)
    results.set_defaults(action=score)
    args = parser.parse_args()
    if args.command == "collect" and (args.repeats < 1 or args.sample_interval <= 0):
        parser.error("Use positive repeat counts and sample intervals.")
    args.action(args)


if __name__ == "__main__":
    main()
