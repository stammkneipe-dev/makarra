# Android: bodyweight

Labels: `area:android`, `phase:7`, `priority:medium`

## Goal

Log bodyweight, show the trend from the server, and turn a same-day 409 into a PATCH.

## Prerequisites

- `05-http-client.md`
- `08-shell.md`

Follows ADR-020. No open question. Do not compute the slope on the device.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/tracking/WeightScreen.kt`
- `WeightViewModel.kt`

## Types and signatures

```kotlin
class WeightViewModel(private val api: MakarraApi) : ViewModel() {
    suspend fun load()
    suspend fun save(body: NewBodyweight): WeightOutcome
    suspend fun delete(id: String)
}

sealed interface WeightOutcome {
    data object Saved : WeightOutcome
    data class Failed(val failure: ApiFailure) : WeightOutcome
}
```

## Steps

1. `load` calls `trend(26)` and `bodyweight()`. Render `slopeKgPerWeek` and `windowDeltaKg` as the server sent them. No extra rounding beyond one decimal in the UI.
2. `save` calls `createBodyweight`. On `Conflict` with `details.reason == "measured_on_taken"` and a non-null `details.id`, call `updateBodyweight(id, body)` once. If that PATCH fails, return `Failed`. Do not loop.
3. Weight must be between 30 and 300 kg. Reject outside that range before the call.
4. Delete calls `deleteBodyweight` and reloads.

## Edge cases

- Conflict without an id: return `Failed`. Do not create a second row.
- Trend `latest` null is an empty chart, not a crash.
- Notes null are omitted or sent as JSON null. Match the API. `NewBodyweight.notes` is `String?`.

## What not to do

- Do not recompute `slope_kg_per_week`.
- Do not import Health Connect weights here. Issue 23.

## Acceptance criteria

- [ ] 409 `measured_on_taken` with an id results in exactly one PATCH
- [ ] 29 kg and 301 kg do not call the API
- [ ] The chart uses `TrendResponse.points`

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 2. `src/domain/trend.ts` is server-side. `ios/Makarra/Features/Tracking/WeightTracker.swift`. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
