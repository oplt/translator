# Phase 0 — Simulator and hardware feasibility

## Decision

Adopt the xg.glass 0.3.0 simulator interfaces as the software baseline. Keep
vendor adapters opt-in and do not claim real-glasses validation.

An Android 37 x86_64 emulator was available through the installed SDK tools.
The published xg.glass `voice_notes` sample and LiveCaption's simulator adapter
both ran on it. No physical smart glasses were available. The remaining literal
success check is live Dutch speech through the emulator's host microphone into
the complete offline pipeline; the earlier run used recorded Dutch PCM for the
native pipeline and live simulator microphone PCM for the SDK smoke check. The
current emulator has no installed speech models, so the end-to-end live check
cannot pass in this workspace yet.

## Simulator integration

The app now includes the xg.glass Kotlin 2.4-compatible simulator artifacts:

- `xgglass-core`
- `xgglass-core-android`
- `xgglass-app-contract`
- `xgglass-device-simulator`

The xg.glass universal artifact was deliberately not added. It includes
additional vendors and optional functionality that would enlarge the APK and
expand the runtime/privacy surface before one device is selected.

The project Kotlin toolchain was upgraded to 2.4.0 because xg.glass 0.3.0
artifacts compile with Kotlin 2.4 metadata. `minSdk` remains 29.

The Android build compiles and packages the simulator client on the API 37
x86_64 emulator. The debug APK is 98,416,199 bytes (93.9 MiB). No SDK-before/
SDK-after release baseline has been measured, so this number is not an SDK size
delta. Native speech libraries and other app dependencies dominate the APK.

The published [xg.glass `voice_notes` sample](https://github.com/hkust-spark/xg-glass-sample)
was built from the 0.3.0 source with only the simulator device selected. On the
emulator it connected, recorded 93 microphone chunks (95,232 bytes in three
seconds, PCM S16 little-endian, 16 kHz, mono), and displayed its summary. The
sample's optional cloud transcription was left unconfigured.
Its simulator-only debug APK was 27,345,625 bytes; it is a separate app, not an
SDK size delta for LiveCaption.

## Offline and privacy baseline

The app's recognition and translation paths remain local. The Phase 0 dependency
is a simulator-only integration and does not add a vendor service or network
upload path. No audio or transcript logging was added.

The simulator's microphone implementation uses Android `AudioRecord` and its
text display calls the app-provided sink. The opt-in replay test was run with
airplane mode enabled, showing that the local VAD, ASR, translation, and display
path does not require network access after models are installed. This is not a
packet-level privacy audit. Network, telemetry, and credential behavior still
need a trace on the selected physical vendor adapter.

## Audio proof

`XgGlassSimulatorAdapter`:

- requests PCM S16 little-endian, 16 kHz, mono where supported;
- collects `MicrophoneSession.audio`;
- assembles SDK PCM chunks into the app's `AudioFrame` with
  `Pcm16FrameAssembler`;
- exposes missing-frame detection helpers and frame timestamps.

`XgGlassSimulatorSmokeTest` exercised the SDK microphone on the API 37 emulator
and verified a timestamped 16 kHz frame. Unit tests cover compatible PCM
bypass, stereo 48 kHz conversion, invalid formats, sequence gaps, callback
stalls, queue saturation, and interruption handling. `Phase0ReplayTest` feeds
the repository's synthetic Dutch PCM fixture through the app's native VAD,
Whisper, and Bergamot pipeline; it is opt-in because it requires installed
offline models and took 129 seconds on this emulator. It passed in airplane
mode. Whisper's source transcription of the train fixture was garbled in this
run, so this is a path integration proof rather than an accuracy result.
The test PCM was converted from `benchmarks/speech/corpus/nl-3s.flac` to
16 kHz mono signed 16-bit PCM with `ffmpeg`.
The existing `BergamotSmokeTest` also failed its semantic check: the installed
Dutch pack translated “half tien” as “half past ten” instead of 9:30. Phase 0
has established software feasibility, but the stated usable Dutch-to-English
success criterion is not met on this emulator configuration.

## Display proof

`GlassesCaptionPresenter` subscribes to `CaptionRepository`, sends the latest
completed English translation or source fallback, rejects stale revisions,
coalesces updates through a conflated queue, and clears on stop/new session.
The fake adapter provides an executable display and connection test.

`XgGlassSimulatorSmokeTest` verified that `show()` reaches the simulator's
display sink and `clear()` removes the text. `Phase0ReplayTest` also checks that
the final English translation from `CaptionRepository` reaches that sink. This
is emulator display output, not physical lens rendering.

`Phase0LiveSpeechTest` is the opt-in manual success check. It uses the actual
simulator microphone as the pipeline source, waits for a final Dutch caption and
English translation, and checks that the English text reaches the simulator
display. After it reports that the pipeline is listening, say **“Goedemorgen”**
into the emulator's enabled host microphone. Install the models from the app's
Models screen before running it. The test requires the verified
Silero VAD, base multilingual Whisper, and Dutch-English Bergamot models. An
explicit run fails if any model is missing; a nonblank but incorrect translation
also fails. The current emulator run failed at the missing-model prerequisite,
so the live success criterion remains open.

Run the app tests after installing the debug app and test APK on an emulator:

```sh
adb shell am instrument -w -e class com.livecaption.app.XgGlassSimulatorSmokeTest com.livecaption.app.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class com.livecaption.app.Phase0ReplayTest -e phase0Replay true com.livecaption.app.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class com.livecaption.app.Phase0LiveSpeechTest -e phase0Live true com.livecaption.app.test/androidx.test.runner.AndroidJUnitRunner
```

## Rokid and Even G1 feasibility

The documented xg.glass real-Rokid path is CXR-M v1.2.2:

- a serial-bound `.lc` license is required;
- a developer client secret is required;
- control uses Bluetooth and data uses Wi-Fi P2P;
- Android 12+ is recommended;
- Bluetooth scan/connect, nearby Wi-Fi, and location permissions may apply;
- real microphone, display, disconnect, and Wi-Fi P2P behavior require physical
  hardware.

The candidate is **Rokid Glasses (With Display)**. [Rokid's store](https://global.rokid.com/products/rokid-glasses)
listed the display model for US$699 and marked it sold out on 1 January 2027;
regional checkout price and stock can differ. The [xg.glass Rokid adapter](https://github.com/hkust-spark/xg-glass-sdk/blob/main/devices/device-rokid/README.md)
requires a serial-bound license and developer client secret. The public sources
do not establish license cost, developer approval time, or whether the current
retail unit can obtain that license. Real Rokid adoption remains blocked until
the vendor confirms those terms and a licensed unit is tested.

The xg.glass SDK also includes an Even Realities G1 adapter, but its public
Phase 0 documentation says hardware validation is pending. It is not a proven
Even G2 adapter. Real Even G2 integration remains deferred until the exact
model and vendor SDK or hardware access are confirmed.
