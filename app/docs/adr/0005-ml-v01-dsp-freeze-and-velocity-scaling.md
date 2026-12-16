# ADR-0005: Freeze C++ AEKF-UI / db4 DWT Port on ONNX v0.1 Pending Reproducible v1.0 Model

- **Status:** Accepted
- **Date:** 2026-12-16
- **Scope:** Android (`cpp/native-lib.cpp`), ML (`PaveNet_Edge_Model.onnx`)

## Context

`CONTRACTS.md` Section A.2 specifies AEKF-UI suspension filtering, `db4` DWT decomposition, and
`50 km/h` velocity normalization prior to feeding `[norm_rms, norm_variance, entropy]` into
`PaveNet_Edge_Model.onnx`. During local parity verification against `v0.1`, ML discovered that the
legacy Colab notebook assigned continuous-time matrix `A` directly to `kf.F` without `dt = 0.01`
discretization—causing covariance `P` to explode (`1.59e9`) and forcing every input into
`ri_class = 3`, proving the notebook drifted from the original `v0.1` export.

## Decision

1. **Keep Implemented Fixes in `native-lib.cpp`:** Retain `50 km/h` velocity normalization
   (`50.0f / std::max(current_speed_kmh, 1.0f)` scaling RMS by `s` and variance by `s²`, entropy
   unchanged) and cached ONNX tensor-name bindings (`g_inputName`, `g_outputName`) initialized once
   in `initModel()`.
2. **Hold AEKF-UI & `db4` DWT Port:** Do not implement temporary or unverified DSP filters in C++
   against `v0.1`. Continue running `v0.1` as-is for end-to-end Android/Supabase/Web integration
   testing.
3. **Resume Gate:** Implement the final C++ DSP pipeline once ML ships a reproducible Python repo,
   closes Section A.1 calibration gates, fixes `dt = 0.01` discretization, and delivers `v1.0`
   `PaveNet_Edge_Model.onnx` with 5 validated golden parity vectors.

## Consequences

- **Positive:** Prevents wasted C++ porting effort against drifted notebook math while preserving
  full schema, 100 Hz resampling, velocity-scaling, and Supabase integration stability.
- **Negative / Trade-off:** `v0.1` road severity predictions remain interim until `v1.0` lands,
  though raw 100 Hz `raw_sensor_snapshot` payloads captured today remain 100% reusable for offline
  validation and retraining.