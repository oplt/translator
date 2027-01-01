# Phase 6 — Device testing and release preparation

## Current evidence

The only connected device in this workspace is an Android 37 x86_64 emulator. There is no physical phone, supported glasses, vendor pairing credential, installed speech model, or distribution signing key. The complete [acceptance matrix](phase6-evidence.tsv) keeps every physical-device row blocked. `ReleaseReadiness.isReadyForDistribution()` remains false until every row has evidence.

| Check | Status | Evidence |
|---|---|---|
| Debug unit suite | Pass | `:app:testDebugUnitTest` |
| Debug lint | Pass | `:app:lintDebug` after limiting legacy fine location to Android 10–11 |
| Simulator phone and glasses capture/display | Emulator only | `PhoneAudioSourceSmokeTest` and `XgGlassSimulatorSmokeTest` |
| Minified ARM64 release structure | Pass, unsigned | `:app:verifyRelease` checks APK, package, SDK levels, permissions, service type, native packaging, and R8 mapping |
| Physical connection, audio, display, and lifecycle | Blocked | No supported physical glasses or phone |
| Airplane mode and vendor network trace | Blocked | No real vendor adapter or hardware |
| Thirty-minute battery, heat, memory, and latency trial | Blocked | No physical hardware or installed speech models |
| Signed release core tests | Blocked | No distribution key or ARM64 test phone |

Native library **packaging** passed the APK check; native runtime compatibility remains blocked until an ARM64 phone runs the signed release.

## Physical-device run protocol

1. Record the APK SHA-256, app version, phone model and Android version, glasses model and firmware, vendor SDK version, and installed model versions. Use the same signed and minified APK for all acceptance runs.
2. With the phone visible, pair and reconnect. Repeat with Bluetooth off, out of range, depleted glasses battery, incompatible firmware, and denied permissions. Confirm source selection never starts audio by itself.
3. Capture quiet, noisy, continuous, accented Belgian Dutch, rapid speaker-change, and normal conversational-distance speech. Repeat with the phone microphone after explicit fallback. Check missing-frame reports against recorded aggregate counters.
4. On the lenses, inspect long phrases, accented and supplementary Unicode, partial revisions, translation failure, clearing, and readability in different lighting. Confirm old phrases and translations cannot replace newer text.
5. Test lock screen, background, phone-call interruption, permission revocation, pause, stop, process death, and service cleanup. Verify microphone capture does not restart automatically.
6. After models are installed, repeat in airplane mode and collect an authorized network trace of the vendor SDK. Inspect app-private storage before and after the session for unexpected audio or caption persistence.
7. Run at least one uninterrupted 30-minute session per input source. Sample phone and glasses battery, thermal state, and PSS at fixed intervals. Save session metric p50/p95/max for queue age, speech-to-source, phrase-to-translation, and lens updates, plus missed-frame and overload counts. Use the Phase 0 baseline to set acceptance thresholds before judging a release candidate.

Store evidence outside the repository. Record aggregate timing and resource measurements, pass/fail, and environment details. Do not retain PCM, transcripts, captions, network payloads, signing material, or vendor secrets in the evidence bundle.

## Release build and signing

Run `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:verifyRelease`. The verifier builds a minified ARM64 APK and checks its contents. Without all four `LIVE_CAPTION_*` signing values it verifies an **unsigned** APK; this is a build check, not a distributable release.

To verify a distributable candidate, provide `LIVE_CAPTION_STORE_FILE`, `LIVE_CAPTION_STORE_PASSWORD`, `LIVE_CAPTION_KEY_ALIAS`, and `LIVE_CAPTION_KEY_PASSWORD` through environment variables or private Gradle properties. All four are required together. `verifyRelease` then checks the APK signature with `apksigner`. Keep the keystore and values outside source control, logs, screenshots, and evidence artifacts. Repeat core tests with that signed APK on an ARM64 phone before changing the signed-test matrix row to pass.
