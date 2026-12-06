# Android: live strength workout

Labels: `area:android`, `phase:5`, `priority:high`

## Goal

Start a free workout or a workout from a plan, check off a rep set, and keep the draft across process death.

## Prerequisites

- `03-reducer.md`
- `06-room.md`
- `08-shell.md`
- `10-catalog.md` for picking an exercise

Follows ADR-020. No open question. Recorder stays `Off` until the Wear and Health issues set it.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/training/LiveWorkoutScreen.kt`
- `LiveWorkoutViewModel.kt`
- Unit tests with a fake `DraftStore` and `DefaultWorkoutReducer`

## Types and signatures

```kotlin
class LiveWorkoutViewModel(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    private val clock: () -> Instant,
) : ViewModel() {
    val state: StateFlow<WorkoutDraft?>
    fun startFree(title: String, today: CalendarDate)
    fun startPlan(plan: Plan, today: CalendarDate)
    fun toggle(exerciseId: LocalId, setId: LocalId)
    fun edit(exerciseId: LocalId, setId: LocalId, reps: Int, weightKg: Double?)
    fun addExercise(exercise: Exercise)
}
```

`addExercise` appends a `DraftExercise` with one open set: reps 8, weight null, rest 120, or a hold starter of 30 seconds when `measure` is `Time`, or a cardio starter of 300 seconds when `kind` is `Cardio`. This edit is a new command only if you add it to `WorkoutCommand`. Prefer a method on `WorkoutReducer`:

```kotlin
fun addExercise(draft: WorkoutDraft, exercise: Exercise): WorkoutDraft
```

Add that method to the interface in `Draft.kt` and implement it in `DefaultWorkoutReducer`. One open set as above. New `LocalId`s.

## Steps

1. Kraft screen shows "Training starten" when `drafts.load()` is null, and the live screen when a draft exists.
2. `startFree` uses `appRequestId()`, `reducer.free`, then `save`.
3. `startPlan` uses `reducer.fromPlan`.
4. Every toggle and edit calls `reduce` then `save`.
5. Rep row: reps, weight in 2.5 kg steps, a 48 dp done button. Bodyweight shows "Körper" when weight is null.
6. Process death: the test saves, creates a new ViewModel with the same store, and sees the draft.

## Edge cases

- Starting a second workout while one exists is refused. The button is hidden.
- `addExercise` on a bike exercise is refused. Bike is not a set inside a strength draft.
- Weight field rejects a negative number and keeps the previous value.

## What not to do

- Do not POST in this issue. Finish is issue 15.
- Do not start the foreground service here. That is issue 12.
- Do not implement the stopwatch UI here. A time or cardio set can be added but its start button is issue 13. Show the row without a done toggle when `usesStopwatch` is true.

## Acceptance criteria

- [ ] Free start persists a draft with a fresh `app-` id
- [ ] Toggle marks the set done and saves
- [ ] A new ViewModel reloads that draft
- [ ] Bike exercises cannot be added

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest :core:model:check --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` sections 5 and 7. `ios/Makarra/Features/Training/LiveTrainingView.swift`. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
