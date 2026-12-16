# ADR-0001: Decoupled ~4 Hz Inference with 1 Hz Cached GPS into H3 Res-14 Cells

- **Status:** Superseded by [ADR-0004](0004-100hz-resampling-and-linear-gps-interpolation.md)
- **Date:** 2026-12-15 (Superseded 2026-12-16)
- **Scope:** Android (`TelemetryService`, `native-lib.cpp`), Supabase, Web

## Context

Road anomalies occur over sub-second intervals at highway speeds (~50 km/h = ~13.9 m/s). Early
builds registered `Sensor.TYPE_LINEAR_ACCELERATION` at `SENSOR_DELAY_FASTEST` (~200 Hz), filling a
50-sample window every ~250 ms (~4 Hz), while `FusedLocationProviderClient` updated at `1000 ms` (1
Hz) and cached a single `(lat, lng)` fix.

## Decision

Initially retained decoupled ~4 Hz inference with static 1 Hz cached GPS binning into H3 Res-14
cells, relying on Supabase SQL views to aggregate repeated intra-second rows.

## Consequences (Reason for Superseding)

Production telemetry audits uncovered two defects:

1. `SENSOR_DELAY_FASTEST` (~200 Hz) caused 50-sample windows to span ~250 ms instead of the 500 ms
   (100 Hz) training cadence in `CONTRACTS.md` Section A.
2. Reusing static 1 Hz fixes stacked 4 windows into a single ~1.66 m Res-14 hex, leaving 12–15 m (
   "bus-sized") unmapped gaps at highway speeds.