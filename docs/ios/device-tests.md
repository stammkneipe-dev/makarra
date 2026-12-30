# iOS device UI tests

Run Makarra's existing XCUITests on the dedicated physical **test iPhone 14 Pro**
(`00008120-001829C93E42201E`, iOS 27.0) without touching Henry's real app or data.

## Isolation

The device-test build uses its own app target, scheme, and Xcode configuration:

|                   | Real app                                             | Device test host                                      |
| ----------------- | ---------------------------------------------------- | ----------------------------------------------------- |
| Scheme            | `Makarra` / `MakarraUITests`                         | `MakarraDeviceUITests`                                |
| Configuration     | Debug / Release / TestFlight                         | `DeviceTest` only                                     |
| App bundle id     | `dev.stammkneipe.makarra`                            | `dev.stammkneipe.makarra.uitest-host`                 |
| Display name      | Makarra                                              | Makarra Test                                          |
| UI test bundle id | `dev.stammkneipe.makarra.uitests`                    | `dev.stammkneipe.makarra.uitest-host.uitests`         |
| Entitlements      | HealthKit, App Group `group.dev.stammkneipe.makarra` | empty: no HealthKit, no App Group, no iCloud, no push |
| Extensions        | MakarraWidgets, MakarraWatch embedded                | none embedded                                         |

`MakarraDeviceTest` compiles the same app sources with `MAKARRA_DEVICE_TEST_HOST` and
`DEBUG`. That flag forces `DemoLaunch.current` to a demo fixture even when
`MAKARRA_DEMO` is missing, skips WatchConnectivity activation, and skips
`WidgetSync` (so no widget snapshot, reminder scheduling, or notification prompt).
All UI tests set `MAKARRA_DEMO` and use the in-memory demo vault, demo API
transport, `DemoHealthStore`, and `NoWorkoutSession`; there is no real sign-in,
no keychain token, and no HealthKit read or write. In addition, the device-test
build compiles `SystemHealthStore` as a stub that reports available (so the
settings Health section renders) but denies/no-ops every access, and makes
`WidgetSync` and `SystemWeeklyReminder` no-ops, so screens and App Intents that
construct `HealthSync` themselves still cannot reach HealthKit or the notification
center. The three `TokenEntryTests` pasteboard-seeding tests skip on physical
devices with `XCTSkip` because `UIPasteboard` seeding works only in the simulator.
The test host's Info.plist has no custom URL scheme, background-refresh task id,
or Live Activities. A separate
bundle id also gives it a separate app container and keychain access group, so it
can sit next to the real Makarra app without replacing or uninstalling it.

Signing is automatic with team `NFA76YYT27` and `Apple Development`. Release,
TestFlight, and App Store configuration and schemes are unchanged.

## One-time setup for Henry

1. On the test iPhone, open **Settings → Privacy & Security → Developer Mode**,
   turn it on, and restart when asked. The script verifies
   `developerModeStatus=enabled` through `xcrun devicectl`.
2. Connect the iPhone, trust this Mac on the phone, and confirm it is paired and
   visible to `xcrun devicectl list devices`.
3. Keep the existing real `dev.stammkneipe.makarra` app installed. The test run
   installs and launches only `Makarra Test`.
4. On the first launch, iOS may block the development-signed app until the
   developer profile is trusted: open **Settings → General → VPN & Device
   Management**, select Henry's development certificate under Developer App,
   and tap **Trust**. If the app stayed on the home screen, launch it once from
   the device or rerun the test.
5. If automatic signing has no profile for `dev.stammkneipe.makarra.uitest-host`
   yet, pass `--allow-provisioning-updates` (or set
   `MAKARRA_DEVICE_ALLOW_PROVISIONING_UPDATES=1`). Xcode may ask for the Apple
   account to be signed in.

## Run

Reserve the phone first. Check the exact allowlisted UDID with `xcrun devicectl list devices`.
Unlock the test phone and enable UI Automation in Developer settings. If another agent
owns it, record the blocker. Keep the simulator gate separate.

From the repository root:

```bash
mise run ios-device-uitests -- --udid 00008120-001829C93E42201E
```

Run a subset with `--only-testing` (repeatable; the same syntax as Xcode):

```bash
mise run ios-device-uitests -- --udid 00008120-001829C93E42201E \
  --only-testing MakarraDeviceUITests/NavigationUITests \
  --only-testing MakarraDeviceUITests/FirstRunUITests/testReopensFromSettings
```

Or call the script directly:

```bash
ios/scripts/device_uitests.sh --udid 00008120-001829C93E42201E \
  -only-testing:MakarraDeviceUITests/PlatesUITests
```

The script requires an explicit `--udid`; it never picks a connected device. The
UDID must match `ios/scripts/device_udids.allowlist` (default: only the test
iPhone above) or `MAKARRA_DEVICE_ALLOWED_UDIDS` (whitespace/comma separated
extras). `MAKARRA_DEVICE_UDID_ALLOWLIST` can point to a different allowlist
file. Anything else fails closed before `devicectl` or `xcodebuild` runs. Never
add Oscar (`00008160-001654A40AA8000A`) or the iPhone 17e to the allowlist.

Before building, the script checks with `xcrun devicectl` that the device is
known, paired, and has Developer Mode enabled, then runs:

```
xcodebuild test -project Makarra.xcodeproj -scheme MakarraDeviceUITests \
  -configuration DeviceTest -destination id=<UDID> ...
```

Artifacts stay inside the worktree and are gitignored:

```
ios/build/ios-device/DerivedData/               # incremental DeviceTest build
ios/build/ios-device/<timestamp>/MakarraDeviceUITests.log
ios/build/ios-device/<timestamp>/MakarraDeviceUITests.xcresult
ios/build/ios-device/<timestamp>/attachments/   # failure attachments on failure
```

Device runs share a worktree lock with simulator tests. A second lock protects the same
UDID across worktrees using the same temporary directory. See [timeouts and logs](local-tests.md).
If automation times out before a test starts, check the phone and Developer settings
before retrying. An interrupted run can leave an incomplete result bundle.

Failure attachments are exported with
`xcrun xcresulttool export attachments --only-failures`. The script exits non-zero if
`xcodebuild` fails, the result is not `Passed`, or the result bundle is missing.
Delete old `ios/build/ios-device/<timestamp>` directories when disk space is tight.
