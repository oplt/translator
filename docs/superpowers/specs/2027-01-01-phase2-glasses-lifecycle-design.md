# Phase 2 — Smart-glasses pairing and lifecycle

## Intent

Let the user connect or disconnect the simulator-backed glasses without accidentally starting speech capture, select phone or glasses as the session input, and recover from common permission/disconnection states.

## Goals

- Implement a vendor-neutral lifecycle controller around `GlassesConnection`.
- Add a **Smart glasses** screen with connection, microphone, display, source, and status.
- Keep phone as the default input and require an explicit source change for glasses.
- Block audio session start until the selected glasses source is connected and microphone-capable.
- Handle permission denial, Bluetooth disabled, out-of-range/disconnect, and adapter errors.
- Add Android permissions for current and future Bluetooth/nearby-device adapters.
- Preserve the existing foreground microphone service and prepare for vendor foreground requirements without claiming physical-device validation.

## Non-goals

- No real vendor pairing implementation, serial/licensing secrets, or claims of hardware support.
- No automatic fallback from glasses to phone.
- No capture of audio or display updates beyond the existing simulator boundary.

## Approaches

1. Real vendor adapter first — rejected because no supported physical device or credentials are available.
2. UI-only lifecycle — rejected because connection/source state could drift from the actual adapter.
3. Simulator/fake-backed lifecycle controller with vendor-neutral interfaces — selected.

## Design

`GlassesLifecycle` owns the user-facing lifecycle state and calls `GlassesConnection`; `AppContainer` observes adapter and session state in its application scope. It updates audio source selection only after a successful glasses connection or for an explicit phone selection. Disconnect clears the selected source to phone.

The screen is reachable from the caption header and is disabled for source changes during an active capture session. Connection state and capabilities come from the adapter. Permission failures remain visible and never trigger caption capture.

Bluetooth and nearby-device permissions are declared in the manifest for Android 12+ and legacy versions. `MainActivity` requests camera permission for the active simulator adapter; a future vendor adapter must request only the Bluetooth/Wi-Fi permissions its SDK actually needs. The foreground service declares and runs with the microphone type. A real external-device adapter requires a separate foreground-service review before adding `connectedDevice`.
