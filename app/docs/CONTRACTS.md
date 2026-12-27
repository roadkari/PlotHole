# PlotHole — Cross-System Contracts

> **Rule:** This file is mirrored across the ML, Android, and Web Dashboard repos. Each team/chat
> owns its section. Never modify a contract field without updating this file and notifying downstream
> consumers.

---

## Section A: Edge ML Pipeline, Datasets & Inference Contract (`v1.0-cnn`)

**Status:** FROZEN (`v1.0-cnn`, 2026-12-27) — Supersedes `v0.1-integration` (Quarter-Car KF + `db4`
DWT + `[1, 3]` MLP).

### A.1 Dataset Audit & Calibration Gates

| Gate                                   | Requirement                                                                                           |        Status         | Verified Resolution                                                                                                                                                                                                                                                                                                                                                                                                                            |
|:---------------------------------------|:------------------------------------------------------------------------------------------------------|:---------------------:|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Gate 1 — Units**                     | Verify IMU acceleration (`m/s²` vs `g`) and GPS speed (`m/s` vs `km/h`) across all ingestion sources. |      **CLOSED**       | Standardized strictly on **`m/s²`** (gravity-free linear acceleration) and **`km/h`** end-to-end. Audited `.pkl` trips store gravity-inclusive IMU in `m/s²` and GPS speed in `m/s` (Haversine ratios `0.970–0.996` → multiplied by `3.6` on load). Static MEMS DC bias (e.g., `10.0555 m/s²` on `thessaloniki_19_11_2023.pkl`) is stripped via per-trip mean removal during training; Android uses hardware-fused `TYPE_LINEAR_ACCELERATION`. |
| **Gate 2 — Obstacle-Detailed HDF5 Hz** | Verify native sampling rate of Obstacle-Detailed `.h5`/`.hdf5`.                                       | **DEFERRED (`v2.0`)** | Not required for `v1.0`. Supervised training uses the `564` human-annotated severity events inside `larisa_07_10_2023.pkl`. Future pothole-vs-bump multi-head classification (`v2.0`) will train on crowdsourced Android `raw_sensor_snapshot` events labeled via `plothole.in`.                                                                                                                                                               |
| **Gate 3 — Pothole Depth Boundary**    | Map physical cm depth to `ri_class = 2` vs `3`.                                                       | **DEFERRED (`v2.0`)** | Superseded for `v1.0` by Larisa's explicit human severity annotations (`small_severity -> 1`, `middle_severity -> 2`, `high_severity -> 3`).                                                                                                                                                                                                                                                                                                   |

#### Verified Training & Stress-Test Datasets (`v1.0-cnn`)

- **Supervised Training & 5-Fold CV (`larisa_07_10_2023.pkl`):** `45.2 min` (`271,177` IMU samples
  at `~100.0 Hz`, `5.00 Hz` GPS), `564` human-annotated events (`414` small, `123` middle, `27`
  high; `2` `no_anomaly` mapped to `0`), yielding `9,232` moving windows (`>= 5.0 km/h`):
  `{0: 7517, 1: 1090, 2: 494, 3: 131}`.
- **Unlabeled Unseen-City Stress Tests:**
    - `thessaloniki_01_10_2023.pkl` (`38.2 min`, `5,548` moving windows, slow city crawl) →
      `v1.0-cnn` predicts `[85.54%, 10.51%, 3.41%, 0.54%]` across classes `0–3`.
    - `thessaloniki_19_11_2023.pkl` (`42.1 min`, `6,412` moving windows, rougher urban road up to
      `19.82 m/s²` peak) → `v1.0-cnn` predicts `[64.91%, 20.82%, 9.37%, 4.90%]` across classes
      `0–3`.
- **Label Policy (`choice1_strict_severity`):** All anomaly types (`depression`, `manhole`, `crack`,
  `bump`) retain their human severity tier (`0=Smooth`, `1=Moderate`, `2=Rough`, `3=Severe`). Speed
  bumps are a documented `v1.0` confounder (`5.99%` OOF Red rate); dedicated anomaly-type separation
  is scheduled for `v2.0`.

---

### A.2 Edge Signal Processing & ONNX Runtime Contract

All legacy manual DSP stages (Quarter-Car Kalman Filter, `db4` DWT, `50 / v` velocity division, and
external `StandardScaler`) are **removed** in `v1.0-cnn`.

#### 1. On-Device Signal Preparation (Android)

- **Resampling:** Uniform monotonic `100.0 Hz` (`dt = 0.01 s`, `10 ms` grid).
- **Windowing:** `50`-sample (`0.50 s`) sliding window with `25`-sample (`50%`) stride (`4.0 Hz`
  inference cadence).
