# ADR-0004: Deterministic 100 Hz Resampling, Stationary Guard & 1-Second Linear GPS Interpolation

- **Status:** Accepted & Implemented (Supersedes ADR-0001)
- **Date:** 2026-12-16
- **Scope:** Android (`TelemetrySignalProcessor`, `TelemetryService`,
  `TelemetrySignalProcessorTest`), Supabase, Web

## Context

Auditing live highway telemetry and `CONTRACTS.md` Section A revealed three signal/spatial alignment
bugs:

1. `SENSOR_DELAY_FASTEST` ran at ~200–400 Hz on modern phones instead of the 100 Hz ML training
   rate, halving window duration (~250 ms vs. 500 ms).
2. Static 1 Hz GPS caching stacked 4 consecutive windows into one 1.66 m H3 Res-14 hex, leaving
   12–15 m gaps at 50–60 km/h.
3. Stationary idle vibration at 0 km/h could be velocity-amplified up to 50× (RMS) / 2,500×
   (variance) into false `ri_class = 3` potholes, and poor GPS fixes (>20 m) drifted onto road
   shoulders.

## Decision

Extract all pure signal and spatial math into a framework-free `TelemetrySignalProcessor` covered by
JVM unit tests (`TelemetrySignalProcessorTest`):

1. **Exact 100 Hz Resampling + 50% Overlap:** Request `10,000 µs` at the HAL and linearly resample
   `SensorEvent.timestamp` onto a strict `10 ms` grid, emitting `50`-sample windows (`0.5 s`) with a
   `25`-sample stride (`4.0 Hz` cadence) matching Section A.2.
2. **Stationary Red-Light Guard:** Pause inference and clear partial buffers whenever
   `speed_kmh < 5.0f`.
3. **1-Second Linear GPS Interpolation:** Keep live dashboard `riClass` real-time, but buffer
   completed windows (`max 12`) until the next 1 Hz GPS fix arrives and linearly interpolate
   `(lat, lng, speed_kmh)` via `elapsedRealtimeNanos` alignment
   (`windowMidMonoNs = windowEndMonoNs - 250 ms`) before H3 Res-14 binning.
4. **Hard Quality & Staleness Gates:** Reject fixes with `accuracy > 20.0 m`, store conservative
   `max(prevAcc, currAcc)` in `gps_accuracy_m`, drop unanchored windows on GPS gaps `> 2.0 s` (zero
   extrapolation), and drop sentinel `ri_class` / `INVALID_H3` values prior to Room insert.

## Consequences

- **Positive:** Highway traces achieve ~3.5 m spacing at 50 km/h without >1 Hz GNSS battery drain;
  device-independent 100 Hz sampling aligns with ML training; red-light false positives and tunnel
  extrapolation artifacts are eliminated; core math is verified in ~1 s via
  `./gradlew testDebugUnitTest`.
- **Negative / Trade-off:** Local DB persistence lags real time by ~1 s (imperceptible to drivers,
  while Dashboard UI updates remain instant at 4 Hz); trailing unanchored windows on `STOP_SERVICE`
  (~0.5–1.0 s) are discarded rather than extrapolated.