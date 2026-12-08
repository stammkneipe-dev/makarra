# Android: history, bike, and swim

Labels: `area:android`, `phase:7`, `priority:medium`

## Goal

Show session history and log a bike ride or a swim as one POST.

## Prerequisites

- `05-http-client.md`
- `08-shell.md`
- `15-finish.md` is not required. These forms do not use the strength draft.

Follows ADR-020 and ADR-017 for the swim fields. No open question.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/tracking/HistoryScreen.kt`
- `BikeSheet.kt`, `SwimSheet.kt`
- ViewModels

## Types and signatures

```kotlin
class BikeViewModel(private val api: MakarraApi) : ViewModel() {
    suspend fun save(body: NewBikeSession): SaveOutcome
}

class SwimViewModel(private val api: MakarraApi) : ViewModel() {
    suspend fun save(body: NewSwimSession): SaveOutcome
}
```

`SaveOutcome` is `Saved` or `Failed(ApiFailure)`. The sheet creates `clientRequestId` once when it opens, via `appRequestId()`, and reuses it on retry.

## Steps

1. History calls `sessions(type = null, includeSwim = true, limit = 50, before = null)`. Filter chips set `type` to strength, bike, or swim. Swim requests pass `includeSwim = true` always.
2. Delete calls `deleteSession`.
3. Bike fields: date, minutes 1…600, optional km, optional kcal, notes. Duration is required.
4. Swim fields: date, minutes, optional meters, pool 25, 50, or null for open water, optional kcal, notes.
5. Success refreshes the mirror. Replay is success and closes the sheet.

## Edge cases

- Minutes outside 1…600 never call the API.
- Swim pool length is 25, 50, or null. Do not send 0.
- A strength row opens a read-only detail. Editing past strength sessions is out of this issue.

## What not to do

- Do not import Health Connect here. Issue 23 does that.
- Do not turn a bike into a strength session.
- Do not generate a new request id when the user taps save again after a network error.

## Acceptance criteria

- [ ] Bike retry uses the same `clientRequestId`
- [ ] History with the swim chip calls `includeSwim = true`
- [ ] Invalid minutes do not hit the API

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 2. `ios/Makarra/Features/Tracking/BikeTracker.swift`, `SwimTracker.swift`. ADR-005, ADR-017, ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
