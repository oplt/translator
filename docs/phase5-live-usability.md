# Phase 5 — Live usability

## Implemented

- In-memory processing-delay thresholds for queue age and recognition duration.
- Processing-delayed status in the app and foreground notification.
- Existing adaptive partial decode pacing and Dutch/noisy segmentation profiles.
- Final-text hold and partial redraw suppression in the lens presenter.
- Session metrics for queue age, recognition duration, and lens update counters.
- Record phrase-end to phone translation and speech-start to first lens source caption / phrase-end to lens translation. Mark each session's input as phone or glasses so the same latency series can be compared by source.
- Start the processing-delayed indicator only when a queue is actually late or recognition crosses the delay threshold; clear it when the recognition queue drains.
- Show a selected but disconnected glasses source in the idle caption screen instead of the generic ready status.
- Bounded history remains in memory; audio/caption persistence is unchanged.
- Benchmark manifest explicitly records missing real multi-speaker, Belgian-Dutch, conversational-distance, and glasses-microphone coverage.

## Hardware acceptance remaining

The synthetic corpus cannot prove Belgian-Dutch accent, several-speaker conversation, normal conversational distance, or glasses-microphone capture quality. A physical device and real recordings are required before the Phase 5 exit criterion can be claimed.

Focused pipeline, presenter, and usability unit tests and the Android 37 disconnected-state UI test passed. The debug APK and instrumentation APK built. No model files are installed on the emulator, so a sustained live caption and translation benchmark was not run and VAD, model, and display timing values were not retuned from these synthetic checks. Lens timing ends when the display API call succeeds; actual lens redraw and reading comfort require hardware observation. Session summaries contain numeric aggregates only; captions and audio remain in bounded memory.