- **Stationary Red-Light Guard:** Pause inference when `speed_kmh < 5.0f`.
- **Orientation-Independent Vertical Projection (Approved):**
    - Compute gravity-projected vertical linear acceleration:
      $$a_{\text{vertical}} = \vec{a}_{\text{linear}} \cdot \frac{\vec{g}}{\|\vec{g}\|}$$
      using `Sensor.TYPE_LINEAR_ACCELERATION` and `Sensor.TYPE_GRAVITY` (preserving upward-positive
      sign convention in `m/s²`).
    - Compute Supabase summary fields `z_mean` and `z_variance` from the projected `a_vertical`
      50-sample window (never raw device `event.values[2]` when mounted upright/tilted).
    - Continue logging raw 3-axis `{x, y, z}` in `raw_sensor_snapshot` (device-frame; optionally
      include mean unit gravity `[gx, gy, gz]` per event for `v2.0`).

#### 2. Frozen ONNX Artifact & Tensor Interface

- **File:** `PaveNet_Edge_Model.onnx` (`43.83 KB`, ONNX Opset `18`, single self-contained file — no
  `.onnx.data` sidecar).
- **Architecture:** `PaveNet1DCNN` (`5,884` trainable parameters; 3× `Conv1d` + `BatchNorm1d` +
  `ReLU` + global `AvgPool`/`MaxPool` + speed fusion MLP head).
- **Embedded Normalization (Zero-Drift Guarantee):** Input standardization is baked inside the ONNX
  graph (`wf_mean = 0.0001170578`, `wf_scale = 0.38176808`, `speed_mean = 44.570038`,
  `speed_scale = 24.394081`). Android **must** pass raw physical values with zero pre-scaling.

| Direction    | Tensor Name       | Shape (Mobile) | Shape (ONNX Graph)    | Dtype     | Units / Semantics                                           |
|:-------------|:------------------|:---------------|:----------------------|:----------|:------------------------------------------------------------|
| **Input 0**  | `waveform`        | `[1, 1, 50]`   | `[batch_size, 1, 50]` | `Float32` | Gravity-free vertical acceleration (`a_vertical`) in `m/s²` |
| **Input 1**  | `speed_kmh`       | `[1, 1]`       | `[batch_size, 1]`     | `Float32` | Vehicle speed at window end in `km/h`                       |
| **Output 0** | `ri_class_scores` | `[1, 4]`       | `[batch_size, 4]`     | `Float32` | Raw unnormalized logits (`argmax` → `0, 1, 2, 3`)           |

---

### A.3 Golden Parity Acceptance Contract

- **Artifact:** `artifacts/v1.0-cnn/golden_parity_vectors.json` (`5` real Larisa waveforms:
  `class_0`, `class_1`, `class_2`, `class_3`, and `low_speed_edge_case` at `13.1862 km/h`).
- **Android JNI / ORT Test Requirement:** For all `5` vectors, pass `waveform_z_50` (`[1, 1, 50]`)
  and `speed_kmh` (`[1, 1]`) directly into `PaveNet_Edge_Model.onnx` and assert:
    1. `|actual_logit[i] - expected_logit[i]| < 1e-4` for all `i ∈ {0, 1, 2, 3}`.
    2. `argmax(actual_logits) == expected_ri_class` (exact match on all 5 vectors).

---

## Section B: Telemetry Ingestion Contract (Owner: Android Chat)

### B.1 Transport & Endpoint

- **Protocol:** HTTPS `POST` to Supabase PostgREST endpoint
  `<SUPABASE_URL>/rest/v1/road_events?on_conflict=device_id,timestamp`.

- **Auth Headers:**
    - `apikey: <SUPABASE_KEY>`
    - `Authorization: Bearer <SUPABASE_KEY>`
    - `Content-Type: application/json`
    - `Prefer: resolution=ignore-duplicates,return=minimal`

- **Payload Format:** Bounded JSON array (max `100` events per HTTP request). Local Room `id` and
  `syncStatus` are never transmitted.

- **Natural Deduplication Key:** `(device_id, timestamp)` — backed by `uq_road_events_device_ts`
  (`UNIQUE (device_id, "timestamp")`) in Section C.1.

### B.2 Event Field Specification

