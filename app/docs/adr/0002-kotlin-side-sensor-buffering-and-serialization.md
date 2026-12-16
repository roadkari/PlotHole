# ADR-0002: Kotlin-Side 3-Axis Buffering & JSON Serialization with Z-Axis-Only JNI Inference

- **Status:** Accepted
- **Date:** 2026-12-15
- **Scope:** Android (`TelemetryService`, `AiEngine`, `native-lib.cpp`, `RoadEvent`)

## Context

Saving only `ri_class` prevented offline validation of false positives and mathematical road
profilometry (double integration / quarter-car transfer modeling). Capturing the 50-sample X, Y, and
Z linear acceleration window (~150 floats = ~600 bytes raw) was required for every event.
Serializing JSON inside C++ and returning dynamic strings across JNI introduces allocation overhead,
CMake dependency bloat, and JNI string-copying cost.

## Decision

Keep the C++ ONNX inference engine strictly focused on the 50-sample Z-axis `FloatArray`
(`AiEngine.predict`), while triple-buffering `xBuffer`, `yBuffer`, and `zBuffer` (`FloatArray(50)`
each) directly in Kotlin `TelemetryService`. Compute `zMean` and `zVariance` and encode
`SensorSnapshot(x, y, z)` to JSON using `kotlinx.serialization` in Kotlin, persisting to Room v4 and
wrapping as `JSONObject` in `SyncWorker` for native PostgreSQL `jsonb` storage.

## Consequences

- **Positive:** Zero JNI string-copying overhead, no third-party C++ JSON library added to CMake,
  unchanged ultra-fast ONNX inference path, and queryable `jsonb` waveforms in Supabase for web
  tooltips and model retraining.
- **Negative / Trade-off:** `zMean` and `zVariance` are computed in both Kotlin (for DB columns) and
  C++ (for ONNX features); negligible cost at 50 floats (~4 Hz) and keeps the JNI boundary minimal.