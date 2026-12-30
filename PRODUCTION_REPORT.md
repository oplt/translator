# LiveCaption production preparation

The app now builds and passes its automated JVM checks. Release approval still needs physical-device testing and signing. Translation is explicitly limited to English to satisfy the user's zero-SDK-telemetry requirement.

## Changes

| Files | Result |
| --- | --- |
| `app/src/main/java/com/livecaption/app/domain/`, `core/` | Integrated the previously empty compiled models and contracts; removed the duplicate root `.kts` scripts. Added `SpeechTranslationEngine`. Domain contracts have no Android imports. |
| `service/CaptionPipeline.kt`, `CoalescingQueue.kt`, `data/audio/AudioRecorder.kt`, `VoiceActivityDetector.kt`, `SpeechSegmenter.kt` | One microphone collector, bounded audio/utterance queues, coalesced partial revisions, serial recognition, asynchronous translation, explicit overload behavior, sample-based timestamps, silence endpointing, pre-roll and final flushing. |
| `data/speech/`, `data/repository/` | Full hypotheses replace earlier partials; final source text is immutable; old translations cannot overwrite newer revisions. Histories and stabilizer state are bounded. Fixed missing DataStore imports and cancellation handling. |
| `service/CaptionService.kt`, `NotificationHelper.kt`, `MainActivity.kt`, `di/AppContainer.kt` | Serialized commands, explicit Start, permission checks, immediate foreground promotion, API 29 compatibility, application-scoped repositories, guarded model access and cleanup that survives service destruction. Removed blocking `runBlocking`. Fixed early-Pause capture initialization race. |
| `data/models/ModelManager.kt`, `assets/models.json` | Replaced archive extraction with direct HTTPS file downloads. Enforced size/hash checks, redirect limits, timeouts, cancellation cleanup, temporary staging and verified installation. Installed models are rehashed before use. Corrected publisher hashes and pinned Whisper URLs to an immutable revision. |
| `ui/` | Implemented the empty caption, settings and model screens, ViewModels, navigation, bilingual caption components, recording controls and permission/model/error guidance. |
| Gradle files, `app/libs/`, `AndroidManifest.xml`, theme/string/backup resources | Pinned a compatible build stack and official Sherpa AAR; added missing activity/core/test dependencies. Removed ML Kit and unused dependency declarations. Disabled cleartext traffic, cloud backup and device transfer. Included license texts and native-runtime notices. |
| `app/src/test/`, `app/src/androidTest/`, `README.md`, `.gitignore` | Added real-pipeline and segmentation regressions, corrected the model-guidance UI assertion, documented operation and ensured the pinned AAR can be tracked. |

