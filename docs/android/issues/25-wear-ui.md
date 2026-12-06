# Android: Wear workout, heart rate, and ongoing activity

Labels: `area:android`, `area:wear`, `area:health`, `phase:9`, `priority:high`

## Goal

The watch shows the open set, rest, stopwatch, and heart rate, and records strength with Health Services while the phone owns the draft.

## Prerequisites

- `24-datalayer.md`
- `12-rest.md` for the phone behavior when `recorder` is `Watch`

Follows ADR-021. No open question. No location permission.

## Files

- `android/wear/src/main/kotlin/dev/stammkneipe/makarra/wear/WorkoutService.kt`
- `android/wear/src/main/kotlin/dev/stammkneipe/makarra/wear/ExerciseRecorder.kt`
- `android/wear/src/main/kotlin/dev/stammkneipe/makarra/ui/WorkoutScreen.kt`
- Manifest: `FOREGROUND_SERVICE_HEALTH`, service `foregroundServiceType="health"`, no location permission

## Types and signatures

```kotlin
class ExerciseRecorder(private val context: Context) {
    suspend fun start(): Boolean
    suspend fun end()
    val heartRate: StateFlow<Int?>
}
```

`start` uses `ExerciseClient` for strength training. It returns false when the platform refuses. `end` ends the exercise and does not call Health Connect.

## Steps

1. When the snapshot says `recorder` is `Watch` and the `clientRequestId` matches, bind the exercise. A snapshot with `Phone` or a different id calls `end` and discards the local session.
2. If no snapshot arrives within 60 seconds of `start`, call `end`.
3. UI states match the iOS watch: set, stopwatch, rest, done, and "start on the phone" when the context is idle. Done tells the user to finish on the phone. There is no save button.
4. Heart rate on screen is the latest sample. Publish it into the snapshot at most every 5 seconds by writing the local display. The phone remains authoritative for the snapshot, so the watch sends heart rate as part of `/makarra/outbox` only as a side data item `/makarra/heart` with `{bpm, at}`. The phone copies the latest bpm into the next snapshot. Do not let the watch overwrite sets in `/makarra/snapshot`.
5. On finish, the phone reads `/makarra/heart-series` if present. The watch writes that asset when the phone publishes `WatchEnding.Saved`, as a list of `HeartSample` for the session. Cap the series at one sample per 5 seconds.
6. Ongoing activity is attached to the service notification. Static and animated icons are black and white vectors. Tap returns to the workout.
7. Ambient mode does not update the heart-rate text.
8. If the exercise ends because permission was lost or another app took over, clear the ongoing activity, notify on the watch, and do not tell the phone to discard the draft.
9. Rest end vibrates once. The phone must not also schedule the rest alarm. That rule is in issue 12. Pass `recorder = Watch` in the snapshot the phone publishes when `ExerciseRecorder.start` returned true. The phone sets `recorder` to `Watch` only after the watch acks within 8 seconds. Ack is a data item `/makarra/ack` with the `clientRequestId`. If it is missing after 8 seconds, the phone sets `recorder` to `Phone` and publishes again.

## Edge cases

- `start` returns false: phone falls back to `Phone` immediately.
- Watch reboot mid-session: the data item is still there. Start the exercise again for the same id. Do not post a second Health Connect row. The watch does not write Health Connect.
- Series asset missing at finish: the phone writes the session without heart rate.

## What not to do

- Do not request `ACCESS_FINE_LOCATION`.
- Do not add OkHttp.
- Do not add a finish or discard button.
- Do not call `HealthConnectClient` in `:wear`.
- Do not update the heart-rate text in ambient mode.

## Acceptance criteria

- [ ] Manifest has `foregroundServiceType="health"` and no location permission
- [ ] A unit test of the 8 second fallback sets `recorder` to `Phone` when no ack arrives
- [ ] A snapshot with a different `clientRequestId` ends the recorder
- [ ] `./gradlew :wear:testDebugUnitTest :wear:assembleDebug` is green

## Verification

```bash
cd android && ./gradlew :wear:testDebugUnitTest :wear:assembleDebug --stacktrace
```

Expected: `BUILD SUCCESSFUL`. A paired watch image is not required. Say in the PR if none was booted.

## References

`docs/android/PLAN.md` section 8. ADR-021. [ExerciseClient](https://developer.android.com/health-and-fitness/health-services/active-data). [Ongoing activity](https://developer.android.com/training/wearables/notifications/ongoing-activity). PR https://github.com/henrysachs/makarra/pull/120.
