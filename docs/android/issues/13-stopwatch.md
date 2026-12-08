# Android: stopwatch for holds and cardio sets

Labels: `area:android`, `phase:5`, `priority:high`

## Goal

Time sets and cardio sets run on a stopwatch. Stop writes the elapsed seconds and completes the set.

## Prerequisites

- `11-live-workout.md`
- `12-rest.md` so the target cue can use the same alarm helper

Follows the reducer command `CompleteStopwatch` from issue 03. No open question.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/training/StopwatchRow.kt`
- Extend `LiveWorkoutViewModel` with `startStopwatch` and `completeStopwatch`

## Types and signatures

```kotlin
fun startStopwatch(exerciseId: LocalId, setId: LocalId)
fun completeStopwatch()
```

Both call `WorkoutReducer.reduce` with `WorkoutCommand.StartStopwatch` or `WorkoutCommand.CompleteStopwatch` and then `DraftStore.save`.

## Steps

1. A set with `usesStopwatch` shows Start, not the rep toggle.
2. Start calls `startStopwatch`. The row counts up from `stopwatch.startedAt` using the clock. It does not store ticks.
3. Stop calls `completeStopwatch`. The reducer writes 1…36000 seconds and marks the set done.
4. If `targetSeconds` is set, schedule one cue at `startedAt + targetSeconds` with `RestAlarm` while `recorder` is not `Watch`. Completing the set cancels that cue.
5. The displayed seconds match `min(36000, max(0, elapsed))` while running. The stored value is at least 1, which the reducer already clamps.

## Edge cases

- Start while another stopwatch runs: the reducer no-ops. The UI disables Start.
- Complete with no stopwatch: no-op.
- A hold shows the target as `m:ss`. A cardio set shows duration, and level and distance when set.

## What not to do

- Do not count the stopwatch down. It counts up. The rest timer is the countdown.
- Do not POST the set.
- Do not add a second reducer.

## Acceptance criteria

- [ ] ViewModel test: start then complete at 90 seconds stores `holdSeconds = 90` and `done = true` for a time set
- [ ] The same path on a cardio set stores `cardio.durationS = 90`
- [ ] A second start is ignored

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 5, command table. `ios/Makarra/Features/Training/WorkoutDraft.swift` stopwatch. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
