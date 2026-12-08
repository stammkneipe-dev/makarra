# Android: programs and program runs

Labels: `area:android`, `phase:6`, `priority:medium`

## Goal

List programs, start a run, and request the next plan. A second active run is not replaced until the user confirms.

## Prerequisites

- `16-plans.md`
- `05-http-client.md` (`startProgramRun`, `nextProgramPlan`, `currentProgramRun`)

Follows ADR-020. No open question.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/programs/ProgramListScreen.kt`
- `ProgramDetailScreen.kt`
- `ProgramStartViewModel.kt`

## Types and signatures

```kotlin
class ProgramStartViewModel(private val api: MakarraApi) : ViewModel() {
    suspend fun start(programId: String, weekdays: List<Int>, progressive: Boolean, replace: Boolean): StartOutcome
}

sealed interface StartOutcome {
    data class Started(val run: ProgramRun) : StartOutcome
    data class NeedsReplace(val activeRunId: String) : StartOutcome
    data class Failed(val failure: ApiFailure) : StartOutcome
}
```

`NewProgramRun.replace` is sent as JSON `replace`.

## Steps

1. List uses `api.programs(locale)`. Detail uses `api.program`.
2. Start sends `replace = false` and a new `appRequestId()`.
3. `ApiFailure.Conflict` with `details.reason == "active_run"` returns `NeedsReplace(details.id)`. The UI asks. Only the confirm button calls `start` again with `replace = true` and the same `clientRequestId` if the first call never reached the server, or a new id if the first call returned 409. A 409 means the server did not create a run, so reuse the same id.
4. Today's workout button calls `api.nextProgramPlan(runId)` and then `startPlan` with that plan.
5. Do not edit builtin program definitions. Hide save on `builtin == true`.

## Edge cases

- `currentProgramRun()` null shows the list, not an error.
- Weekdays must be 1…7, at least one. The server stores them. Do not invent a default beyond the user's chips.
- `next` null on the run means there is no plan to start. Disable the button.

## What not to do

- Do not port `src/domain/programs.ts` or progression math. The server advances weights when the plan is marked done.
- Do not send `replace: true` on the first attempt.

## Acceptance criteria

- [ ] First start sends `replace: false`
- [ ] 409 `active_run` does not call the API again until confirm
- [ ] Confirm sends `replace: true`
- [ ] Builtin programs have no save button

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` phase 6. `ios/Makarra/Features/Programs`. ADR-010, ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
