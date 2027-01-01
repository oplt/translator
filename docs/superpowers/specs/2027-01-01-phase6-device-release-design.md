# Phase 6 — Device testing and release preparation

## Intent

Prepare a release candidate and complete every acceptance check that can be executed in this environment, while keeping physical-hardware checks explicitly blocked until supported glasses and an ARM64 phone are available. An Android 37 emulator and `adb` are available for simulator smoke checks.

## Goals

- Record a complete connection, audio, display, lifecycle, privacy, performance, and release acceptance matrix.
- Add a release verification task that checks package configuration, native libraries, manifest permissions, and signing readiness.
- Configure signing from environment/Gradle properties only; never commit secrets.
- Add instrumentation/checklists for 30-minute sessions and performance evidence.
- Run unit and release-build verification and keep hardware rows blocked rather than inferred.

## Non-goals

- No claim that real glasses, Bluetooth, battery, heat, lighting, or process-death tests passed.
- No committed keystore, password, client secret, or vendor license.
- No synthetic evidence presented as physical-device evidence.

## Approaches

1. Mark Phase 6 complete from unit tests — rejected.
2. Add only a prose checklist — rejected because release-build and native compatibility are not executable.
3. Build an evidence matrix plus executable release verification and opt-in device runbook — selected.

## Design

The acceptance matrix is stored in `docs/phase6-evidence.tsv` and summarized in Markdown. Unit tests validate matrix completeness and physical-evidence blocking rules. A Gradle `verifyRelease` task assembles release and checks APK/native packaging/manifest/signing prerequisites. Signing uses properties or environment variables. Physical results require the device runbook and evidence artifacts.
