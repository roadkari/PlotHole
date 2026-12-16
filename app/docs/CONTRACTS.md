# PlotHole — Cross-System Contracts

> **Rule:** This file is mirrored across the ML, Android, and Web Dashboard repos. Each team/chat
> owns its section. Never modify a contract field without updating this file and notifying downstream
> consumers.

---

## Section A: ML Model & Labeling Contract (Owners: ML + Datasets Chats)

### A.1 Labeling & Calibration Basis

- **4-Class Target Contract (`ri_class`):** Integer enum standardized across ML, Android, and
  `plothole.in`:
    - `0` = Smooth (Green, $RI < 1.5$)
    - `1` = Moderate (Yellow, $1.5 \le RI < 2.5$)
    - `2` = Rough (Orange, $2.5 \le RI < 3.5$)
    - `3` = Severe (Red, $RI \ge 3.5$)
- **Baseline Windowing & Signal Basis:** 50-sample windows of gravity-aligned vertical (Z-axis)
  linear acceleration (**0.5 s at 100 Hz** baseline), paired with AEKF-UI suspension filtering and
  DWT time-frequency feature extraction.
- **Velocity Normalization:** Vertical acceleration scales with forward velocity
  ($f = \Omega \cdot v$); all training and inference features must be speed-normalized using
  synchronized GPS ground speed prior to RI binning.
- **Training & Calibration Sources:**
    - *Primary continuous source:* Kaggle Road Quality Dataset (100 Hz IMU linear acceleration +
      gyro; 5 Hz GPS).
    - *Ground-truth anomaly & confounder source:* Obstacle-Detailed HDF5 Dataset (163 potholes with
      cm depth labels; 101 `"OK"`/`"not OK"` speed bumps so `"OK"` speed bumps are never classified
      as `ri_class = 3`).
    - *Excluded:* Bridgestone BS Dataset (proprietary/GDPR/NDA), THU-RSXD RSRD (3D point clouds, no
      100 Hz smartphone IMU).
- **Mandatory Calibration Gates (Pre-ONNX v1 Freeze):**
    1. Confirm whether illustrative `1.5 / 2.5 / 3.5` RI cutoffs operate in $\text{m/s}^2$ or $g$.
    2. Verify native sampling Hz of `accelerometer.xyz` HDF5 streams.
    3. Lock the exact pothole-depth cm boundary separating `ri_class = 2` vs. `3`.

### A.2 ONNX Runtime Interface *(Owner: ML Chat)*

- **Model Artifact:** `PaveNet_Edge_Model.onnx` (`5 KB`, packaged in Android `src/main/assets/`;
  discard any `0 KB` `.onnx.data` sidecar).
- **Model Format & Opset:** ONNX **opset 18** (CPU Execution Provider, `IntraOpNumThreads = 1`,
  `ORT_ENABLE_ALL`).
- **Expected Sampling Rate & Windowing:**
    - **Sampling Rate:** `100 Hz` *(CRITICAL: Android `Sensor.TYPE_LINEAR_ACCELERATION` polling must
      match training frequency).*
    - **Window Size (`N`):** `50` samples (`0.5 s` at 100 Hz), Z-axis only (v1).
    - **Stride / Overlap:** `25` samples (`50%` overlap -> `~250 ms` / `~4 Hz` inference cadence,
      matching the `271,167` samples -> `10,845` training windows ratio).
