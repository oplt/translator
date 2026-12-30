# Sherpa-ONNX Android runtime

Official release asset: https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.12.20/sherpa-onnx-1.12.20.aar

SHA-256: `e3905b1258b577d8d374db798618602ceaaff5805cbf9b356ab25267cd98144d`

The checksum was matched to the publisher's GitHub release digest. Kotlin APIs were checked against this AAR's `classes.jar` and the `v1.12.20` Kotlin and C++ source. Its bundled ONNX Runtime identifies itself as version 1.17.1. License texts are under `app/src/main/assets/licenses/`.

When replacing the runtime, verify model compatibility, JNI bindings, dependency advisories, ABI coverage and native/APK 16 KB alignment, then repeat device tests with the minified release build.
