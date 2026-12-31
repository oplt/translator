"""Compare complete, matched translation benchmark runs from instrumented candidate builds."""
import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
from statistics import median

from benchmark import CORPUS, STRATEGIES, fixtures, load, score_observations

DEVICE_FIELDS = ("tier", "device", "build_fingerprint", "start", "translate_partials")
LATENCIES = ("speech_start_to_first_caption_ms", "endpoint_to_final_caption_ms",
             "final_caption_to_translation_ms")


def compare(corpus, specification):
    clips = fixtures(corpus, verify=True)
    version = load(corpus / "manifest.json")["version"]
    variants = load(specification)
    if not set(STRATEGIES[:3]) <= set(variants) or set(variants) - set(STRATEGIES):
        raise ValueError(f"Provide runs and observations for {', '.join(STRATEGIES[:3])}.")

    baseline = None
    comparison = {}
    seen_sessions = set()
    for strategy in STRATEGIES:
        if strategy not in variants:
            continue
        files = variants[strategy]
        runs = [load(specification.parent / path) for path in files["runs"]]
        covered = set()
        matrix = Counter()
        groups = defaultdict(list)
        for run in runs:
            clip = clips[run["fixture"]]
            if run["strategy"] != strategy or run["corpus_version"] != version or run["fixture_sha256"] != clip["sha256"]:
                raise ValueError(f"Strategy or corpus mismatch for {strategy}, {clip['id']}.")
            if run["session"] in seen_sessions or not run["metrics"].get("complete"):
                raise ValueError(f"Duplicate or incomplete session: {run['session']}.")
            seen_sessions.add(run["session"])
            key = tuple(run[field] for field in DEVICE_FIELDS)
            covered.add((key, clip["id"]))
            matrix[key, clip["id"], run["repeats"], run["sample_interval_s"]] += 1
            groups[key].append(run)
        if not groups or any((key, clip_id) not in covered for key in groups for clip_id in clips):
            raise ValueError(f"Missing fixtures for one or more device/start groups in {strategy}.")
        if baseline is None:
            baseline = matrix
        else:
            expected = baseline
            if strategy == "whisper-audio-dual":
                expected = Counter({key: count for key, count in baseline.items() if key[0] in groups})
            if matrix != expected:
                raise ValueError(f"{strategy} must match baseline device, fixture and start-mode trials.")
        observations = load(specification.parent / files["observations"])
        comparison[strategy] = {
            "accuracy": score_observations(clips, observations),
            "devices": [
                dict(zip(DEVICE_FIELDS, key)) | summarize(group)
                for key, group in sorted(groups.items())
            ],
        }
    return comparison


def summarize(group):
    metrics = [run["metrics"] for run in group]
    latencies = {}
    for name in LATENCIES:
        observed = [result[name] for result in metrics if name in result]
        latencies[name] = {
            "sessions_with_samples": len(observed),
            "samples": sum(item["count"] for item in observed),
            "median_session_p50": median(item["p50"] for item in observed) if observed else None,
            "median_session_p95": median(item["p95"] for item in observed) if observed else None,
        }
    duration = sum(item.get("session_duration_ms", {}).get("sum", 0) for item in metrics)
    translated = latencies["final_caption_to_translation_ms"]["samples"]
    source = sum(item.get("final_captions_published", {}).get("total", 0) for item in metrics)
    return {
        "sessions": len(group),
        "app_builds": sorted({run["app_build"] for run in group}),
        "latencies": latencies,
        "final_source_captions": source,
        "final_translations": translated,
        "translations_per_session_minute": translated * 60_000 / duration if duration else None,
        "peak_sampled_pss_kib": max_resource(group, "sampled_peak_pss_kib"),
        "max_thermal_status": max_resource(group, "max_thermal_status"),
    }


def max_resource(group, name):
    return max((run["resources"][name] for run in group if run["resources"].get(name) is not None), default=None)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("specification", type=Path)
    parser.add_argument("--corpus", type=Path, default=CORPUS)
    args = parser.parse_args()
    print(json.dumps(compare(args.corpus, args.specification), indent=2))


if __name__ == "__main__":
    main()
