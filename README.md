# LiveCaption

Android 10+ app for continuous bilingual microphone captions. Kotlin, Compose Material 3, coroutines, DataStore and application-scoped repositories; no backend, accounts, API keys, analytics or telemetry SDKs.

Multilingual Whisper runs through Sherpa-ONNX for transcription. Whisper Tiny is the default downloadable speech model. Whisper Base and Small are optional accuracy upgrades. Bergamot translates recognized text into English using a separate language-specific model. Dutch and Turkish are default supported source choices, alongside English, German, French, Spanish, Italian and Portuguese. ML Kit was removed because its SDK metrics conflict with the required zero-telemetry policy. Other translation targets are not offered.

## Build

Use JDK 17, Android SDK 36, Build Tools 36.0.0, and the checked-in Gradle 8.13 wrapper. Set your own SDK path in `local.properties` or through your Android development environment.

```sh
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleRelease
./gradlew assembleDebugAndroidTest
# With a connected device or working emulator:
./gradlew connectedDebugAndroidTest
```

The release APK is unsigned. Configure your own signing credentials outside source control before distribution; no release keystore is included.

Debug APKs include ARM64 and x86_64 libraries so Intel emulators run Whisper and ONNX natively. Release APKs remain ARM64. Avoid running an ARM64-only APK on an x86_64 emulator: native-bridge translation can make recognition slower than real-time audio.

`app/libs/sherpa-onnx-1.12.20.aar` is the official Android AAR:

- Source: https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.12.20
- SHA-256: `e3905b1258b577d8d374db798618602ceaaff5805cbf9b356ab25267cd98144d`
- Includes ARM64, ARMv7, x86 and x86_64 JNI libraries. ARM64 and x86_64 ELF alignment and final APK alignment must remain compatible with 16 KB pages when replacing this artifact.
- License texts and ONNX Runtime third-party notices are packaged in `app/src/main/assets/licenses/`.

## Models and privacy

Install Silero and one compatible Whisper model under **Settings → Offline models** or on the **Models** screen before starting. These models and the Bergamot pack for the selected source language are required for translated captions. Tiny is suggested when no speech model is installed; Base can be used without Tiny. English captions do not require a translation pack. For higher accuracy, install Whisper Base (160 MB) or Whisper Small (375 MB). With **Prefer higher caption accuracy** enabled, new sessions prefer Small, then Base, then Tiny among the verified models on the device. When two compatible models are installed, a faster model provides partial captions and the preferred model retranscribes each final audio segment. They run sequentially, and the final model loads on the first final segment. When only one model is installed or on low-memory devices, one model handles both. Low-memory devices use Base or Tiny. Previously installed speech models can be reused. The manifest in `app/src/main/assets/models.json` pins file names, HTTPS URLs, exact sizes and SHA-256 hashes. Whisper files use an immutable publisher revision. Silero uses the official Sherpa-compatible export with a pinned digest. Models install in app-private storage after verification, and are rehashed before a session starts. Interrupted downloads leave no installed partial model. No system archive extraction is used.

Only settings and models persist. Audio, captions and translation work stay in bounded memory; captions disappear on process death or Clear. Cloud backup and device transfer are excluded. The app's only network code downloads requested models; downloads reveal the normal connection metadata to their hosts. After downloading the required models, airplane mode supports both source captions and English translation.

## Ownership and behavior

All Kotlin app sources live under `app/src/main/java/com/livecaption/app/`. The domain contracts contain no Android imports. Root script copies have been removed.

The non-exported microphone foreground service owns one session. One AudioRecord collector supplies 16 kHz mono PCM16 frames to Silero in exact 512-sample windows. A bounded segmenter retains pre-roll and emits full partial snapshots with stable segment IDs and increasing revisions. Dutch phrases finalize after a short pause when the latest Whisper text ends in sentence punctuation, or after a longer pause otherwise. Five seconds of continuous speech still forces a cut to bound latency. The live Dutch caption updates during speech, and its English translation appears beneath the finalized phrase. Whisper prepares when listening starts.

Recognition and translation have separate bounded workers. Audio frames are buffered for up to five seconds, and the recognition queue retains up to 4 MiB of phrase audio with reserved room for capture to stop. Queued revisions coalesce per segment; optional partial recognition pauses while final phrases are queued. Whisper transcribes audio and Bergamot translates the recognized text in a separate worker. Source captions are published before translation. Translation results must match the stored session and revision. If recognition falls behind beyond queue capacity, the session reports an error and stops. A prolonged full audio-frame buffer also stops capture and warns that audio may have been missed; translation saturation marks the affected translation failed while preserving the original caption. Finalized source text is immutable and caption history is bounded.

Pause and Stop stop capture and drain queued finals for up to 120 seconds before cancellation. A drain timeout is reported because speech or translations may be missing. Native calls already in progress must finish before safe resource release, so wall-clock cleanup can exceed that drain interval. Destruction cancels work and joins resource cleanup in application scope before releasing the session guard. The service never restarts capture after process death. Permission loss, read failures and Android microphone silencing stop the session with a visible error.

See [PRODUCTION_REPORT.md](PRODUCTION_REPORT.md) for validation results, remaining release gates and device test instructions.

To diagnose backlog, enable local numeric metrics before starting a session with `adb shell setprop log.tag.CaptionMetrics DEBUG` and inspect `adb logcat -s CaptionMetrics:D` after stopping. Compare `capture_read_gap_ms`, `capture_to_vad_ms`, `vad_compute_ms`, `recognition_queue_age_ms`, `recognition_final_decode_ms`, `recognition_final_decoded_audio_ms`, `translation_request_ms`, and `capture_backpressure_stops`. These are aggregate timings without audio or transcript text. Decode time divided by decoded audio duration indicates whether recognition can keep up; a growing queue age indicates increasing caption delay. Set the log tag back to `INFO` to disable collection.
