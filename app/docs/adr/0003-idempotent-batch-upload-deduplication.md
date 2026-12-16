# ADR-0003: Idempotent Batch Upserts and Serialized SyncWorker Execution

- **Status:** Accepted & Implemented
- **Date:** 2026-12-15 (Implemented 2026-12-16)
- **Scope:** Android (`SyncWorker`, `MainActivity`, `RoadEventDao`), Supabase (`public.road_events`)

## Context

Production inspection of hex `8e608d07556a267` revealed exact duplicate rows with identical
`timestamp`, `speed_kmh`, and `ri_class` separated by ~103 primary-key IDs (e.g., IDs `54117`/
`54220` at `1795682724333`). Two defects caused this:

1. `triggerImmediateSync()` enqueued anonymous `OneTimeWorkRequest`s that ran concurrently with
   `PlotHolePeriodicSync`, allowing two workers to read the same `syncStatus = 0` rows
   simultaneously.
2. `SyncWorker` sent all pending rows in one unbounded plain `POST` with a 10 s timeout,
   re-inserting the full batch on post-commit timeout retries.

## Decision

Enforce end-to-end idempotency using `(device_id, timestamp)` (immutable UUID rather than mutable
`device_alias`):

1. **Supabase:** Purged legacy duplicates and added `uq_road_events_device_ts`
   (`UNIQUE (device_id, "timestamp")`) plus `gps_accuracy_m real`.
2. **Android (`SyncWorker`):**
    - Guard `doWork()` with a process-wide `Mutex.tryLock()` so periodic and immediate workers never
      overlap.
    - Fetch pending rows in bounded `100`-row chunks (`getPendingEventsBatch(100)`), purge
      invalid/sentinel rows (`deleteEventsByIds`), and deduplicate `(deviceId, timestamp)` in-memory
      per chunk.
    - Post to `${BuildConfig.SUPABASE_URL}?on_conflict=device_id,timestamp` with
      `Prefer: resolution=ignore-duplicates,return=minimal`, 30 s read/write timeouts, and
      `.use { }` response closing.
    - Commit `markEventsSynced(ids)` immediately per chunk upon HTTP `2xx`.
3. **Android (`MainActivity`):** Enqueue immediate syncs via
   `WorkManager.enqueueUniqueWork("PlotHoleImmediateSync", ExistingWorkPolicy.KEEP, ...)`.

## Consequences

- **Positive:** Retries, manual force-sync taps, and periodic triggers are strictly idempotent;
  partial batch progress survives flaky cellular connections; eliminates duplicate-row skew in
  `view_average_road_state`; survives device renames without breaking key uniqueness.
- **Negative / Trade-off:** Requires strictly monotonic per-device timestamps
  (`max(nowMs, lastEventTsMs + 1)`), now enforced inside `TelemetrySignalProcessor`.