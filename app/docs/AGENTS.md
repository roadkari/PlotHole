# AGENTS.md — PlotHole Android

Coding-agent rules for `com.app.plothole` (Kotlin + Jetpack Compose + C++17 NDK/ONNX/H3).

## Source-of-Truth Docs

- `ARCHITECTURE.md` — end-to-end sensor, JNI/ONNX, H3, Room, and WorkManager design.
- `CONTRACTS.md` — Section B (Android ingestion contract) & Section C (Supabase schema/views).
- `docs/adr/` — recorded architecture decisions (read before changing sampling, JNI, or sync).

## Build & Test Commands

```bash
./gradlew assembleDebug              # Build debug APK (runs extractOnnx + CMake + KSP)
./gradlew assembleRelease            # Build release APK (CI signs via GitHub Secrets)
./gradlew testDebugUnitTest          # Run JVM unit tests
./gradlew connectedDebugAndroidTest  # Run instrumented Android tests on device/emulator