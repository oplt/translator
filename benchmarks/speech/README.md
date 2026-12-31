# Speech baseline

Phase 1 measures the current microphone, Silero VAD, Whisper, caption repository,
and translation path. Android emits a local numeric summary at the end of each
session when `log.tag.CaptionMetrics=DEBUG` is set before Start. It uses
monotonic timestamps and fixed-size histograms. It does not emit audio,
transcripts, translations, or per-frame events. Logcat records are ephemeral.

## Repeatable device runs

1. Use the same APK and model manifest on one ARM64 phone in each performance
   tier (low, mid, and high). Install and verify models through the app first.
   Record the APK SHA-256, phone and Android version, battery level, ambient
   temperature, and playback setup. Keep the same microphone route, speaker
   distance/volume, screen settings, and battery mode across comparisons.
2. Run `python3 benchmarks/speech/benchmark.py verify`. The checked-in audio and
   manifest form one fixed set across runs. FLAC files contain original prompts
   read by synthetic voices. The 1-, 3-, and 10-second labels describe nominal
   speech durations before edge padding. The manifest contains the actual file
   durations and both references. Noise uses fixed-seed pink noise. Continuous
   clips exceed the segment duration limit.
3. For each clip, collect at least five independent cold runs and five warm runs
   per phone. Use more repetitions for stable tail comparisons. A cold run
   force-stops the process and keeps the installed models and OS page cache.
   For a warm run, first complete a sacrificial session, then measure in the
   same process. Let devices return to a comparable thermal state between runs.
   The collector prompts for the normal app controls and plays each fixture
   through the host speaker using ffplay. Stop after the last caption and
   translation settle. Compare the same clip, device, model, and start mode.

```sh
python3 benchmarks/speech/benchmark.py collect nl-3s /tmp/low-nl-3s-cold-01.json \
  --serial DEVICE_SERIAL --tier low --start cold --app-build APK_SHA256
```

Include the silence run and a sustained run with `--repeats` on a continuous
fixture for each device. For power comparisons use a fixed, longer duration,
start on comparable charge, and use wireless ADB or an external power meter
rather than USB charging. Record the power measurement setup and compare charge
delta over equal intervals. Short clips generally cannot resolve battery drain.
The collector stores sampled PSS, battery and thermal snapshots plus process
CPU time. Sampled PSS is a lower bound on peak memory. Unsupported counters
remain null. Keep sample intervals fixed and compare with instrumentation off
when investigating small observer effects.

Each metric reports count, p50, p95, max, and sum in the units of its name.
Latency quantiles use 1 ms buckets up to 1 second and 100 ms buckets up to 60
seconds. Values in the last bucket use the observed max as an upper bound.
Queue depth samples are taken at accepted offers. Queue age is measured from
the latest revision's enqueue to dequeue. Coalesced, stale, evicted, and rejected partials count separately.
Phase 2 reports the sampled recognition queue bytes, adaptive partial
interval, and overload stops. The skipped-partial counter covers segments
already emitted to the pipeline. Suppressing snapshots upstream prevents
those allocations and does not produce a queue event. Read gaps longer than three frame durations are
capture stalls. They are a proxy for capture delays and do not prove lost PCM.

Capture-to-VAD runs from the read return for the final samples of a VAD window
through its native VAD call. Speech onset is estimated from the first positive
VAD window and its PCM offset. Endpoint latency starts when the segmenter
emits a final, so it excludes the configured silence wait. Caption and
translation endpoints are repository publication, before the next Compose
frame. Decode duration covers the native call. Request duration also covers
lock wait and decode setup. Real-time factor (RTF) divides total native decode
time by the audio duration actually decoded for that task. Partial revisions
may decode the same audio repeatedly. Contrast both RTF and request times
with end-to-end caption latency when assessing throughput.

## Accuracy and consented human speech

Only the synthetic regression set ships with the project. Build and freeze a
private human-speech extension before using these results to choose a model.
Recruit consenting speakers across the eight source languages, accents and
microphone conditions. Explain the evaluation purpose and retention, document
consent and withdrawal separately from sample IDs, and restrict access to
recordings and references. Use the same manifest schema with a new version,
provenance, fixture IDs, SHA-256 hashes, and independently reviewed original and
English references. Use `--corpus /private/path` before the subcommand. Keep
the original version fixed across experiments. Version any corrections. Use
the synthetic and human sets as separate baselines so TTS results are not
mistaken for human accuracy.

For each run, capture the ordered final source captions and translations from
the app UI into a private JSON file. Concatenate consecutive final captions
for a fixture, using an empty string for a miss. Label `clipped` when an
audible boundary word was cut. A bilingual reviewer labels the translation
`accurate`, `minor`, `major`, or `missing`, based on retained meaning,
especially names, numbers, and negation. Use an independent reviewer for
ambiguous cases. English input and silence have no translation review.

```json
{
  "nl-3s": {
    "source": "De trein vertrekt om half tien.",
    "english": "The train leaves at half past nine.",
    "clipped": false,
    "review": "accurate"
  }
}
```

Populate all fixture IDs for each device, mode, and trial. Run
`python3 benchmarks/speech/benchmark.py score /private/observations.json`.
It reports micro-averaged word and character error rates, corpus chrF2 on
non-English inputs, human review counts, missed and clipped clips, and
false alarm words on silence. Record raw metric artifacts outside Git.
For a release decision include both test sets, the three physical tiers, and
per-clip latency distributions. Emulator runs are functional smoke checks.

## Phase 3 translation comparison

Collect the same fixture trials for each candidate build, with the same devices,
cold/warm modes, per-clip repeats and resource sampling interval. Use
`collect --strategy whisper-audio` for the shared Whisper baseline,
`offline-asr-text` for offline ASR with a text translator, and
`streaming-asr-text` for streaming ASR with the same text translator. The
strategy argument labels the installed application. It does not configure
its model. The two text candidates require instrumented candidate builds.
Keep partial translation off during the comparison. Record precise model
versions and language coverage alongside the APK hashes.

Put each candidate's run files and accuracy observations in a private spec,
using paths relative to that spec. Use the same device, start mode and
review conditions when collecting each candidate's accuracy observations.
The shortened example shows the format. A full spec must include every
fixture for each device/start group.

```json
{
  "whisper-audio": {"runs": ["whisper/nl-3s.json"], "observations": "whisper/observations.json"},
  "offline-asr-text": {"runs": ["offline/nl-3s.json"], "observations": "offline/observations.json"},
  "streaming-asr-text": {"runs": ["streaming/nl-3s.json"], "observations": "streaming/observations.json"}
}
```

Run `python3 benchmarks/speech/compare.py /private/phase3.json`. Compare
source and English caption latency, translation completion counts, throughput,
accuracy, sampled PSS, and thermal status. Its latency rollups report the
median of per-session p50 and p95 estimates. Sample counts reveal runs with
few captions. An optional `whisper-audio-dual` candidate may use a subset of
baseline device groups with enough memory and thermal headroom. It must still
match the same fixture trials within each included device group.

For scheduling validation, compare final translation latency with partial
translation enabled and disabled in separate runs. Pass `--translate-partials`
when collecting enabled trials. Use
`translation_partial_debounce_cancelled` and `translation_partial_superseded`
to explain avoided work. Check `translation_final_rejected`,
`translation_final_empty`, and `translation_final_failed` alongside latency
so missing translations cannot look like an improvement.
