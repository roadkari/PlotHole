# PlotHole Android Architecture

PlotHole is an edge-AI road surface monitoring app (`com.app.plothole`, `minSdk 30`,
`compileSdk/targetSdk 37`, `arm64-v8a`). It captures linear acceleration and GPS in a Foreground
Service, resamples IMU streams to exact 100 Hz, runs on-device ONNX Runtime classification in C++,
linearly interpolates sub-second positions into Uber H3 Resolution 14 cells, buffers events locally
in Room v5, and syncs idempotent chunks to Supabase.

## System Dataflow

```text
[TYPE_LINEAR_ACCELERATION @ 10,000 µs (100 Hz)]   [FusedLocationProviderClient @ 1 Hz]
        │  (X, Y, Z in m/s², gravity removed)             │  (lat, lng, speed, accuracy <= 20 m)
        ▼                                                 ▼
[TelemetryService (Hardware Adapter)] ─────────► [TelemetrySignalProcessor (Pure Kotlin)]
                                                   ├─ Exact 100 Hz monotonic resampler (10 ms grid)
                                                   ├─ 50-sample window / 25-sample stride (50% overlap, 4 Hz)
                                                   ├─ Stationary Red-Light Guard (< 5.0 km/h paused)
                                                   ├─ JNI: AiEngine.predict(z[50], speed) -> ri_class (0..3)
                                                   └─ 1 s linear GPS interpolation (2 s staleness cap)
                                                          │
        ┌─────────────────────────────────────────────────┘
        ▼
[JNI: AiEngine -> libplothole.so (C++17)]
  ├─ Velocity scaling (50 km/h ref, 1.0 km/h floor) -> [norm_rms, norm_variance, entropy]
  ├─ ONNX Runtime (CPU, 1 thread, cached tensor names): PaveNet_Edge_Model.onnx (v0.1)
  └─ Uber H3 v4.5.0 (C): latLngToCell(interpLat, interpLng, res=14) -> h3_hexagon_id
        │
        ▼
[Room SQLite: plothole_database (v5)] ──► road_events (syncStatus = 0 PENDING)
        │                                       ▲
        │ StateFlow (TelemetryViewModel)        │ 100-row chunks + Mutex single-flight
        ▼                                       ▼
[Jetpack Compose UI (Material 3)]     [WorkManager: SyncWorker (OkHttp)]
  ├─ DashboardRoute (+ 3D Axis Canvas)          │ POST ?on_conflict=device_id,timestamp
  ├─ InspectorRoute                             ▼
  └─ SettingsRoute (+ Smart OTA / Prune) [Supabase: public.road_events]
```