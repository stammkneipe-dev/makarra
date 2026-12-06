# Android: write workouts and weight to Health Connect

Labels: `area:android`, `area:health`, `phase:8`, `priority:high`

## Goal

After a successful save, write one Health Connect session or weight. The watch does not write.

## Prerequisites

- `15-finish.md`
- `18-tracking.md`
- `19-bodyweight.md`

Follows ADR-022. No open question. No background permission. No history permission.

## Files

- `android/settings.gradle.kts` — `include(":core:health")`
- `android/core/health/build.gradle.kts` — `androidx.health.connect:connect-client` 1.1.0, `minSdk` 34
- `android/core/health/src/main/kotlin/dev/stammkneipe/makarra/health/HealthConnectSink.kt`
- `android/app/src/main/AndroidManifest.xml` — the read/write permissions from ADR-022 and the two rationale intent filters copied from https://developer.android.com/health-and-fitness/health-connect/get-started
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/health/HealthRationaleActivity.kt`

## Types and signatures

Implement `HealthSink`:

```kotlin
interface HealthSink {
    suspend fun writeStrength(clientRequestId: String, start: Instant, end: Instant, title: String, heartRate: List<HeartSample>)
    suspend fun writeBike(clientRequestId: String, start: Instant, end: Instant, distanceKm: Double?, kcal: Int?)
    suspend fun writeSwim(clientRequestId: String, start: Instant, end: Instant, distanceM: Int?, poolLengthM: Int?, kcal: Int?)
    suspend fun writeWeight(clientRequestId: String, measuredOn: CalendarDate, weightKg: Double)
}
```

## Steps

1. `FinishWorkout` calls `writeStrength` only after `FinishOutcome.Posted`, and only when `recorder` is not `Off` and `startedAt` is non-null. Missing permission: skip the write, do not fail the finish.
2. Exercise type strength is `EXERCISE_TYPE_STRENGTH_TRAINING`. Bike is `EXERCISE_TYPE_BIKING_STATIONARY`. Swim is `EXERCISE_TYPE_SWIMMING_POOL`, or `EXERCISE_TYPE_SWIMMING_OPEN_WATER` when `poolLengthM` is null.
3. `metadata.clientRecordId` is `clientRequestId`. `clientRecordVersion` is 1.
4. Write `HeartRateRecord` only when `heartRate` is non-empty. Write `ActiveCaloriesBurnedRecord` only when kcal is non-null. Write distance only when the distance argument is non-null.
5. Weight time is 12:00 Europe/Berlin on `measuredOn`.
6. Rationale activity shows why and links `https://privacy.stammkneipe.dev/makarra/`. Copy the intent filters from the current get-started page if they differ from memory.
7. Manifest permissions: exercise, heart rate write, active calories write, distance read/write, weight read/write. No `READ_HEALTH_DATA_IN_BACKGROUND`. No `READ_HEALTH_DATA_HISTORY`.

## Edge cases

- `end` before `start`: do not write. Finish should not produce this. Guard anyway.
- Health Connect unavailable: `HealthConnectClient.getSdkStatus` is not `SDK_AVAILABLE`. Skip. Do not send the user to a store on API 34, where it is part of the OS. If status is unavailable, show one sentence in settings.
- Insert with the same `clientRecordId` updates. Callers pass the same id on retry.

## What not to do

- Do not write from `:wear`.
- Do not write segments or laps.
- Do not request steps, sleep, or location.
- Do not fail the POST because Health Connect failed.

## Acceptance criteria

- [ ] Mapper test: strength with two heart samples produces one exercise session and one heart-rate record, both with the same `clientRecordId`
- [ ] `recorder == Off` does not call the sink
- [ ] Manifest has no background-read permission
- [ ] `./gradlew :core:health:testDebugUnitTest :app:assembleDebug` is green

## Verification

```bash
cd android && ./gradlew :core:health:testDebugUnitTest :app:assembleDebug --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 9. ADR-022. [Get started](https://developer.android.com/health-and-fitness/health-connect/get-started). PR https://github.com/henrysachs/makarra/pull/120.
