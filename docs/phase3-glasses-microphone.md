# Phase 3 — Glasses microphone

## Implemented

- Added a glasses capture-health monitor for sequence gaps, callback stalls, and bounded queue saturation.
- Wired the xg.glass simulator microphone into a 250-chunk bounded channel with direct downstream emission, so there is no second hidden frame buffer.
- Stops or fails capture when callbacks stall or audio sequence/queue health fails; no old-frame dropping policy is used.
- Uses `Pcm16StreamNormalizer` to feed 16 kHz mono PCM16 into the shared `CaptionPipeline`.
- Tracks active input in `CaptionUiState` and foreground notification text.
- Keeps phone/glasses source changes explicit and never automatically switches sources.
- Disconnect/error states stop active capture and expose a clear status.
- Normal stop stops microphone capture without disconnecting the glasses; explicit disconnect remains separate.
- Unexpected disconnect preserves glasses as unavailable and requires explicit phone fallback.
- Added bounded queue saturation reporting and a partial-frame flush on source failures before the VAD flushes active speech.
- Surface a producer failure before draining already queued chunks. On saturation, capture stops with an explicit “Speech may have been missed” error instead of processing stale audio for the backlog duration; the current partial frame is flushed before the VAD handles the failure.
- Drain queued recognition and translations before the foreground service cancels its scope after a glasses failure, and recheck the selected connection after pipeline preparation before capture starts.
- Added a vendor-neutral `EvenG2AudioSource` wrapper for confirmed device implementations.

## Verified

- Focused unit tests cover sequence gaps, callback stalls, queue saturation/dequeue, explicit fallback, and draining a final caption after a glasses failure.
- The debug APK built, and the simulator microphone emitted PCM frames both before and after the screen slept on an Android 37 emulator. The Android instrumentation tests passed through `adb`; Gradle's connected-device runner failed before test launch due a cgroup initialization error in the Android Gradle tooling.
- A slow-consumer emulator test reproduced delayed queue-saturation reporting before the fix and passed afterward with a 32-chunk queue. It verifies that the overload reaches the consumer promptly and explicitly reports possible missed speech.

## Hardware limitation

No physical glasses or licensed vendor adapter was available. Real microphone callbacks, connection timing, queue behavior, and screen-off operation on physical glasses remain unvalidated. The emulator test checks PCM delivery, not a complete spoken conversation or model-backed caption and translation output.
