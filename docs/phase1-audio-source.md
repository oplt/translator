# Phase 1 — Reusable audio source

## Implemented

- `AudioSource` owns `start`, `stop`, `cleanup`, and `Flow<AudioFrame>`.
- `PhoneAudioSource` wraps the existing `AudioRecorder`.
- `AppContainer.createPipeline` accepts an explicit source and otherwise uses the phone source.
- `AppContainer.selectAudioSource` changes sources only when no session is active.
- `CaptionPipeline` can reset and clean up the selected source and runs cleanup during session teardown.
- Pause stops capture without destructive cleanup; stop and terminal failure clean up with a bounded timeout.
- `Pcm16StreamNormalizer` validates continuous PCM16 mono/stereo input, resamples to 16 kHz when needed, and preserves samples across SDK chunk boundaries. `Pcm16FrameAssembler` emits owned 320-sample frames, logical timestamps, capture times, and RMS; only the terminal frame may be short. The one-shot `AudioFrameNormalizer` uses the same stream conversion and pads its terminal frame for callers that require fixed-size output.
- VAD tracks normalized frame timestamps and flushes active speech before reporting a frame-gap source failure.
- Source stop and cleanup calls are bounded; pause retains the source while stop/failure performs terminal cleanup.
- The simulator audio adapter requests 16 kHz mono PCM16, accepts supported mono/stereo PCM16 returned by the SDK, normalizes the actual rate, derives per-frame capture timestamps, and detects audio sequence gaps. Compatible 16 kHz mono samples bypass downmixing and resampling.
- The phone recorder now provides a monotonic capture timestamp even when session metrics are disabled.

## Lifecycle

Pause stops capture and drains active speech. Resume starts a fresh pipeline session and resets the selected source. Stop or source failure stops capture and flushes available active speech. Pipeline teardown cleans up the source.

The existing single-session guard remains in `AppContainer`.

## Verification

Unit tests cover ordered frames, source failure visibility, lifecycle calls, cancellation, pause/resume behavior, chunk-boundary continuity, 48 kHz stereo and 44.1 kHz mono resampling, partial-frame handling, timestamp gaps, and pipeline cleanup after a source failure. The fake-source failure test now raises its error from `AudioSource.frames()` itself. Emulator smoke tests captured frames from both the phone and simulator microphones. `VadCaptureFailureTest` passed previously with a staged speech fixture, covering frame-gap reporting and active-speech flush on source failure. The opt-in `Phase0ReplayTest` previously passed with recorded Dutch PCM injected through `AppContainer.createPipeline` into the native VAD, recognition, translation, and simulated display path.

Current verification: the focused audio-source, normalization, and pipeline unit tests passed, and `PhoneAudioSourceSmokeTest` passed on the Android 37 emulator. The current emulator has no installed speech models or staged VAD failure fixture, so the native replay and VAD failure tests could not be repeated in this session. The prior replay proved connectivity through the pipeline, but its Dutch recognition and English translation were not accurate enough to satisfy the Phase 0 semantic success criterion.
