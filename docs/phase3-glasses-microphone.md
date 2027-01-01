# Phase 3 — Glasses microphone

## Implemented

- Added a glasses capture-health monitor for sequence gaps, callback stalls, and bounded queue saturation.
- Wired the xg.glass simulator microphone into a 250-chunk bounded channel with direct downstream emission, so there is no second hidden frame buffer.
- Stops or fails capture when callbacks stall or audio sequence/queue health fails; no old-frame dropping policy is used.
- Reuses `AudioFrameNormalizer` and `CaptionPipeline` for 16 kHz mono PCM16.
- Tracks active input in `CaptionUiState` and foreground notification text.
- Keeps phone/glasses source changes explicit and never automatically switches sources.
- Disconnect/error states stop active capture and expose a clear status.
- Normal stop stops microphone capture without disconnecting the glasses; explicit disconnect remains separate.
- Unexpected disconnect preserves glasses as unavailable and requires explicit phone fallback.
- Added bounded queue saturation reporting and a partial-frame flush on source failures before the VAD flushes active speech.
- Drain queued recognition and translations before the foreground service cancels its scope after a glasses failure, and recheck the selected connection after pipeline preparation before capture starts.
- Added a vendor-neutral `EvenG2AudioSource` wrapper for confirmed device implementations.

## Verified

- Focused unit tests cover sequence gaps, callback stalls, queue saturation/dequeue, explicit fallback, and draining a final caption after a glasses failure.
- The debug APK built, and the simulator microphone emitted PCM frames both before and after the screen slept on an Android 37 emulator. The Android instrumentation tests passed through `adb`; Gradle's connected-device runner failed before test launch due a cgroup initialization error in the Android Gradle tooling.

## Hardware limitation

No physical glasses or licensed vendor adapter was available. Real microphone callbacks, connection timing, queue behavior, and screen-off operation on physical glasses remain unvalidated. The emulator test checks PCM delivery, not a complete spoken conversation or model-backed caption and translation output.
