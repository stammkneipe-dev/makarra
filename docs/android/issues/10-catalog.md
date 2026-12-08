# Android: exercise catalog

Labels: `area:android`, `phase:5`, `priority:high`

## Goal

Show the exercise list, search, detail with images, own-exercise create, and machine settings.

## Prerequisites

- `08-shell.md`
- `07-sync.md`

Follows ADR-020. No open question.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/exercises/ExerciseListScreen.kt`
- `ExerciseDetailScreen.kt`, `OwnExerciseEditor.kt`, `MachineSettingsScreen.kt`
- ViewModels next to the screens
- `strings.xml` plus `values-en` and `values-es` for every new key

## Types and signatures

Use `Exercise`, `ExerciseSettings`, and `MakarraApi.exercises`, `exercise`, `exerciseSettings`, `putExerciseSettings`. Image URL is `Exercise.imageUrl(index)`.

```kotlin
class ExerciseListViewModel(
    private val mirror: MirrorRepository,
    private val api: MakarraApi,
) : ViewModel()
```

State is a `data class ExerciseListState(val query: String, val exercises: List<Exercise>, val refreshing: Boolean)`.

## Steps

1. Opening the list calls `refreshExercises` then reads the mirror. Pull to refresh calls it again.
2. Search filters `displayName` on the device, case-insensitive. Do not add a search endpoint.
3. Detail shows `displayInstructions` and images `0 until imageCount` with Coil. A missing image is an empty box, not a crash.
4. Own exercise: POST and PATCH through new methods on `MakarraApi` if they are missing. Add `createExercise` and `updateExercise` to the interface in `Ports.kt` in this change, matching `POST /api/exercises` and `PATCH /api/exercises/{id}`. A 409 `own_name` or `catalog_name` shows the server message and does not close the editor.
5. Machine settings: at most 5 rows. PUT replaces the list.

## Edge cases

- Archived exercises are hidden in the default list. The own-exercise screen can request them with a query the API already documents (`archived`). Add the flag to `MakarraApi.exercises` as a defaulted parameter `includeArchived: Boolean = false` if the current signature has no flag. Do not break existing callers.
- Unknown muscles are already dropped by the decoder. Do not filter them again by crashing on a missing enum.

## What not to do

- Do not hardcode English exercise names. Use `displayName`.
- Do not bundle the images.
- Do not add a new image host.

## Acceptance criteria

- [ ] A fixture list filters by query
- [ ] 409 on create keeps the form open
- [ ] Settings PUT sends at most 5 items. The sixth row is refused in the UI before the call
- [ ] New strings exist in de, en, and es

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 2 catalog row and section 11. `ios/Makarra/Features/Exercises`. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
