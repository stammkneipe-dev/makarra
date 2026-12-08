# Android: finish and discard a workout

Labels: `area:android`, `phase:5`, `priority:high`

## Goal

Finish posts one strength session. A retry uses the same `client_request_id`. Discard deletes the draft and posts nothing.

## Prerequisites

- `05-http-client.md`
- `07-sync.md`
- `11-live-workout.md`
- `12-rest.md`

Follows ADR-020. No open question.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/training/FinishWorkout.kt`
- Tests with MockWebServer or a fake `MakarraApi`

## Types and signatures

```kotlin
class FinishWorkout(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    private val api: MakarraApi,
    private val outbox: Outbox,
    private val clock: () -> Instant,
) {
    suspend fun finish(): FinishOutcome
    suspend fun discard()
}

sealed interface FinishOutcome {
    data object Posted : FinishOutcome
    data object NothingToPost : FinishOutcome
    data class Failed(val failure: ApiFailure) : FinishOutcome
}
```

## Steps

1. `finish` calls `reduce` with `Finish`. `FinishRefused` returns `NothingToPost` and keeps the draft.
2. `ReadyToPost` calls `api.createStrength`. On success, if `planId` is set, call `api.updatePlanStatus(planId, PlanStatus.Done, session.id)`. If that PATCH fails with `Network` or `Unavailable`, enqueue an outbox row of kind `PatchPlan` and still `MarkPosted`. The session is already stored. Do not POST it again.
3. `MarkPosted` then `drafts.save(null)` and stop `WorkoutService`.
4. `Idempotent.replayed == true` is success. Do not create a second session.
5. A failed POST leaves the draft, including `clientRequestId`, and returns `Failed`. The next finish reuses the id.
6. `discard` sends `Discard`, saves null, stops the service, and does not call the API.

## Edge cases

- Finish with only warm-ups still posts. The reducer returns a body.
- 401 during finish: do not delete the draft before the sign-out path clears storage. Return `Failed`. The auth layer clears storage on `Unauthorized`.
- PATCH plan 409: enqueue nothing and still clear the draft. The session exists. Surface the message once. Do not retry a 409 forever.

## What not to do

- Do not POST each set as it is checked.
- Do not generate a new request id on retry.
- Do not write Health Connect here. That is issue 22, called only after `Posted`.

## Acceptance criteria

- [ ] A failed POST leaves the draft and the same `clientRequestId`
- [ ] A replayed 200 clears the draft and does not call create again
- [ ] Discard makes `load()` null and the fake API saw no create
- [ ] Plan PATCH network failure enqueues `PatchPlan` and still clears the draft

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` sections 5 and 7. `ios/Makarra/Features/Training/TrainingModel.swift` `finish()`. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
