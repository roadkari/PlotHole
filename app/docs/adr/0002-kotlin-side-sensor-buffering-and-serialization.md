# ADR-0002: Kotlin-Side 3-Axis Buffering & JSON Serialization with Z-Axis-Only JNI Inference

- **Status:** Accepted (Updated for Room v5 & `TelemetrySignalProcessor`)
- **Date:** 2026-12-15 (Updated 2026-12-16)
- **Scope:** Android (`TelemetrySignalProcessor`, `TelemetryService`, `AiEngine`, `native-lib.cpp`,
  `RoadEvent`)

## Context

Saving only `ri_class` prevented offline validation of false positives and mathematical road
profilometry. Capturing the 50-sample X, Y, and Z linear acceleration window (~150 floats) was
required for every event. Serializing JSON inside C++ and returning dynamic strings across JNI
introduces allocation overhead, CMake dependency bloat, and JNI string-copying cost.

## Decision

Keep the C++ ONNX inference engine strictly focused on the 50-sample Z-axis `FloatArray`
(`AiEngine.predict`), while triple-buffering `x`, `y`, and `z` (`FloatArray(50)` each) inside
Kotlin's framework-free `TelemetrySignalProcessor`. Compute raw, unnormalized `zMean` and population
`zVariance` in Kotlin, and defer `kotlinx.serialization` encoding of `SensorSnapshot(x, y, z)` until
a window is successfully GPS-anchored in `TelemetryService`. Persist to Room v5 (`RoadEvent`) and
wrap as `JSONObject` in `SyncWorker` for native PostgreSQL `jsonb` storage.

## Consequences

- **Positive:** Zero JNI string-copying overhead, no C++ JSON dependency, no wasted JSON encoding on
  dropped/unanchored windows, and raw unnormalized `z_mean` / `z_variance` / waveforms preserved
  cleanly in Supabase independent of C++ model preprocessing.
- **Negative / Trade-off:** Raw Z stats are computed in Kotlin while ONNX features are computed in
  C++; negligible cost at 50 floats (4 Hz) and keeps the JNI boundary minimal.