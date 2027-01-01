# Phase 4 — Display captions on the lenses

## Intent

Send current, readable captions to the selected glasses display without blocking speech recognition or allowing stale or obsolete updates to replace newer text.

## Goals

- Make `GlassesCaptionPresenter` session-owned and start/stop it with the caption pipeline.
- Render from `sessionId`, `segmentId`, `revision`, `isFinal`, and `translationStatus`.
- Use a bounded, conflated latest-state queue independent of recognition work.
- Coalesce partial revisions and reject stale sessions/revisions.
- Clear on stop, disconnect, and new sessions.
- Support translation-only, original-only, and original-plus-translation modes.
- Limit text length and line count with device-neutral defaults and configurable display limits.

## Non-goals

- No hardware-specific font placement or scrolling assumptions.
- No real lens layout validation.
- No automatic display fallback or vendor secrets.

## Approaches

1. Direct repository writes from the pipeline — rejected because vendor writes can block capture.
2. Unbounded display queue — rejected because stale work and Bluetooth backlog can accumulate.
3. Session-owned conflated queue with latest-state rendering — selected.

## Design

The presenter receives `CaptionRepository` and `GlassesDisplay`, owns one collector and one latest-state writer, and binds to a single session ID. Repository updates are converted to display text under the selected mode, normalized for Unicode/line limits, and sent through a conflated channel.

Finalized captions remain stable for a configurable hold interval. New partial revisions update only the latest state and obsolete partial writes are discarded. A new session or stop clears the display.

Repository order breaks equal-millisecond caption ties. Display calls have a bounded timeout, and failures update glasses display status while microphone capture continues. Implementations of the display interface must suspend without blocking the caller and cooperate with cancellation.
