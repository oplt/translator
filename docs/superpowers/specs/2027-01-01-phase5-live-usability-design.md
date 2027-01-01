# Phase 5 — Improve live usability

## Intent

Make live captions faster and easier to follow by measuring phone/glasses latency, adapting bounded partial decoding, reducing redraw flicker, and exposing delayed/disconnected states.

## Goals

- Record source-caption and phrase-to-translation latencies in session metrics.
- Detect processing delay from recognition/queue age and expose it as a subtle UI state.
- Tune VAD/partial cadence with replay benchmarks and bounded presets.
- Keep finalized display text stable; suppress partial redraw storms.
- Add reproducible multi-speaker, noise, accent, and Dutch Belgium corpus metadata.
- Verify no transcript/audio logs or persistent media are added.

## Non-goals

- No hardware microphone measurements that cannot be reproduced in this environment.
- No remote telemetry or transcript/audio persistence.
- No arbitrary recognition model switching outside existing profile selection.

## Approaches

1. Fixed tuning only — rejected because device and inference latency vary.
2. Benchmark-first adaptive profiles — selected.
3. Remote or persistent telemetry — rejected by offline/privacy constraints.

## Design

Session metrics remain in-memory and produce bounded log summaries only. Processing delay is derived from queue age and inference duration. The UI and notification show delayed only when a threshold is exceeded. Replay benchmarks remain the authoritative tuning gate.
