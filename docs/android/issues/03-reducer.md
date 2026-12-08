# Android: workout flow, rest timer, and draft reducer

Labels: `area:android`, `phase:1`, `priority:high`

## Goal

Implement `WatchFlow` and `WorkoutReducer` so a live workout can be reduced without Android or a network.

## Prerequisites

- `02-domain-rules.md` (`SupersetRules` and `SetRules` exist)

Follows ADR-020 and ADR-021. No open question. Rest rules are fixed in plan section 5.

## Files

- `android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/DefaultWorkout.kt` — `DefaultWatchFlow`, `DefaultWorkoutReducer`
- `android/core/model/src/test/kotlin/dev/stammkneipe/makarra/model/WorkoutReducerTest.kt`

Do not change `Draft.kt` or `Watch.kt` signatures.

## Types and signatures

```kotlin
interface WorkoutReducer {
    fun reduce(draft: WorkoutDraft, command: WorkoutCommand, at: Instant): ReduceResult
    fun newWorkout(draft: WorkoutDraft): NewStrengthSession?
    fun fromPlan(plan: Plan, performedOn: CalendarDate, clientRequestId: String, at: Instant): WorkoutDraft
    fun free(performedOn: CalendarDate, clientRequestId: String, title: String, at: Instant): WorkoutDraft
}

interface WatchFlow {
    fun blocks(exercises: List<DraftExercise>): List<List<Int>>
    fun nextOpenSet(exercises: List<DraftExercise>): SetPath?
    fun after(path: SetPath, exercises: List<DraftExercise>): AfterSet
    fun label(path: SetPath, exercises: List<DraftExercise>): String?
    fun snapshot(draft: WorkoutDraft, applied: List<String>, heartRateBpm: Int?): WatchSnapshot
}
```

`snapshot` includes at most 60 open steps. `applied` is copied through. `heartRateBpm` is stored as given.

## Steps

Implement the command table in `docs/android/PLAN.md` section 5 exactly.

1. `fromPlan` copies warm-ups then work sets, `done = false`, new `LocalId`s, `startedAt = at`, `recorder = Off`. Time exercises get `holdSeconds` from `durationS` or 30, reps 1. Cardio targets become `CardioInterval`.
2. `free` is an empty exercise list.
3. `ToggleSet` on an open non-stopwatch set marks it done and applies `after`. A done set toggles back to open and does not touch rest or the stopwatch. A stopwatch set is unchanged.
4. `EditSet` updates an open set only.
5. `CompleteSet` sets reps, weight, and done, then applies `after`. A second call is a no-op.
6. `StartStopwatch` requires no running stopwatch, an open set, and `usesStopwatch`. It clears rest.
7. `CompleteStopwatch` writes elapsed seconds clamped to 1…36000, marks done, applies `after`. Elapsed is `round(at - startedAt)`.
8. `SkipRest` sets `RestState.Idle`.
9. `Finish` emits `ReadyToPost` or `FinishRefused` and does not clear the draft.
10. `Discard` emits `Discarded` and does not clear the value.
11. `MarkPosted` emits `DraftCleared`.
12. Default rest is 120 seconds when a work set's `restSeconds` is 0 and the set is not inside an open superset round. A stored 0 on a warm-up, or an explicit 0 that the after-set rule already resolved, stays idle.
13. `newWorkout` keeps done sets, splits warm-ups, uses 0 kg when weight is null, reps 1 for holds and cardio, skips empty exercises. Notes are the plan title when `planId` is set. Nothing done returns null.
14. `WatchFlow` matches `ios/Shared/WorkoutFlow.swift`: warm-ups first, then rounds. `AfterSet.Next` while a superset round still has an open member. Labels `A1`…`D`. A lone superset number is not a group.

## Edge cases

- Unchecking a set does not cancel a running rest. This matches iOS.
- Superset members do not rest between letters. They rest when the round closes, using the rest of the set that closed it.
- A cardio set rests like a normal set after `CompleteStopwatch`. It does not rest when the stopwatch starts.
- Finish with only warm-ups done still returns a body. Finish with nothing done is `FinishRefused`.
- `newWorkout` does not include open sets.

## What not to do

- Do not post HTTP, write Room, or start a notification in this change.
- Do not add an `Interval` rest state. Android has no old drafts.
- Do not delete the draft inside `reduce`. The store does that when it sees `Discarded` or `DraftCleared`.
- Do not generate a new `clientRequestId` on finish.

## Acceptance criteria

- [ ] Tests cover toggle, uncheck, superset round, stopwatch clamp at 36000, finish refusal, finish body, discard, and mark posted
- [ ] `snapshot` never returns more than 60 steps
- [ ] `./gradlew :core:model:check` is green

## Verification

```bash
cd android && ./gradlew :core:model:check --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 5. `ios/Shared/WorkoutFlow.swift`, `ios/Makarra/Features/Training/WorkoutDraft.swift`. ADR-020, ADR-021. PR https://github.com/henrysachs/makarra/pull/120.
