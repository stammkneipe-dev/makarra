# Android: app shell, theme, and navigation

Labels: `area:android`, `phase:4`, `priority:high`

## Goal

Create `:app` with Material 3, four destinations, and German, English, and Spanish strings. No workout logic yet.

## Prerequisites

- `07-sync.md` so `AppGraph` can construct repositories

Follows ADR-020. `minSdk` 34 is the recommendation in open question 2. This issue uses 34. Do not pick another.

## Files

- `android/settings.gradle.kts` — `include(":app")`
- `android/app/build.gradle.kts` — application, Compose BOM `2026.12.00`, Navigation `2.10.2`, `applicationId` `dev.stammkneipe.makarra`, `compileSdk` 37, `targetSdk` 36, `minSdk` 34
- `android/app/src/main/AndroidManifest.xml`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/MakarraApp.kt`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/AppGraph.kt`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/MakarraTheme.kt`
- `android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/MakarraNav.kt`
- `android/app/src/main/res/values/strings.xml` (German), `values-en`, `values-es`
- `android/app/src/androidTest/.../ShellTest.kt` — managed device later; this change adds one Compose test that the four labels exist

## Types and signatures

```kotlin
enum class AppDestination { Kraft, Tracking, History, Settings }

class AppGraph(val context: Context) {
    val tokenStore: TokenStore
    val api: MakarraApi
    val drafts: DraftStore
    val reducer: WorkoutReducer
}
```

`TokenStore` may be a throwing placeholder until issue 09, but the property type is `TokenStore`. Prefer implementing the encrypted store in issue 09 and using an in-memory fake here if 09 is not merged. If this issue lands first, `AppGraph.tokenStore` is `MemoryTokenStore` in the test and a `TODO` is not allowed. Ship `MemoryTokenStore` only in `src/test` and `src/androidTest`. The production graph needs a real store, so land issue 09's `KeystoreTokenStore` first or in this same PR if you do both. This issue's acceptance does not include encryption. Production `AppGraph` takes a `TokenStore` parameter so the activity can pass the keystore store once it exists. The default parameter for tests is not used in the activity.

## Steps

1. Theme maps `docs/ios/design-tokens.md`: background paper `#F4EFE6` / `#121212`, surface `#FBF8F2` / `#1C1C1C`, on-surface ink `#1F1B16` / `#EDEAE4`, primary kraft `#D9481C`, secondary rad `#4E7D1A`, tertiary stahl `#35698F`. Dark kraft is `#FF6A3D`. `dynamicColor` is false. Error is `#B3261E`.
2. Navigation bar under 840 dp width, navigation rail at and above 840 dp. Destinations: Kraft, Tracking, Verlauf, Einstellungen. Empty screens with the title only.
3. Strings for those four titles in de, en, es. German is the default `values/` folder.
4. Locale: if the system language is de, en, or es, use it. Otherwise German. Expose it as `AppGraph.locale: String`.
5. `AppGraph` is constructed in the Activity. No Hilt.
6. Debug `buildConfigField` `MAKARRA_BASE_URL` default `https://makarra.stammkneipe.dev`. A debug manifest may allow cleartext only when the field is the emulator host `http://10.0.2.2:8787`. Release has no cleartext.

## Edge cases

- Font scale 2.0 does not clip the four labels. Use `sp` and a scrollable bar if needed.
- TalkBack reads the destination labels. Icon-only buttons need a content description. This shell has text labels.

## What not to do

- Do not copy the iOS screen layout.
- Do not enable dynamic color.
- Do not add a language picker.
- Do not add Hilt.
- Do not edit `.github/**`.

## Acceptance criteria

- [ ] `./gradlew :app:assembleDebug` succeeds
- [ ] A Compose test shows the four German titles when the locale is `de`
- [ ] `dynamicColor` is false in `MakarraTheme`

## Verification

```bash
cd android && ./gradlew :app:assembleDebug :app:testDebugUnitTest --stacktrace
```

Expected: `BUILD SUCCESSFUL`. Instrumented coverage is `./gradlew :app:pixel6Api36DebugAndroidTest` once the managed device block from the plan section 12 is in the module. Add that device in this change. If KVM is missing, the unit test and assemble are the required result and the PR says the device test was not run.

## References

`docs/android/PLAN.md` sections 4, 11, and 12. `docs/ios/design-tokens.md`. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