| Field                 | JSON / Postgres Type   | Nullable | Units / Domain                                                          | Producer Source (Android)                                                                                                     |
|-----------------------|------------------------|----------|-------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------|
| `device_id`           | `string` / `text`      | No       | UUID v4                                                                 | `DeviceConfig.getDeviceId()` (persisted in `plothole_prefs`)                                                                  |
| `device_alias`        | `string` / `text`      | No       | Non-empty trimmed UTF-8 string                                          | `DeviceConfig.getDeviceAlias()` (user-editable)                                                                               |
| `timestamp`           | `integer` / `bigint`   | No       | Unix epoch ms (UTC), strictly monotonic per device                      | Window close UTC ms (`max(nowMs, lastEventTsMs + 1)`)                                                                         |
| `h3_hexagon_id`       | `string` / `text`      | No       | 15-char lowercase hex (H3 Res 14)                                       | `AiEngine.getH3Hexagon(interpLat, interpLng, 14)` — **dropped before Room insert & upload if `"INVALID_H3"` or length != 15** |
| `speed_kmh`           | `number` / `real`      | No       | km/h ($\ge 5.0$ for admitted rows; `< 5.0` skipped by stationary guard) | Linearly interpolated `location.speed * 3.6f` across 1 Hz GPS bracket                                                         |
| `ri_class`            | `integer` / `smallint` | No       | Enum `{0, 1, 2, 3}`                                                     | `AiEngine.predict(zBuffer, speed)` ArgMax — **dropped before Room insert & upload if `< 0` or `> 3`**                         |
| `z_mean`              | `number` / `real`      | Yes\*    | $\text{m/s}^2$ (raw, gravity-free, **unnormalized**)                    | Arithmetic mean of raw 50-sample 100 Hz `TYPE_LINEAR_ACCELERATION` `z` window                                                 |
| `z_variance`          | `number` / `real`      | Yes\*    | $(\text{m/s}^2)^2$ (raw, **unnormalized**)                              | Population variance $\frac{1}{50}\sum (z_i - \bar{z})^2$ of raw 50-sample `z` window                                          |
| `raw_sensor_snapshot` | `object` / `jsonb`     | Yes\*    | Raw 3-axis $\text{m/s}^2$ arrays (len 50 @ 100 Hz)                      | Native JSON object `{x, y, z}` from `Sensor.TYPE_LINEAR_ACCELERATION` (never double-escaped as a string)                      |
| `gps_accuracy_m`      | `number` / `real`      | Yes\*    | meters ($0.0 \le x \le 20.0$ for admitted rows)                         | Conservative `max(prevFix.accuracyM, currFix.accuracyM)` across interpolated GPS bracket                                      |

**Legacy historical rows ingested prior to Room v4 (`z_mean`, `z_variance`, `raw_sensor_snapshot`)
and Room v5 (`gps_accuracy_m`) may contain `NULL`. All Android builds from `v1.3.0+` populate every
field.**

### B.3 `raw_sensor_snapshot` JSONB Schema

