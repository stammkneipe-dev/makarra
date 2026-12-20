# Release screenshots

Use demo data for marketing images. Use the real paired apps for connectivity tests. A screenshot is not a sync or Health verification.

## Watch: repeat the working 1.1 capture

Prerequisites: Xcode with iOS/watchOS simulator runtimes, XcodeGen and Python 3. No extra Python packages. Run from the repository root.

The capture target uses the same `WorkoutRoot`, views, assets and `WatchWorkoutModel` as the app. Its entry point supplies demo snapshots and its generated configuration runs independently of the phone. It has no account credentials, network channel or Health recorder. It is never embedded in the release app; the production app's companion settings stay unchanged.

Run each stage separately. Build, boot and installation must finish before capture starts. Each subprocess is bounded to 120 seconds and its owned process group is cleaned up.

```sh
python3 ios/scripts/watch_screenshots.py prepare
python3 ios/scripts/watch_screenshots.py build
python3 ios/scripts/watch_screenshots.py create
python3 ios/scripts/watch_screenshots.py boot
python3 ios/scripts/watch_screenshots.py install
python3 ios/scripts/watch_screenshots.py capture --locale de-DE --screen set
```

Inspect the printed PNG. Confirm the exercise, values and action are visible. After the preview passes:

```sh
python3 ios/scripts/watch_screenshots.py capture --all-locales --approved-preview
python3 ios/scripts/watch_screenshots.py verify
python3 ios/scripts/watch_screenshots.py cleanup --remove-devices
```

The batch produces set/rest/done images for de-DE, en-US, es-ES and es-MX. Output, build products, manifests and command logs live in ignored `ios/.screenshots/watch`. Use `--work-dir PATH` before the command for another empty workspace. Captures use unique directories and preserve earlier images.

`create` selects the newest installed compatible runtimes and creates its own Ultra 3 and iPhone pair. Only the Watch boots for render-only images. Do not spend time booting the unused iPhone or its first data migration. Do not borrow another agent's simulator. Use `--watch-type IDENTIFIER` with `create` only when a different installed profile is needed. Image validation still requires 422×514.

## Check images before upload

- Watch images must be native 422×514 PNGs. Do not crop or upscale another Watch model's output.
- `verify` checks dimensions, CRCs, decoded non-black pixels, SHA-256 and expected localized UI text through macOS Vision. Loading screens or a clock alone cannot pass. Capture manifests identify the source fingerprint. Changed sources require a new build and installation on the selected Watch; stale builds/installations cannot capture. You still inspect layout and translation quality.
- The native UI may take a moment after process launch. The capture script waits one second. For a black frame, it waits one further second and captures the same running app once more. It never relaunches in a retry loop. Boot, installation and capture failures trigger owned-device shutdown; cleanup never deletes your images.
- Watch status-bar time overrides are unsupported. Do not fake a clock. Keep the batch short and inspect that clocks are consistent.
- Rest countdowns are live; a one-second difference is expected. Confirm the next exercise and skip action are readable.
- The done image must show the current Watch finish action, not the old “finish on iPhone” fallback. Demo snapshots include `workSetsDone`.
- Before replacing ASC assets, wait for every replacement to reach `COMPLETE`. Then delete only obsolete images from that version and reassert order 1/2/3. Read the relationship back.
- Keep signed upload URLs and review credentials out of logs. Capture tooling does not upload or submit. Release actions require Henry's approval.

## iPhone

### Navigation smoke test

From a clean checkout with mise, Xcode (iOS and watchOS runtimes) and XcodeGen, run
`mise run ios-ui`. This generates the project and taps through the real tabs, planning actions
and profile pages using offline Debug fixtures on a fresh dark iPhone SE (3rd generation).
It also checks an empty day at accessibility text size. The task deletes its simulator on exit
and fails on build errors, test failures or zero tests. Open the printed
`ios/build/navigation.*/Navigation.xcresult` in Xcode for test steps and screenshot attachments.

### Demo captures

Use the existing Debug-only `MAKARRA_DEMO=empty|live|signed-out` launch modes in `ios/Makarra/App/DemoLaunch.swift`. `MAKARRA_DEMO_REST` controls the live rest duration. These avoid network, keychain, Health and persistent draft writes; they use `NoWatch` and cannot prove connectivity.

Set AppleLanguages/AppleLocale before launch, choose the native iPhone screenshot size, and capture Light/Dark states separately. Demo/API exercise names are data, not UI strings; AppleLocale does not translate them. Check the fixture names for each locale. Reuse the UI controls and accessibility identifiers in `ios/MakarraUITests`. The Watch helper does not automate the iPhone editor. Do not put a real token on a login screenshot.

## Real Watch sync/Health checks

Read [watch-capture.md](../../ios/scripts/watch-capture.md). Keep this separate from image generation.

- Start both XCTest runners concurrently. Waiting for phone-ready before launching the Watch runner consumed the entire previous proof budget.
- Mark runner readiness before app launch. Complete build, installation and boot readiness first. Start the short tick/acknowledgement/discard deadline only after both app screens are ready.
- Health's initial “Prüfen” is `UIA.Health.WatchAuthSheet.ReviewButton`, below the fold.
- Its all-data toggle is the Switch inside `UIA.Health.WatchAuthSheet.SwitchCellALL_REQUESTED_DATA`, identifier `UIA.Health.WatchAuthSheet.SwitchOutlet`.
- “Weiter” is a Cell with identifier `UIA.Health.WatchAuthSheet.ConfigureCell.Button`, not an XCTest Button. Handle observed write/read pages and final confirmation. Assert the sheet closed.
- Keep UI waits at most 3 seconds, commands at most 120 seconds and at most two small diagnostic reproductions. Save direct Watch PNGs/hierarchies before failure markers, then cancel both workers after unsaved-workout cleanup.
- A failed automation selector does not establish a production sync defect. A render-only capture is never reported as a new paired-app pass.

## Verify tooling changes

```sh
PYTHONDONTWRITEBYTECODE=1 python3 ios/scripts/watch_screenshots_test.py -v
PYTHONDONTWRITEBYTECODE=1 python3 ios/scripts/watch_capture_test.py -v
mise run check
```

Also build the render-only target and the real Watch app after changing shared views. Record the exact commit, simulator model, native dimensions, locales, manifests and unverified behavior in the PR. Store screenshots go to `ios/fastlane/screenshots/<locale>/` (fastlane layout, committed, CC BY 4.0); generated projects, build products and credentials are never committed.
