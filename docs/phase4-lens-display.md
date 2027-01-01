# Phase 4 — Lens display

## Implemented

- Session-owned `GlassesCaptionPresenter` subscribed to `CaptionRepository`.
- Bounded conflated latest-state queue independent of recognition work.
- Translation-only, original-only, and original-plus-translation display modes.
- Stale session/revision rejection and text formatting for bounded line/character limits.
- New-session, stop, and disconnect display clearing.
- Final/partial update throttling and final-reading hold.
- Pipeline lifecycle integration with `beginSession`, `start`, and `stop`.
- Resolve same-millisecond caption ties by repository order, so a newer phrase stays current.
- Use the actual source-language label while a bilingual translation is pending.
- Bound each cooperative display write, surface write/clear failures in the glasses status without stopping audio capture, and restore display availability after a successful retry.
- Use a monotonic clock for the final-reading hold and update interval, and reset both timers at a new session. Only a successful final display write starts the reading hold. The hold test now uses a real next phrase rather than an update the repository would reject.

## Verified

- Focused presenter, display-policy, and lifecycle unit tests and a debug APK build passed.
- A simulator display test sends partial source text and finalized translation through the presenter, then clears on a new session and rejects an old-session update.

## Hardware limitation

No physical lens display was available. Vendor-specific font placement, scrolling, line rendering, and reading comfort remain unvalidated. A real vendor display implementation must make cancellable, nonblocking suspend calls to respect the presenter write timeout.