ML Kit was removed rather than claiming its operational metrics were disabled: [Google's privacy documentation](https://developers.google.com/ml-kit/terms) describes those metrics. Whisper provides local transcription and speech-to-English translation with one shared model allocation. Dutch, Turkish, English, German, French, Spanish, Italian and Portuguese are source choices. Other translation targets are unavailable.

## Validation performed

| Check | Result |
| --- | --- |
| `./gradlew assembleDebug` | Passed; debug APK copied to `app/build/outputs/apk/debug/app-debug.apk`. |
| `./gradlew testDebugUnitTest` | Passed: **37 tests, zero failures/errors** across five test classes. |
| `./gradlew lintDebug` | Passed: **zero errors, 23 warnings**. |
| `./gradlew assembleRelease` | Passed with R8 and resource shrinking; unsigned APK in `app/build/outputs/apk/release/`. |
| `./gradlew assembleDebugAndroidTest` | Passed; instrumentation APK compiled. Tests were not executed on Android. |
| Regression sensitivity | Deliberately breaking queued-revision replacement in the verification copy caused its targeted regression test to fail. Restored source then passed all 37 tests. |
| Model integrity | Downloaded all four manifest files to temporary host storage. Their exact lengths and SHA-256 hashes matched. Models are not bundled in the app. |
| Native compatibility | Checked actual AAR Kotlin signatures and tagged Sherpa C++ transcription/translation APIs. AAR SHA-256 matches the publisher's release digest. Actual Android model execution remains untested. |
| 16 KB alignment | Both final debug/release APKs passed `zipalign -c -P 16 4`; all 12 packaged ARM64/x86_64 native binaries per APK have ELF LOAD alignment of at least 16 KB. |
| Privacy review | App source writes only settings/models and has network code only in model downloads. Final APK DEX scans found no ML Kit, Firebase, Google data-transport or Google measurement package descriptors. This is static evidence; a device network trace remains required. |

Reports are in `app/build/reports/`, including `production-build.log`, `lint-results-debug.html` and the unit-test HTML report. The initial workspace had no usable Git repository; changes were reviewed against a preserved baseline archive.

Validation used an isolated copy because the installed global Gradle/SDK directories are read-only and the configured SDK lacked Android 36. A temporary JDK 17/SDK 36 installation and writable Gradle cache were used. All **84 source/resource/build-input files** compared equal between that copy and this project; `local.properties` was preserved. Final command:

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug assembleRelease assembleDebugAndroidTest \
  --max-workers=4 --no-parallel \
  '-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8 -XX:TieredStopAtLevel=1'
```

A normal earlier build passed, but a later build-host Temurin 17.0.21.1 run crashed inside the JVM C2 compiler (`BoolNode::Ideal`). The final run passed with C2 disabled for the build JVM only. No application runtime optimization, test assertion or lint threshold was weakened. Remaining lint warnings concern available dependency updates, unused template colors, the intentional application-context singleton and a conservative storage-space check. No dependency vulnerability audit was performed.

## Remaining release gates and performance risks

- **No connected Android device was present.** The installed emulator image cannot use acceleration: `emulator -accel-check` reported `/dev/kvm` missing. Instrumentation, real microphone input, service lifecycle behavior and native model inference have not been verified on Android.
- Configure a release signing key securely outside source control. The release artifact is unsigned; nothing was committed, pushed, published or deployed.
- Measure transcription/translation accuracy, real-time factor, memory, thermal behavior and battery drain on representative phones. Speech translation adds another inference pass and shares the native-model mutex. Partial translation is off by default; enabling it increases load. Queue saturation produces visible errors/failures instead of unbounded memory growth.
- Normal Pause/Stop drains pending finals for up to 15 seconds. An already-running native call cannot be safely interrupted, so resource cleanup may take longer. Process death and forced cancellation can lose unfinished in-memory captions.
- English-only translation is a deliberate capability limit. Supporting other targets under zero telemetry requires another audited local translation engine and its models.

## Physical-device acceptance procedure

1. Install the debug APK on an ARM64 phone. Open Models and explicitly download both models; also test cancellation, retry, offline failure and insufficient storage. Confirm installed models survive a restart and caption/model screens agree on readiness.
2. Select Dutch → English, grant microphone permission and start. Speak short phrases, long continuous speech, repeated words and pauses; verify originals and translations appear together, partials update one caption and each final appears once. Repeat with Turkish → English and English transcription.
3. Enable airplane mode after installation and repeat. Capture a network trace separately with networking enabled: inference must initiate no network traffic and captions/audio must not leave the app. Check private storage contains settings/models only; review backup/transfer exclusions.
4. Test Pause/Resume/Stop repeatedly from both UI and notification, including immediately after Start. Verify the microphone indicator clears, Start works again after Stop, and models cannot be changed during an owned session. Test rotation, backgrounding and screen-off operation.
5. Deny/revoke microphone and notification permissions, toggle Android microphone privacy, interrupt capture with another recording/call, force-stop and kill the process. Expect explicit failure or Android process termination, with no automatic recording restart.
6. Run a 30-minute session on a mid-range phone and a 16 KB-page ARM64 device. Record latency, memory, battery and thermal results; exercise partial translation and overload. No performance threshold has been measured here.
7. On connected test devices run `./gradlew connectedDebugAndroidTest`. After configuring signing, repeat native/lifecycle/privacy smoke tests with the minified release build. Cover API 29, 33, 34+ and 36 behavior before release approval.
