# ADR-0001: Decoupled ~4 Hz Inference with 1 Hz Cached GPS into H3 Res-14 Cells

- **Status:** Accepted
- **Date:** 2026-12-15
- **Scope:** Android (`TelemetryService`, `native-lib.cpp`), Supabase, Web

## Context

Road anomalies (potholes, expansion joints, washboard ripples) occur over sub-second intervals at
highway speeds (~50 km/h = ~13.9 m/s). `Sensor.TYPE_LINEAR_ACCELERATION` runs at
`SENSOR_DELAY_FASTEST` (~200 Hz), filling a 50-sample window every ~250 ms (~4 Hz). Meanwhile,
`FusedLocationProviderClient` runs at `Priority.PRIORITY_HIGH_ACCURACY` with a `1000 ms` (1 Hz)
interval to balance GPS accuracy and battery consumption.

Production Supabase queries confirmed that 4 consecutive ~250 ms windows share a single cached GPS
fix and `speed_kmh`, mapping into the same H3 Resolution 14 cell (`~6 m²` average area).

## Decision

Retain decoupled sampling rates (~4 Hz inference windows gated on 1 Hz cached GPS) and bin every
inference window into H3 Resolution 14 via embedded H3 v4.5.0 C code (`latLngToCell`), relying on
Supabase SQL views (`view_latest_road_state`, `view_average_road_state`,
`view_worst_case_road_state`) to aggregate multiple intra-second and multi-day events per hexagon.

## Consequences

- **Positive:** Captures brief impacts (250 ms resolution) without draining battery via >1 Hz GNSS
  requests; H3 Res-14 absorbs few-meter GPS drift across repeated drives.
- **Negative / Trade-off:** At 50 km/h, a vehicle travels ~14 m between GPS fixes, so consecutive ~
  250 ms events can cluster onto the same Res-14 hex until the next 1 Hz fix arrives.
- **Follow-up:** If sub-cell linear positioning becomes necessary for profilometry,
  dead-reckon/interpolate `(lat, lng)` along heading + speed between 1 Hz fixes before calling
  `getH3Hexagon`.