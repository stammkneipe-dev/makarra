# Android store screenshots

Use demo data for marketing images. Use the real app for connectivity tests. A screenshot is not a sync or Health verification. This mirrors `docs/ios/screenshots.md`; the capture target here is the debug-only `DemoActivity`, the iOS one is `MAKARRA_DEMO`.

## How the demo mode works

`DemoActivity` lives in `android/app/src/debug/` (source set `debug`), with fake state for eight scenes: `overview`, `live` (rest timer running), `adjust`, `stats`, `heatmap` (training calendar, milestones, progression), `builder` (body map), `plan`, `history`, `settings`. It renders the production composables (real `LiveWorkoutScreen` with its floating bar, `KraftStatsScreen`, `PlanListScreen`, `HistoryScreen`, `SettingsScreen`, `WeekChart`) with no-op actions, seeded fake data, no network, no account and no persistence. Because it is only in `src/debug`, release builds cannot contain it; `StoreScreenshotTest` (androidTest, debug variant only) launches it and captures the window.

Extras: `dev.stammkneipe.makarra.demo.SCENE` / `.DARK`. Instrumentation arguments: `scene`, `dark`, `out`.

The production seam is in `LiveWorkoutScreen.kt`: `LiveActions` is an interface, `ViewModelLiveActions` forwards to the ViewModel. The demo supplies a no-op implementation. Nothing else about app behaviour changes.

## Prerequisites

- JDK 21 (`mise where java@temurin-21` as `JAVA_HOME`), Android SDK (`ANDROID_HOME`, default `~/Library/Android/sdk`; `adb` is not on PATH — the script uses `$ANDROID_HOME/platform-tools/adb`).
- A running emulator (default serial `emulator-5580`, Medium Phone API 37, native 1080×2400). Check nobody else is using the emulator (`pgrep -fl emulator` / running instrumentation) before starting; never kill another agent's emulator.
- ImageMagick 7 (`magick`) for the compositor and verification; Tesseract for the OCR check when present. No Python packages — the script is stdlib only.

## Capture and compose

```sh
# from the repository root; --build assembles the debug APKs first
python3 android/scripts/store_screenshots.py all --build
```

Stages, run separately when debugging:

```sh
python3 android/scripts/store_screenshots.py capture   # 2 locales x light/dark x 8 scenes
python3 android/scripts/store_screenshots.py compose   # cards + featureGraphic + banner
```

`capture` installs the debug app and test APK, sets the app locale (`cmd locale set-app-locales`), runs `StoreScreenshotTest` per scene, pulls the PNGs to `android/build/store-screenshots/raw/{de-DE,en-US}/{light,dark}/` (ignored build output), and verifies each one: exactly 1080×2400, non-blank mean, and OCR containing the scene's expected localized string (e.g. `Heute` / `today`, `Statistik` / `Stats`). A failure stops the run; inspect the printed PNG before composing.

`compose` writes, from the light captures:

- `android/fastlane/metadata/android/{de-DE,en-US}/images/icon.png` (512², copied from `brand/makarra-icon-512.png`). [Generate launcher icons](../../brand/README.md) to refresh all Play locales.
- `.../images/featureGraphic.png` (1024×500, own design: icon, "Makarra", localized tagline)
- `.../images/phoneScreenshots/1..8.png` (1080×2400 store cards: headline band in brand paper/ink/kraft + screenshot in a simple phone frame)
- `docs/store/cards-{de,en}/*.jpg` (560 px wide, README row), `docs/store/plain-{de,en}/*.png` (540 px, the collapsible in the README), `docs/store/banner-{de,en}.png` (1024×500), `docs/store/icon.png`

Headlines and colors are defined in the script (`SCENES`, `PAPER`/`INK`/`KRAFT` from `MakarraTheme.kt`); keep them short natural phrases, no semicolons. Fastlane `phoneScreenshots/` uses the dark set (stores show one set); the README gets both light and `*-dark` cards and plain shots, switched with `<picture>`/`prefers-color-scheme`. The feature graphic and README banner stay light: the icon's paper tile blends into the paper ground and reads as a sticker block on dark (verified visually).

## Prove the demo mode stays out of release

```sh
./gradlew :app:assembleFossRelease   # in android/, JDK 21
python3 android/scripts/store_screenshots.py verify-release
```

Fails if `DemoActivity` appears in any release dex or the binary manifest.

## Before committing images

- Read every generated PNG yourself (banner, cards, featureGraphic). No placeholder or lorem text.
- `mise x pipx:reuse@6.3.0 -- reuse lint` must pass; all committed store images are CC BY 4.0 via `REUSE.toml` (`docs/store/**`, `android/fastlane/**/images/**`).
- The tooling uploads nothing. Store uploads and releases need Henry's approval.
