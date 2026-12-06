# Android: sync repositories

Labels: `area:android`, `phase:3`, `priority:high`

## Goal

Mirror server lists in Room and flush the outbox. The UI will read the mirror. This change has no UI.

## Prerequisites

- `05-http-client.md`
- `06-room.md`

Follows ADR-020. No open question. The server owns committed rows. The draft owns the open workout.

## Files

- `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/MirrorRepository.kt`
- `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/OutboxFlusher.kt`
- Room entities for exercises, sessions, plans, templates, profile, bodyweight
- Tests with a fake `MakarraApi` and an in-memory database

## Types and signatures

```kotlin
class MirrorRepository(
    private val db: MakarraDatabase,
    private val api: MakarraApi,
    private val locale: suspend () -> String,
) {
    suspend fun refreshExercises()
    suspend fun refreshSessions()
    suspend fun refreshPlans(from: CalendarDate, to: CalendarDate)
    suspend fun refreshTemplates()
    suspend fun refreshProfile()
    suspend fun refreshBodyweight()
    suspend fun exercises(): List<Exercise>
    suspend fun sessions(): List<Session>
    suspend fun plans(): List<Plan>
    suspend fun templates(): List<Template>
    suspend fun profile(): Profile?
    suspend fun bodyweight(): List<Bodyweight>
}

class OutboxFlusher(
    private val outbox: Outbox,
    private val api: MakarraApi,
    private val onUnauthorized: suspend () -> Unit,
) {
    suspend fun flush(): FlushResult
}

sealed interface FlushResult {
    data object Done : FlushResult
    data class Stopped(val failure: ApiFailure) : FlushResult
}
```

## Steps

1. A successful refresh replaces that table. It does not touch the draft row.
2. `flush` walks `pending()` in order. Decode `payloadJson` by `OutboxKind` and call the matching `MakarraApi` method.
3. `Idempotent.replayed == true` removes the row, same as a fresh 200.
4. `ApiFailure.Network` or `Unavailable` increments `attempts` via `markAttempt` and returns `Stopped`. Later rows stay queued.
5. `Unauthorized` calls `onUnauthorized` and returns `Stopped` without incrementing. Do not clear the outbox here.
6. `Validation` removes the row and continues. The payload cannot succeed on retry. Record the message in the `FlushResult` only by stopping if you cannot represent a skip. Prefer: skip validation failures, continue, and return `Done` if the rest succeeds. Add `FlushResult.SkippedInvalid` only if you need it, as a `data class SkippedInvalid(val id: LocalId, val message: String) : FlushResult` is wrong because flush returns one result. Log nothing secret. Drop the row and continue.

## Edge cases

- Empty outbox returns `Done`.
- Profile refresh of an empty table then a failed GET leaves the previous rows. Replace only after the GET returns.
- Session JSON in the mirror uses the same serializer as the API.

## What not to do

- Do not merge two versions of a server row. Replace the table.
- Do not flush the open draft. Only queued finished work.
- Do not add WorkManager.

## Acceptance criteria

- [ ] Refresh replaces exercises and keeps the draft
- [ ] A replayed create removes the outbox row
- [ ] A network error stops the queue and leaves the failed row with attempts + 1
- [ ] `./gradlew :core:data:testDebugUnitTest` is green

## Verification

```bash
cd android && ./gradlew :core:data:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 7. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
