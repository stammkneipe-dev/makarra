# Android: import bike, swim, and weight from Health Connect

Labels: `area:android`, `area:health`, `phase:8`, `priority:high`

## Goal

Import other apps' rides, swims, and weigh-ins while the matching screen is open. Skip our own records.

## Prerequisites

- `22-health-write.md`
- `18-tracking.md`
- `19-bodyweight.md`

Follows ADR-022. No open question. Foreground only. 30-day default window. No history permission.

## Files

- `android/core/health/src/main/kotlin/dev/stammkneipe/makarra/health/HealthConnectSource.kt`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/health/HealthImporter.kt`
- DataStore keys for the three changes tokens

## Types and signatures

Implement `HealthSource`:

```kotlin
interface HealthSource {
    suspend fun ridesSince(changesToken: String?): HealthBatch<ImportedRide>
    suspend fun swimsSince(changesToken: String?): HealthBatch<ImportedSwim>
    suspend fun weightsSince(changesToken: String?): HealthBatch<ImportedWeight>
}

class HealthImporter(private val source: HealthSource, private val api: MakarraApi, private val tokens: ChangesTokenStore) {
    suspend fun importRides()
    suspend fun importSwims()
    suspend fun importWeights()
}
```

## Steps

1. Call import from the bike, swim, and weight screens on resume, after permission is granted. Not at process start. Not from a worker.
2. Skip records whose `dataOrigin.packageName` is `dev.stammkneipe.makarra`.
3. `clientRequestId` is `healthConnectRequestId(recordId)`.
4. Advance the changes token only after every POST or PATCH in that batch has succeeded. A failure keeps the old token.
5. Weight: latest sample per Berlin day, 30…300 kg. `409` `measured_on_taken` with an id becomes one PATCH. Days whose latest sample is ours are skipped.
6. Bike duration is minutes, clamped to 1…600. Swim uses pool length when the record has one of 25 or 50, otherwise null.

## Edge cases

- Empty changes return the next token and post nothing. Still store the next token.
- A changes token the platform rejects: clear it and do one read of the last 30 days, then store the new token.
- Duplicate import is a replay. Count it as success and advance.

## What not to do

- Do not import strength sessions.
- Do not read steps.
- Do not add `READ_HEALTH_DATA_IN_BACKGROUND` or `READ_HEALTH_DATA_HISTORY`.
- Do not advance the token before the POST succeeds.

## Acceptance criteria

- [ ] A record from `dev.stammkneipe.makarra` is not posted
- [ ] A failed POST leaves the stored token unchanged
- [ ] Weight 409 becomes one PATCH
- [ ] `./gradlew :core:health:testDebugUnitTest :app:testDebugUnitTest` is green

## Verification

```bash
cd android && ./gradlew :core:health:testDebugUnitTest :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 9. ADR-022. `ios/Makarra/Services/HealthSync.swift`. [Read data](https://developer.android.com/health-and-fitness/health-connect/read-data). PR https://github.com/henrysachs/makarra/pull/120.
