# Android: supersets and warm-ups in the live workout

Labels: `area:android`, `phase:5`, `priority:high`

## Goal

Link exercises into a superset, suggest the warm-up ramp, and show the round order.

## Prerequisites

- `02-domain-rules.md`
- `11-live-workout.md`

Follows ADR-020. The ramp matches `WarmupRules`. The setting defaults to off. No open question.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/training/ExerciseMenu.kt`
- Extend `WorkoutReducer` with:

```kotlin
fun linkWithNext(draft: WorkoutDraft, exerciseId: LocalId): WorkoutDraft
fun unlink(draft: WorkoutDraft, exerciseId: LocalId): WorkoutDraft
fun suggestWarmups(draft: WorkoutDraft, exerciseId: LocalId, ramp: WarmupRules): WorkoutDraft
fun toggleWarmup(draft: WorkoutDraft, exerciseId: LocalId, setId: LocalId): WorkoutDraft
```

Add these to the interface in `Draft.kt` and to `DefaultWorkoutReducer`.

## Steps

1. `linkWithNext` sets the same superset number on this exercise and the next strength exercise. If `SupersetRules.issue` returns an issue, leave the draft unchanged and surface `issue.message`.
2. `unlink` clears the number on the whole adjacent run.
3. `suggestWarmups` inserts `WarmupRules.ramp` sets, `warmup = true`, `restSeconds = 60`, before the work sets, only when the exercise has a work weight above 20 kg. Empty ramp is a no-op.
4. A preference `suggestWarmups` in DataStore defaults to false. When it is true, `addExercise` calls `suggestWarmups` after append.
5. The live list shows warm-ups first and labels superset work sets with `WatchFlow.label` (`A1`, `B1`). Checking a set inside an open round does not start rest. The reducer already does this. The UI just displays `RestState`.

## Edge cases

- Linking a cardio exercise fails with the English superset message. Do not translate that validation string in the domain. The UI may show it as-is.
- Suggest on a hold exercise inserts nothing. Holds are not barbell ramps.
- Toggling warmup on a cardio set is a no-op.

## What not to do

- Do not rest between superset letters.
- Do not turn the ramp on by default.
- Do not send warm-ups as work sets in `newWorkout`. The reducer already splits them. Do not "fix" that.

## Acceptance criteria

- [ ] Linking two strength exercises then completing A1 does not start rest while B1 is open
- [ ] Ramp for 100 kg is 20×10, 50×5, 70×3, 85×1, each `warmup = true`
- [ ] Preference default is false

## Verification

```bash
cd android && ./gradlew :core:model:check :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 5. `ios/Makarra/Features/Training/WarmupRamp.swift`, `ios/Shared/WorkoutFlow.swift`. ADR-009 and ADR-012 are the product rules. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
