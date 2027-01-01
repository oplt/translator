# Phase 3 — Use the glasses microphone

## Intent

Generate phone captions and translations from audio captured by a connected glasses microphone, using the existing bounded VAD/recognition pipeline.

## Goals

- Implement a vendor-neutral source health boundary for selected glasses audio.
- Detect sequence gaps, stalled callbacks, queue saturation, disconnect, and unsupported audio.
- Stop capture and flush active speech on glasses microphone failure/disconnect.
- Keep fallback explicit: only the user can select phone or glasses as input.
- Show the active input source and capture-health status in the app and foreground notification.
- Preserve phone microphone behavior and existing sample/session ordering.

## Non-goals

- No real Even G2 hardware credentials or vendor-specific adapter claims.
- No automatic fallback preference or UI automation.
- No display, tuning, or physical-device validation.

## Approaches

1. Vendor-first Even G2 adapter — blocked because the exact device, SDK, and credentials are not available.
2. Automatic fallback — rejected because the roadmap requires explicit fallback and visible source changes.
3. Selected glasses `AudioSource` with health tracking and explicit fallback — selected.

## Design

The selected glasses source remains an `AudioSource`. A source-health controller wraps frame collection to report sequence gaps, stalled callbacks, bounded-queue pressure, and disconnect state. Capturing failures are surfaced through existing session fatal/recoverable errors and call stop/cleanup.

The UI and foreground notification derive active input from `GlassesLifecycleUiState.inputSource`. No automatic source change is made. When glasses disconnect or fail, the lifecycle status is visible and the user must explicitly choose phone before starting a new session.

The xg.glass simulator adapter is the equivalent glasses microphone implementation for this phase. It will be extended to expose callback timing and dropped/queued state metrics, while real vendor adapters can implement the same source contract later.
