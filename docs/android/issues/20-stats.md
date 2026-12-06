# Android: strength stats

Labels: `area:android`, `phase:7`, `priority:medium`

## Goal

Render the week chart, progression, personal best, e1RM, and muscle volume from the API. Do not recompute them.

## Prerequisites

- `05-http-client.md`
- `08-shell.md`

Follows ADR-020. No open question.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/stats/KraftStatsScreen.kt`
- `KraftStatsViewModel.kt`

## Types and signatures

```kotlin
class KraftStatsViewModel(private val api: MakarraApi) : ViewModel() {
    suspend fun load()
}
```

`load` calls `weeks()`, `progression()`, and `muscleVolume(8)`. Choosing an exercise calls `history(id)` and `personalBest(id)`.

## Steps

1. Week chart uses `WeekStat.strengthSessions` and `metTarget`. Show `bikeSessions` and `swimSessions` as secondary counts. The target line is `WeeksResponse.target`.
2. Progression list uses `ExerciseProgress.exerciseDisplayName`, `lastBest`, and `suggestion`. Render `Progression.NoHistory`, `AddWeight`, `AddReps`, and `Repeat` as text. Do not invent a fifth kind.
3. Personal best shows `bestWeight`, `bestReps`, `bestEpley1Rm`, and `bestDuration` when non-null.
4. Muscle volume lists `MuscleSummary`. Unknown muscles are already dropped by the decoder.

## Edge cases

- Empty `weeks` is an empty chart.
- `lastE1rmKg` null hides the e1RM line.
- `history` for an unknown id is `NotFound`. Pop back to the list.

## What not to do

- Do not port `src/domain/weeks.ts`, `progression.ts`, `personal-best.ts`, `one-rep-max.ts`, or `muscle-volume.ts`.
- Do not count warm-ups in the UI. The server already excluded them.

## Acceptance criteria

- [ ] A fixture `WeeksResponse` renders `strengthSessions` and the target
- [ ] Each `Progression` variant has a test that the label is non-empty
- [ ] No function in `ui/stats` multiplies weight by reps

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 2 and section 5 ("do not recompute"). `ios/Makarra/Features/Training/KraftStatsModel.swift`. ADR-011, ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
