# Android: Room draft store and outbox

Labels: `area:android`, `phase:3`, `priority:high`

## Goal

Persist the workout draft and the outbox in Room. Encrypt nothing in this change except leaving a seam for the token file.

## Prerequisites

- `04-serialization.md` (draft and outbox payloads are JSON)

Follows ADR-020. No open question.

## Files

- `android/settings.gradle.kts` — `include(":core:data")`
- `android/core/data/build.gradle.kts` — Android library, `minSdk` 34, `compileSdk` 37, Room 2.8.5
- `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/MakarraDatabase.kt`
- `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/RoomDraftStore.kt`
- `android/core/data/src/main/kotlin/dev/stammkneipe/makarra/data/RoomOutbox.kt`
- `android/core/data/src/test/kotlin/dev/stammkneipe/makarra/data/DraftStoreTest.kt`

## Types and signatures

Implement `DraftStore` and `Outbox` from `Ports.kt`:

```kotlin
interface DraftStore {
    suspend fun load(): WorkoutDraft?
    suspend fun save(draft: WorkoutDraft?)
}

interface Outbox {
    suspend fun enqueue(entry: OutboxEntry)
    suspend fun pending(): List<OutboxEntry>
    suspend fun markAttempt(id: LocalId, attempts: Int)
    suspend fun remove(id: LocalId)
}
```

Schema: table `draft` with a single row id `0` and a JSON column. Table `outbox` with `id`, `kind`, `payloadJson`, `createdAt` epoch millis, `attempts`. `pending()` is ordered by `createdAt` then id.

## Steps

1. Create the Android library. `namespace` `dev.stammkneipe.makarra.data`. No Compose.
2. Serialize `WorkoutDraft` with the same serializers as the model. `save(null)` deletes the row.
3. Robolectric test: save a draft with one done set and a running rest, reload it, assert equality, save null, assert load is null.
4. Outbox test: enqueue two entries, pending returns both in order, markAttempt updates attempts, remove drops one.

## Edge cases

- A draft JSON this version cannot decode: `load` throws `IllegalStateException`. Do not delete the row. The caller decides.
- `enqueue` of an id that exists replaces the payload and resets nothing else. Document that callers use `LocalId.random()` so this does not happen. The replace keeps `attempts`.

## What not to do

- Do not mirror sessions or exercises yet. That is issue 07.
- Do not add WorkManager.
- Do not put the API token in this database.

## Acceptance criteria

- [ ] Robolectric tests pass on the JVM
- [ ] Schema is version 1 with `exportSchema = true` and the schema JSON committed under `android/core/data/schemas`
- [ ] `./gradlew :core:data:testDebugUnitTest` is green

## Verification

```bash
cd android && ./gradlew :core:data:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 7. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