Each snapshot represents one **500 ms window (50 samples at exact 100 Hz)** of raw
`Sensor.TYPE_LINEAR_ACCELERATION` (device coordinate frame, gravity removed, units
in $\text{m/s}^2$). Because inference uses a **25-sample stride (`50%` overlap)** per Section A.2,
consecutive events from a continuous drive share `25` overlapping samples (trailing half of
window $k$ equals leading half of window $k+1$); downstream profilometry tools stitching continuous
traces should take either the first or second 25-sample half per event.

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "type": "object",
  "required": [
    "x",
    "y",
    "z"
  ],
  "additionalProperties": false,
  "properties": {
    "x": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "minItems": 50,
      "maxItems": 50
    },
    "y": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "minItems": 50,
      "maxItems": 50
    },
    "z": {
      "type": "array",
      "items": {
        "type": "number"
      },
      "minItems": 50,
      "maxItems": 50
    }
  }
}
```

### B.4 Sampling, Spatial Interpolation & Quality Gates (TelemetrySignalProcessor)

- **Accelerometer Acquisition & Resampling:** Requests `Sensor.TYPE_LINEAR_ACCELERATION` at 10,000
  µs (100 Hz) and deterministically resamples onto a fixed 10 ms (10,000,000 ns) monotonic timestamp
  grid via linear interpolation on `SensorEvent.timestamp`. Resets partial buffers on sensor
  stalls > 100 ms.

- **Sliding Window & Inference Cadence:** 50-sample window (0.5 s at 100 Hz) with 25-sample stride
  (50% overlap) → 250 ms / event (4.0 Hz), matching Section A.2.

- **Stationary Red-Light Guard:** Skips `AiEngine.predict()` and Room writes whenever
  `speed_kmh < 5.0f` and clears partial buffers.

- **1 Hz GPS Bracketing & Linear Interpolation:** FusedLocationProviderClient runs at
  `Priority.PRIORITY_HIGH_ACCURACY`, 1000 ms (1 Hz). Completed 250 ms windows are buffered in memory
  (bounded at 12 windows / ~3 s) and linearly interpolated in (lat, lng, speed_kmh) between`prevFix`
  and `currFix` using `elapsedRealtimeNanos` alignment
  (`windowMidMonoNs = windowEndMonoNs - 250 ms`) before H3 Res-14 binning.

- **Staleness Cap & Lock Timeout:** If `currFix.elapsedRealtimeNanos` -
  `prevFix.elapsedRealtimeNanos` > 2,000 ms, unanchored windows are dropped (zero forward/backward
  extrapolation). Silent GPS stalls > 2,500 ms clear GPS lock and buffered windows.

- **Admission & Sentinel Rejection Rules:**
    - GPS fixes with missing accuracy or accuracy > 20.0 m are rejected and clear active lock.
    - Events with `ri_class !in 0..3`, `h3_hexagon_id == "INVALID_H3"`,`h3_hexagon_id.length != 15`,
      `interpSpeedKmh < 5.0f`, or non-finite `z_mean`/`z_variance` are dropped in TelemetryService
      and defensively purged by SyncWorker.

### B.5 Idempotent Batch Upload Rules (SyncWorker)

- **Single-Flight Execution:** MainActivity enqueues manual/stop syncs via
  `enqueueUniqueWork("PlotHoleImmediateSync", ExistingWorkPolicy.KEEP, ...)`, and SyncWorker
  acquires a process-wide `Mutex.tryLock()` so periodic (15 min) and immediate syncs cannot run
  concurrently.

- **Chunked Commits:** Reads pending rows in chunks of 100 (`ORDER BY timestamp ASC LIMIT 100`),
  purges any malformed/sentinel local rows, deduplicates `(device_id, timestamp)` within each chunk,
  uploads via `?on_conflict=device_id,timestamp` +
  `Prefer: resolution=ignore-duplicates,return=minimal` (15 s connect / 30 s read & write timeouts),
  and marks only the succeeded chunk `syncStatus = 1` upon HTTP 2xx.

## Section C: Database & Dashboard Contract (Owner: Web Dashboard Chat)

### C.1 Indexes & Integrity Constraints (Applied in Production)

```sql
ALTER TABLE public.road_events
ADD COLUMN IF NOT EXISTS gps_accuracy_m real;

CREATE INDEX IF NOT EXISTS idx_road_events_h3_ts
ON public.road_events (h3_hexagon_id, "timestamp" DESC);

ALTER TABLE public.road_events
ADD CONSTRAINT uq_road_events_device_ts UNIQUE (device_id, "timestamp");
```

### C.2 Canonical Read Views (With Sentinel Guards)

```sql
CREATE OR REPLACE VIEW view_latest_road_state AS
SELECT DISTINCT ON (h3_hexagon_id)
    id,
    device_id,
    h3_hexagon_id,
    "timestamp",
    speed_kmh,
    ri_class,
    device_alias,
    z_mean,
    z_variance,
   raw_sensor_snapshot,
    device_id, 
    gps_accuracy_m
FROM road_events
WHERE ri_class BETWEEN 0 AND 3
  AND h3_hexagon_id <> 'INVALID_H3'
ORDER BY h3_hexagon_id, "timestamp" DESC;

CREATE OR REPLACE VIEW view_average_road_state AS
SELECT
    h3_hexagon_id,
    (round(avg(ri_class)))::integer AS ri_class,
    (round((avg(speed_kmh))::numeric, 1))::real AS speed_kmh,
    count(*) AS total_samples,
    max("timestamp") AS "timestamp"
FROM road_events
WHERE ri_class BETWEEN 0 AND 3
  AND h3_hexagon_id <> 'INVALID_H3'
GROUP BY h3_hexagon_id;

CREATE OR REPLACE VIEW view_worst_case_road_state AS
SELECT
    h3_hexagon_id,
    max(ri_class) AS ri_class,
    (round((avg(speed_kmh))::numeric, 1))::real AS speed_kmh,
    count(*) AS total_samples,
    max("timestamp") AS "timestamp"
FROM road_events
WHERE ri_class BETWEEN 0 AND 3
  AND h3_hexagon_id <> 'INVALID_H3'
GROUP BY h3_hexagon_id;
```

### C.3 Client Rules (PlotHole-Dashboard)

- Paginate all views via deterministic keyset pagination on `h3_hexagon_id` (1,000 rows/page).
- Exclude `raw_sensor_snapshot` from bulk map queries; lazy-load by row id / `h3_hexagon_id` on user
  click.
- Zoomed-out parent H3 rollups must remain view-aware (latest by newest timestamp, average by
  `total_samples`-weighted mean, worst_case by max).