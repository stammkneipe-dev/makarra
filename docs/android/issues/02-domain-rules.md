# Android: calendar, set-kind, supersets, warm-ups, tiers, swim pace

Labels: `area:android`, `phase:1`, `priority:high`

## Goal

Implement the pure rules behind the interfaces in `Rules.kt`.

## Prerequisites

- `01-static-analysis.md` (ktlint and detekt must already fail the build)

Follows ADR-020. No open question.

## Files

Create `android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/DefaultRules.kt` with one object per interface.

Create `android/core/model/src/test/kotlin/dev/stammkneipe/makarra/model/RulesTest.kt`.

Do not rename the interfaces in `Rules.kt`.

## Types and signatures

```kotlin
interface CalendarRules {
    fun parseCalendarDate(iso: String): CalendarDate
    fun berlinToday(now: Instant): CalendarDate
    fun isoWeekStart(date: CalendarDate): CalendarDate
    fun isoWeekEnd(date: CalendarDate): CalendarDate
    fun isoWeekday(date: CalendarDate): Int
    fun addDays(date: CalendarDate, days: Int): CalendarDate
}

interface SetRules {
    fun setKindOf(kind: ExerciseKind, measure: ExerciseMeasure): SetKind?
    fun checkLoggedSet(kind: SetKind, input: SetInput, warmup: Boolean): Checked<LoggedSet>
}

interface SupersetRules {
    val maxMembers: Int
    fun runs(entries: List<SupersetEntry>): List<List<Int>>
    fun issue(entries: List<SupersetEntry>): SetIssue?
}

interface WarmupRules {
    val barKg: Double
    val stepKg: Double
    val restSeconds: Int
    fun ramp(workingKg: Double?): List<WarmupStep>
}

interface TierRules {
    fun covers(tier: Tier, required: Tier): Boolean
}

interface SwimRules {
    fun pace(durationMin: Int, distanceM: Int?): String?
}
```

## Steps

1. Port `src/domain/dates.ts` into `CalendarRules`. Zone `Europe/Berlin`. Invalid dates throw `IllegalArgumentException`. Weekday 1 is Monday.
2. Port `src/domain/set-kind.ts` into `SetRules`. Keep the English messages, including `A cardio set cannot be a warm-up.` `setKindOf` returns null for `ExerciseKind.Bike`.
3. Port `src/domain/supersets.ts`. `maxMembers` is 4. Messages: `Only strength exercises form a superset.` and `A superset has at most 4 exercises.`
4. Port `ios/Makarra/Features/Training/WarmupRamp.swift`. Bar 20 kg, step 2.5, rest 60. Fractions: bar/10, 0.5/5, 0.7/3, 0.85/1. Round half away from zero to 2.5 kg. Drop a step below the bar, not strictly above the previous, or not strictly below the work weight. Null or weight at most 20 returns empty.
5. Port `src/domain/tiers.ts`. `covers(tier, Tier.None)` is true. Order: none, plus, premium, vip.
6. Port `src/domain/swim.ts`. `pace(30, 1500)` is `2:00`. Null distance or distance below 1 returns null.

## Edge cases

- `2026-13-01` and `2026-02-31` throw.
- A superset run of one is not a run. Two equal numbers that are not adjacent are not one run.
- A cardio entry with a superset number is an issue even when the run is short.
- Warm-up steps must climb and must never equal the work weight. The iOS test vector is 100 kg → 20×10, 50×5, 70×3, 85×1.

## What not to do

- Do not recompute progression, weeks, or personal bests.
- Do not translate the English validation messages.
- Do not add Android imports.
- Do not change `SetInput` or `Checked`.

## Acceptance criteria

- [ ] Each object implements the interface above
- [ ] Tests cover the cases in "Edge cases" and the 100 kg ramp
- [ ] `./gradlew :core:model:check` is green

## Verification

```bash
cd android && ./gradlew :core:model:check --stacktrace
```

Expected: `BUILD SUCCESSFUL` and the new tests pass.

## References

`docs/android/PLAN.md` section 5. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
