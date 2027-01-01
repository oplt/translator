# Phase 1 — Reusable audio-source boundary

## Intent

Allow the existing caption pipeline to receive audio from the phone microphone or a simulated glasses source without changing VAD, recognition, translation, or session behavior.

## Goals

- Define a lifecycle-owned `AudioSource` contract with `start`, `stop`, `cleanup`, and `Flow<AudioFrame>`.
- Preserve the phone source as the default.
- Inject the selected source into `VoiceActivityDetector` through `AppContainer.createPipeline`.
- Normalize mono/stereo PCM16 into 16 kHz mono 20 ms frames and preserve timestamps/RMS.
- Detect missing frames and source failures without silently dropping speech.
- Preserve the single active-session guard and existing pause/resume/stop behavior.
- Exercise ordered frames, failure, cancellation, pause/resume, and active-speech flush with fake sources.

## Non-goals

- No pairing, Bluetooth permissions, or vendor UI.
- No automatic phone/glasses fallback.
- No display changes.
- No changes to recognition or translation model selection.

## Approach

Use the existing `AudioSource` interface and `PhoneAudioSource` wrapper. `AppContainer` will own one selected source per pipeline session and will pass its frame flow to VAD. Compatible 16 kHz mono PCM16 frames bypass conversion; other supported mono/stereo PCM16 inputs are resampled and split into 320-sample frames.

Source failures remain typed or exception-based at the source boundary. VAD catches the exception, flushes active speech once, and rethrows the original failure so `CaptionPipeline` can publish the existing fatal/recoverable error state and stop capture.

Pause calls source stop and drains/flushes active speech. Resume creates a fresh session and starts capture again. Cleanup is called after pipeline teardown, while stop remains bounded and non-destructive.

## Left to the builder

- The concrete source selection is optional at `createPipeline`; the existing phone source is used when omitted.
- The normalizer rejects unsupported channel counts and non-PCM16 inputs.
- Frame gaps are reported as timestamp discontinuities, not packet bytes, until a later phase introduces device-specific gap metrics.