- **Input Tensor:**
    - **Binding:** Input index `0` — resolve dynamically via `GetInputNameAllocated(0, allocator)`
      and cache once inside `initModel()`.
    - **Shape & Dtype:** `[1, 3]`, `Float32` (`ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT`, enum `1`).
    - **Strict Feature Order:** `[norm_rms, norm_variance, entropy]`.
    - **Required Pre-Tensor Pipeline (C++ / Edge):**
        1. **Gravity Removal:** Gravity-free Z-axis acceleration (`Sensor.TYPE_LINEAR_ACCELERATION`,
           or strip static $\pm 9.81\text{ m/s}^2$ if $|\bar{z}| > 8.0$).
        2. **Filtering & Decomposition:** Apply AEKF-UI suspension filtering followed by `db4`
           Discrete Wavelet Transform (DWT) on the 50-sample Z-axis window.
        3. **Velocity Normalization (`current_speed_kmh`):** `current_speed_kmh` is **not** a 4th
           tensor input; it scales the post-AEKF / `db4`-DWT feature values to the `50 km/h`
           reference speed prior to packing `[norm_rms, norm_variance, entropy]`:
            - `norm_scalar = 50.0f / std::max(current_speed_kmh, 1.0f)` (algebraically identical to
              `v_ref_ms / (max(speed_kmh, 1.0) * 1000 / 3600)`).
            - `norm_rms = rms_val * norm_scalar`
            - `norm_variance = variance_val * (norm_scalar * norm_scalar)`
            - `entropy` is unmodified (scale-invariant under positive multiplicative scaling).
            - **Recommended Ingestion Guard (Android Service Layer):** Keep the `1.0f` floor in C++
              for training parity, but skip inference/uploads in `TelemetryService` when
              `speed_kmh < 5.0f` so idle vibration at traffic lights is not amplified up to `2,500×`
              into false `ri_class = 3` events.
        4. **Feature Definitions (on filtered, speed-normalized window $x_0 \dots x_{49}$):**
            - $\text{norm\_rms} = \sqrt{\frac{1}{50}\sum_{i=0}^{49} x_i^2}$
            - $\text{norm\_variance} = \frac{1}{50}\sum_{i=0}^{49} (x_i - \bar{x})^2$
            - $\text{entropy} = -\sum_{i=0}^{49} p_i \ln (p_i)$,
              where $p_i = \frac{x_i^2}{\sum_{j=0}^{49} x_j^2}$ (`0.0f` if total energy is `0.0f`;
              skip terms with $p_i \le 0$).
    - **Tracked Implementation Gap (`native-lib.cpp`):** Current Android C++ code accepts
      `current_speed_kmh` in `AiEngine.predict(zBuffer, speed)` but does not yet apply AEKF-UI,`db4`
      DWT, or `50 km/h` velocity scaling before computing `{RMS, variance, entropy}`. Keep Supabase
      `z_mean` / `z_variance` (Section B.2) as raw unnormalized window stats even after this gap is
      closed.
- **Output Tensor:**
    - **Binding:** Output index `0` — resolve dynamically via `GetOutputNameAllocated(0, allocator)`
      and cache once inside `initModel()`.
    - **Shape & Dtype:** `[1, 4]`, `Float32` (ONNX enum `1`) — **raw unnormalized logits** (no
      embedded `Softmax` or `ArgMax` node).
    - **Post-Processing (`ri_class` Mapping):** Consumers must read 4 `float` logits (never cast to
      `int64_t*`) and compute `ri_class = argmax(logits[0..3])` (e.g., `std::max_element` in C++),
      mapping `0` = Smooth, `1` = Moderate, `2` = Rough, `3` = Severe. Return `-1` on
      session/length/runtime error (dropped before upload per Section B.2).
- **Verified Edge Latency (Android `arm64-v8a`, `n=200` post-warmup):** `0.13 ms` (`130 µs`) ONNX
  `session.Run`; `0.21 ms` (`210 µs`) end-to-end C++/JNI `predict()`.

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
- **Natural Deduplication Key:** `(device_id, timestamp)` — requires `uq_road_events_device_ts`
  (`UNIQUE (device_id, "timestamp")`) in Section C.1.

### B.2 Event Field Specification

