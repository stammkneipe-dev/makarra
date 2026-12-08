# Android: home screen widgets

Labels: `area:android`, `phase:10`, `priority:low`

## Goal

A week widget and a weight widget that read a snapshot file and never see the API token.

## Prerequisites

- `20-stats.md`
- `19-bodyweight.md`

Follows ADR-020. No open question. Glance is allowed. Add `androidx.glance:glance-appwidget` to the version catalog at the latest stable, and add that row to `docs/android/dependencies.md` in this change.

## Files

- `android/app/src/main/kotlin/dev/stammkneipe/makarra/widget/WeekWidget.kt`
- `WeightWidget.kt`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/widget/WidgetSnapshotStore.kt`
- Manifest receiver entries

## Types and signatures

```kotlin
data class WidgetSnapshot(val strengthSessions: Int, val target: Int, val weightKg: Double?, val deltaKg: Double?)

class WidgetSnapshotStore(private val context: Context) {
    suspend fun write(snapshot: WidgetSnapshot)
    suspend fun read(): WidgetSnapshot?
}
```

The file lives in app files dir `widget-snapshot.json`. It is not in the token DataStore.

## Steps

1. After a successful stats or weight refresh, write the snapshot and update both widgets.
2. The widget process reads only that file. It does not construct `MakarraApi` or `TokenStore`.
3. Week widget shows `strengthSessions/target`. Weight widget shows kilograms and `deltaKg` when present.
4. Tap opens the app on Kraft or Tracking.

## Edge cases

- Missing file: widget shows "Makarra" and no numbers.
- A corrupt file: treat as missing. Do not throw out of the widget.

## What not to do

- Do not put the bearer token in the widget file or in a shared preference the widget can read.
- Do not call the network from the widget.
- Do not add a third widget.

## Acceptance criteria

- [ ] `WidgetSnapshotStore` round-trips
- [ ] The widget module or package has no import of `TokenStore` or `OkHttp`
- [ ] `./gradlew :app:assembleDebug :app:testDebugUnitTest` is green

## Verification

```bash
cd android && ./gradlew :app:assembleDebug :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` phase 10. `ios/Shared/WidgetSnapshot.swift`. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
