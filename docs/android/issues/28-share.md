# Android: static workout share card

Labels: `area:android`, `phase:10`, `priority:low`

## Goal

Render a bitmap of a finished strength session and share it. No camera. No Gold font.

## Prerequisites

- `15-finish.md`
- `20-stats.md`

Follows ADR-020 and open question 6. The recommendation is no Gold. This issue does not build Gold. Do not add it "while you are here".

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/share/ShareCard.kt`
- `ShareBitmap.kt`

## Types and signatures

```kotlin
fun shareBitmap(session: StrengthSession, week: WeekStat?): ImageBitmap
```

## Steps

1. After `FinishOutcome.Posted`, offer "Teilen". The card shows the title, the date, the exercise names, and the week count when `week` is non-null.
2. Use the theme colors from `MakarraTheme`. Background paper, kraft for the strength count.
3. Share with `Intent.ACTION_SEND` as `image/png`. The file is in cache and can be deleted when the sheet closes.
4. Verlauf can open the same card for a strength session. Bike and swim do not show the action.

## Edge cases

- A session with no exercises renders the title and date only.
- `week` null omits the ring. It does not draw 0/0.

## What not to do

- Do not request the camera.
- Do not call `GET /api/entitlement/assets/gold`.
- Do not upload the image.
- Do not add a video encoder.

## Acceptance criteria

- [ ] `shareBitmap` returns a bitmap wider than 0 for a one-exercise session
- [ ] No Gold asset URL in the new files
- [ ] `./gradlew :app:testDebugUnitTest` is green

## Verification

```bash
cd android && ./gradlew :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` section 16 question 6 and phase 10. ADR-007 is the iOS share. ADR-018 is Gold, which this issue does not implement. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
