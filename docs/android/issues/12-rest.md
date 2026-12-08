# Android: rest notification and foreground service

Labels: `area:android`, `phase:5`, `priority:high`

## Goal

While a draft exists, run a health foreground service. A rest shows a countdown notification and an exact alarm for the end sound.

## Prerequisites

- `11-live-workout.md`

Follows ADR-020 and the rest rules in plan section 7. No open question.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/training/WorkoutService.kt`
- `android/app/src/main/AndroidManifest.xml` — `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_HEALTH`, `SCHEDULE_EXACT_ALARM`, service `android:foregroundServiceType="health"`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/training/RestAlarm.kt`

## Types and signatures

```kotlin
class WorkoutService : Service()

class RestAlarm(private val context: Context) {
    fun schedule(endsAt: Instant)
    fun cancel()
}
```

## Steps

1. Starting a draft starts the service. `MarkPosted` and discard stop it. The service reads the draft from `DraftStore`. It does not own a second copy.
2. Notification is ongoing. When `rest` is `Running`, `setUsesChronometer(true)`, `setChronometerCountDown(true)`, `setWhen(endsAt.toEpochMilli())`. Tap opens the live workout.
3. `RestAlarm.schedule` uses `AlarmManager.setExactAndAllowWhileIdle`. Not `USE_EXACT_ALARM`. The alarm posts a notification with the rest-end sound.
4. If the service is alive at `endsAt`, it plays the sound once and cancels the alarm.
5. When `recorder` is `Watch`, do not schedule the alarm. The watch vibrates. Play the gong on the phone only while `LiveWorkoutScreen` is resumed.
6. `SkipRest` cancels the alarm and updates the notification.

## Edge cases

- The user revoked exact alarms. The chronometer still runs. Do not block the workout. The sound may be late.
- Process death: the draft remains. The alarm still fires. The service restarts as sticky only while a draft exists. `onStartCommand` stops itself when the draft is null.
- Two rests: a new `RestStarted` replaces the alarm. One alarm id, value `1`.

## What not to do

- Do not use `USE_EXACT_ALARM`.
- Do not request location.
- Do not keep the service running when no draft exists.
- Do not schedule a phone alarm when `recorder` is `Watch`.

## Acceptance criteria

- [ ] Manifest has `foregroundServiceType="health"` and `SCHEDULE_EXACT_ALARM`
- [ ] A unit test of `RestAlarm` records the scheduled timestamp. Use a fake `AlarmManager` wrapper, not a real device clock
- [ ] Skip cancels that timestamp
- [ ] `./gradlew :app:assembleDebug :app:testDebugUnitTest` is green

## Verification

```bash
cd android && ./gradlew :app:assembleDebug :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 7. [Schedule alarms](https://developer.android.com/develop/background-work/services/alarms). ADR-020, ADR-021. PR https://github.com/henrysachs/makarra/pull/120.