| Field                 | JSON / Postgres Type   | Nullable | Units / Domain                                     | Producer Source (Android)                                                                                                     |
|:----------------------|:-----------------------|:--------:|:---------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------|
| `device_id`           | `string` / `text`      |    No    | UUID v4                                            | `DeviceConfig.getDeviceId()` (persisted in `plothole_prefs`)                                                                  |
| `device_alias`        | `string` / `text`      |    No    | Non-empty trimmed UTF-8 string                     | `DeviceConfig.getDeviceAlias()` (user-editable)                                                                               |
| `timestamp`           | `integer` / `bigint`   |    No    | Unix epoch ms (UTC), strictly monotonic per device | Window close UTC ms (`max(nowMs, lastEventTsMs + 1)`)                                                                         |
| `h3_hexagon_id`       | `string` / `text`      |    No    | 15-char lowercase hex (H3 Res 14)                  | `AiEngine.getH3Hexagon(interpLat, interpLng, 14)` — **dropped before Room insert & upload if `"INVALID_H3"` or length != 15** |
| `speed_kmh`           | `number` / `real`      |    No    | km/h ($\ge 0.0$)                                   | Interpolated `location.speed * 3.6f` (`FusedLocationProviderClient`)                                                          |
| `ri_class`            | `integer` / `smallint` |    No    | Enum `{0, 1, 2, 3}`                                | `AiEngine.predict(zBuffer, speed)` ArgMax — **dropped before Room insert & upload if `< 0` or `> 3`**                         |
| `z_mean`              | `number` / `real`      |   Yes*   | $\text{m/s}^2$ (gravity-free)                      | Arithmetic mean of 50-sample 100 Hz `z` window                                                                                |
| `z_variance`          | `number` / `real`      |   Yes*   | $(\text{m/s}^2)^2$                                 | Population variance $\frac{1}{50}\sum (z_i - \bar{z})^2$ of 50-sample 100 Hz `z` window                                       |
| `raw_sensor_snapshot` | `object` / `jsonb`     |   Yes*   | 3-axis $\text{m/s}^2$ arrays (len 50 @ 100 Hz)     | Native JSON object `{x, y, z}` from `Sensor.TYPE_LINEAR_ACCELERATION` (never double-escaped as a string)                      |
| `gps_accuracy_m`      | `number` / `real`      |   Yes*   | meters ($0.0 \le x \le 20.0$ for admitted rows)    | Worst-case `max(prevLoc.accuracy, currLoc.accuracy)` across the interpolated GPS bracket                                      |

*\*Legacy historical rows ingested prior to Room v4 (`z_mean`, `z_variance`, `raw_sensor_snapshot`)
and Room v5 (`gps_accuracy_m`) may contain `NULL`. All current Android builds MUST populate every
field.*

### B.3 `raw_sensor_snapshot` JSONB Schema

Each snapshot represents one non-overlapping **500 ms window (50 samples at exact 100 Hz)** of
`Sensor.TYPE_LINEAR_ACCELERATION` (device coordinate frame, gravity removed, units
in $\text{m/s}^2$).

```json
{
  "$schema": "[https://json-schema.org/draft/2020-12/schema](https://json-schema.org/draft/2020-12/schema)",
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

---

## Section C: Database & Dashboard Contract (Owner: Web Dashboard Chat)

### C.1 Indexes & Integrity Constraints

```sql
CREATE INDEX IF NOT EXISTS idx_road_events_h3_ts
ON road_events (h3_hexagon_id, "timestamp" DESC);

-- Recommended after deduplicating existing rows:
-- ALTER TABLE road_events
-- ADD CONSTRAINT uq_road_events_device_ts UNIQUE (device_id, "timestamp");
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
    raw_sensor_snapshot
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

### C.3 Client Rules (`PlotHole-Dashboard`)

- Paginate all views via deterministic keyset pagination on `h3_hexagon_id` (1,000 rows/page).
- Exclude `raw_sensor_snapshot` from bulk map queries; lazy-load by row `id` / `h3_hexagon_id` on
  user click.
- Zoomed-out parent H3 rollups must remain view-aware (`latest` by newest `timestamp`, `average` by
  `total_samples`-weighted mean, `worst_case` by `max`).