# LiveCaption

Android 10+ app for continuous bilingual microphone captions. Kotlin, Compose Material 3, coroutines, DataStore and application-scoped repositories; no backend, accounts, API keys, analytics or telemetry SDKs.

Multilingual Whisper runs through Sherpa-ONNX for transcription. Download the optional **Whisper Base Multilingual (INT8)** model (161 MB) in Settings for better recognition, or use Whisper Tiny for lower CPU and memory use. Mozilla Bergamot translates the displayed caption text into English on device. Dutch and Turkish are default supported source choices, alongside English, German, French, Spanish, Italian and Portuguese. ML Kit was removed because its SDK metrics conflict with the required zero-telemetry policy. Other translation targets are not offered.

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

`app/libs/sherpa-onnx-1.12.20.aar` is the official Android AAR:

- Source: https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.12.20
- SHA-256: `e3905b1258b577d8d374db798618602ceaaff5805cbf9b356ab25267cd98144d`
- Includes ARM64, ARMv7, x86 and x86_64 JNI libraries. ARM64 and x86_64 ELF alignment and final APK alignment must remain compatible with 16 KB pages when replacing this artifact.
- License texts and ONNX Runtime third-party notices are packaged in `app/src/main/assets/licenses/`.

## Models and privacy

Download Whisper, Silero, and the Bergamot pack for your source language under **Settings → Offline models** or on the **Models** screen before starting. English captions only need the speech models. Previously installed speech models can be reused. The manifest in `app/src/main/assets/models.json` pins file names, HTTPS URLs, exact sizes and SHA-256 hashes. Whisper files use an immutable publisher revision. Silero uses the official Sherpa-compatible export with a pinned digest. Models install in app-private storage after verification, and are rehashed before a session starts. Interrupted downloads leave no installed partial model. No system archive extraction is used.

Only settings and models persist. Audio, captions and translation work stay in bounded memory; captions disappear on process death or Clear. Cloud backup and device transfer are excluded. The app's only network code downloads requested models; downloads reveal the normal connection metadata to their hosts. After downloading, airplane mode supports captioning and English translation.

## Ownership and behavior

All Kotlin app sources live under `app/src/main/java/com/livecaption/app/`. The domain contracts contain no Android imports. Root script copies have been removed.

The non-exported microphone foreground service owns one session. One AudioRecord collector supplies 16 kHz mono PCM16 frames to Silero in exact 512-sample windows. A bounded segmenter retains pre-roll, emits full partial snapshots with stable segment IDs and increasing revisions, and finalizes on silence or a five-second live limit to publish captions during continuous speech. Bergamot loads when listening starts so the first translation can reuse the loaded model.

Recognition and translation have separate bounded workers. Queued revisions coalesce per segment. Whisper transcribes audio and Bergamot translates the displayed text without a second speech decode. Translation results must match the stored session and revision. If recognition falls behind beyond queue capacity, the session reports an error and stops; translation saturation marks the affected translation failed while preserving the original caption. Finalized source text is immutable and caption history is bounded.

Pause and Stop stop capture and drain queued finals for up to 15 seconds before cancellation. Native calls already in progress must finish before safe resource release, so wall-clock cleanup can exceed that drain interval. Destruction cancels work and joins resource cleanup in application scope before releasing the session guard. The service never restarts capture after process death. Permission loss, read failures and Android microphone silencing stop the session with a visible error.

See [PRODUCTION_REPORT.md](PRODUCTION_REPORT.md) for validation results, remaining release gates and device test instructions.
