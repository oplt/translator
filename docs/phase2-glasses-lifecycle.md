# Phase 2 — Smart-glasses pairing and lifecycle

## Implemented

- Added a vendor-neutral `GlassesLifecycle` controller with connection, source, capability, session, and status state.
- Added a `Smart glasses` screen with connect/disconnect, microphone/display status, and explicit phone/glasses source selection.
- Added the glasses screen to app navigation and a caption-header entry point.
- Preserved phone as the default source and blocked device/source changes during an active session.
- Wired source selection into `AppContainer` so glasses capture uses the selected `AudioSource` only after a successful connection.
- Observe device and session state from the application scope, so a stopped screen does not disable disconnect detection or leave the session guard stale.
- Handle returned and thrown connection errors, permission loss, Bluetooth/firmware text, and out-of-range-style adapter states. Glasses errors stop a glasses capture session without interrupting phone capture.
- Show microphone and display availability only while connected, and verify the adapter's live state before selecting glasses as the input.
- Declare Bluetooth permissions for Android 12+ and legacy Bluetooth/location permissions for Android 10–11. The active simulator requests only camera permission at connection time because its SDK binds CameraX and does not scan or connect over Bluetooth or Wi-Fi. A real vendor adapter must request the permissions required by its connection method.
- Declare and start the microphone foreground service type only. The simulator captures through Android AudioRecord, and no active adapter maintains an external-device connection that needs the `connectedDevice` foreground service type. A future vendor adapter needs a new service-type review and prerequisites before enabling it. The microphone service starts from the visible app action, consistent with Android's background-start restrictions.
- Bridged the xg.glass SDK connection state into the lifecycle and queued adapter replacement until an active session becomes inactive.
- Require a successful connect result and a live `Connected` adapter state before exposing microphone or display availability. A success result with a disconnected adapter now leaves a visible error and keeps phone input selected.

## Current verification

`GlassesLifecycleTest` passed, including a regression test that failed before the live-state check. The updated debug app passed all three `XgGlassSimulatorSmokeTest` checks on the Android 37 emulator. Connection and display checks on physical glasses remain open.

## Not claimed

This phase uses the fake and xg.glass simulator adapters. It does not add real vendor discovery, authorization secrets, or physical pairing. Physical firmware, Bluetooth, microphone, and out-of-range behavior remain unvalidated.

Only an Android 37 emulator image is available in this workspace. Android 10–11 and other supported versions, background capture, and physical-device pairing still require device validation. The [Android foreground-service type requirements](https://developer.android.com/develop/background-work/services/fgs/service-types) distinguish microphone capture from continuous external-device interaction.
