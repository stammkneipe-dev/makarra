# Android: Wear tile

Labels: `area:android`, `area:wear`, `phase:9`, `priority:medium`

## Goal

One tile. It shows the ongoing workout when there is one, otherwise the strength count for the week, and it meets Wear quality rule WO-V4.

## Prerequisites

- `25-wear-ui.md`
- `20-stats.md` so the phone has `WeeksResponse`

Follows ADR-021. No open question.

## Files

- `android/wear/src/main/kotlin/dev/stammkneipe/makarra/tile/MakarraTileService.kt`
- Phone writes `/makarra/week` with `strengthSessions` and `target` when stats refresh

## Types and signatures

```kotlin
class MakarraTileService : TileService()
```

## Steps

1. If the latest snapshot is `WatchContext.Workout`, the tile shows the title and "läuft" and the click opens the workout activity. Update at most once a minute.
2. Otherwise show `strengthSessions` / `target` from `/makarra/week`.
3. Do not put buttons for complete-set on the tile.
4. The ongoing activity from issue 25 stays the watch-face indicator. The tile only links to it.

## Edge cases

- Missing week data: show the app name and no number. Do not crash.
- Tile update faster than once a minute is a bug. Store the last update instant.

## What not to do

- Do not add a complication in this issue.
- Do not read Health Connect from the tile.
- Do not animate the tile every second.

## Acceptance criteria

- [ ] A workout snapshot produces a tile state whose click pending intent opens the workout
- [ ] An idle snapshot with week 2/3 shows those numbers
- [ ] Two updates inside one minute do not both request a tile update

## Verification

```bash
cd android && ./gradlew :wear:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 8. ADR-021. [Wear quality](https://developer.android.com/docs/quality-guidelines/wear-app-quality) WO-V4. PR https://github.com/henrysachs/makarra/pull/120.
