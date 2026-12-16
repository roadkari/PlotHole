# ADR-0003: Idempotent Batch Upserts and Serialized SyncWorker Execution

- **Status:** Proposed (Action Required)
- **Date:** 2026-12-15
- **Scope:** Android (`SyncWorker`, `MainActivity`), Supabase (`public.road_events`)

## Context

Production inspection of hex `8e608d07556a267` revealed exact duplicate rows with identical
`timestamp`, `speed_kmh`, and `ri_class` separated by ~103 primary-key IDs (e.g., IDs `54117`/
`54220` at `1795682724333`). Two defects in `SyncWorker` / `MainActivity` cause this:

1. `triggerImmediateSync()` enqueues anonymous `OneTimeWorkRequest`s that run concurrently with
   `PlotHolePeriodicSync` (or repeated manual taps), allowing two workers to read the same
   `syncStatus = 0` rows before either marks them `syncStatus = 1`.
2. `SyncWorker` sends all pending rows in one unbounded plain `POST` (`Prefer: return=minimal`). If
   OkHttp hits its 10 s read timeout after Supabase commits, `Result.retry()` re-inserts the entire
   batch.

## Decision

Enforce end-to-end idempotency across Supabase and Android:

1. **Supabase:** Add `UNIQUE (device_alias, "timestamp")` on `public.road_events` (after
   deduplicating existing rows).
2. **Android (`SyncWorker`):**
    - Post to `${BuildConfig.SUPABASE_URL}?on_conflict=device_alias,timestamp` with
      `Prefer: resolution=ignore-duplicates,return=minimal`.
    - Upload pending rows in bounded chunks (100–250 rows/request), marking each chunk
      `syncStatus = 1` upon HTTP `2xx`.
    - Deduplicate `(deviceAlias, timestamp)` in-memory per chunk before encoding.
3. **Android (`MainActivity`):** Serialize immediate syncs via
   `WorkManager.enqueueUniqueWork("PlotHoleImmediateSync", ExistingWorkPolicy.KEEP, ...)` (or unify
   periodic + immediate sync behind a single mutex/unique work chain).

## Consequences

- **Positive:** Retries, app restarts, and concurrent sync triggers become strictly idempotent;
  partial chunk progress survives flaky mobile networks; eliminates skewed averages in
  `view_average_road_state`.
- **Negative / Trade-off:** Requires one-time deduplication of existing production rows in Supabase
  before creating the `UNIQUE` index, and requires fleet operators not to reuse the exact same
  `device_alias` on two devices running simultaneously (future hardening may migrate the constraint
  to `(device_id, timestamp)`).