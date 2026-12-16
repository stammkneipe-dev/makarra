# Android — implementation contract

Status: plan and type stubs. No phone UI, no Wear UI, no backend change. Decisions: [ADR-020](../decisions/ADR-020-android-native.md), [ADR-021](../decisions/ADR-021-wear-os.md), [ADR-022](../decisions/ADR-022-health-connect.md), [ADR-023](../decisions/ADR-023-android-auth.md).

The Kotlin types in `android/core/model` are the names and signatures. Do not rename them. Behavior that is not in those files is specified here. If this file and the stubs disagree, this file wins and the stub is fixed in the same change.

## 1. Goal and non-goals

Makarra on Android is a native Kotlin app for the gym log that already exists on iPhone. It talks only to `/api/*` with an opaque bearer token. Wear OS logs the open set and heart rate. Health Connect receives a finished workout and can import rides, swims, and weigh-ins. Weeks, personal bests, progression, muscle volume, the bodyweight trend, and program advancement stay on the server (`src/domain`). The phone stores a draft and posts the session once.

Non-goals:

- Kotlin Multiplatform UI, Flutter, React Native, and a shared UI module with iOS.
- The watch calling `/api` or holding a token.
- Recomputing progression, weeks, personal bests, muscle volume, or the trend on the device.
- Steps, sleep, nutrition, routes, and location.
- Background or historical Health Connect reads.
- Share invitations (`/api/shares`). The iOS app does not implement them.
- Coach OAuth grants and the MCP consent screen. Tokens are created in the dashboard, opened in a Custom Tab.
- The Gold share font and video (ADR-018). Henry decided on 2026-12-06 that Android does not ship them. Phase 10 is the static stats card.
- Play Billing. Tiers still come from `GET /api/entitlement`.
- In-app language picker, alternate app icons, Siri-style shortcuts, and a Control Center tile. The system language selects `de`, `en`, or `es`.
- Replacing app sessions with short-lived Hydra JWT access tokens and refresh. That may happen later for iOS and Android together. `stk_` stays the long-lived key for agents and MCP. No work in this plan.
- Editing `mise.toml`. Editing `.github/**` except the one workflow Henry approved on 2026-12-06: a job that only runs `./gradlew check` ([#174](https://github.com/henrysachs/makarra/issues/174)). This pull request does not add that file.

## 2. Feature parity

| iOS                                                      | Where it lives today                                 | Android                                                                       | Phase |
| -------------------------------------------------------- | ---------------------------------------------------- | ----------------------------------------------------------------------------- | ----- |
| Browser login, handoff, token paste, 401 signs out       | `ios/Makarra/App/AppLogin.swift`, `LoginState.swift` | Custom Tab, same handoff, `stk_v1_` from the exchange, paste fallback         | 4     |
| Live strength workout, draft file, one POST at the end   | `WorkoutDraft.swift`, `TrainingModel.swift`          | Room draft, `WorkoutReducer`, one POST                                        | 5     |
| Reps and weight, bodyweight as 0 kg                      | `DraftSet`                                           | Same fields on `DraftSet`                                                     | 5     |
| Timed holds                                              | `hold`, stopwatch                                    | `holdSeconds`, `CompleteStopwatch`                                            | 5     |
| Cardio sets inside the workout                           | `CardioInterval`                                     | Same, stopwatch, not a separate session                                       | 5     |
| Warm-up ramp                                             | `WarmupRamp.swift`                                   | `WarmupRules`                                                                 | 5     |
| Supersets                                                | `ios/Shared/WorkoutFlow.swift`                       | `WatchFlow`                                                                   | 5     |
| Rest timer, end timestamp, skip                          | `RestTimer.swift`                                    | `RestState.Running`, notification, exact alarm                                | 5     |
| Plans, templates, routines                               | `ios/Makarra/Features/Planning`                      | Same endpoints, server still writes routine plans                             | 6     |
| Programs and runs, 409 `active_run`                      | `ios/Makarra/Features/Programs`                      | Same endpoints, `replace: true` only after the user confirms                  | 6     |
| Catalog, search, images, own exercises, machine settings | `ios/Makarra/Features/Exercises`                     | Same endpoints. Images: `https://images.makarra.stammkneipe.dev/{id}/{n}.jpg` | 5     |
| Week, progression, personal best, e1RM, muscles          | `KraftStatsModel.swift`                              | Fetch and render. Do not recompute                                            | 7     |
| Bike and swim forms, history, delete                     | `BikeTracker.swift`, `SwimTracker.swift`             | Same POST bodies                                                              | 7     |
| Bodyweight, 409 means PATCH                              | `WeightTracker.swift`                                | Same                                                                          | 7     |
| HealthKit import and export                              | `HealthSync.swift`                                   | Health Connect, phase 8                                                       | 8     |
| Watch sets, rest, heart rate                             | `ios/MakarraWatch`                                   | Data Layer and Health Services                                                | 9     |
| Widgets, week and weight                                 | `ios/MakarraWidgets`                                 | Glance widgets, snapshot only, no token                                       | 10    |
| Share card                                               | `ios/Makarra/Features/Share`                         | Static image. No Gold font or video                                           | 10    |
| Settings, export, delete account, reminder Sunday 18:00  | `SettingsView.swift`                                 | Same                                                                          | 7     |
| Codes and tier                                           | `CodeRedeemModel`, `EntitlementStore`                | Redeem and show the tier. Do not download the Gold pack                       | 7     |
| Live Activity                                            | `RestActivityController.swift`                       | Ongoing notification with a countdown chronometer                             | 5     |
| Share invitations, coach grants                          | Not in the iOS app                                   | Not in the Android app                                                        | —     |

`KnownElements` (`ios/Makarra/Models/KnownElements.swift`) drops unknown exercise and workout tags. The Android decoder does the same for list elements. One bad row does not fail the whole response. A missing `measure` means `Reps`.

## 3. Architecture

```mermaid
flowchart TB
  subgraph phone [Phone]
    UI[Compose screens]
    VM[ViewModels]
    FGS[Health foreground service]
  end
  subgraph modules [Gradle modules]
    Model[core:model]
    Net[core:network]
    Data[core:data]
    Health[core:health]
  end
  subgraph watch [Wear]
    WUI[Wear Compose]
    HS[ExerciseClient]
  end
  API["makarra.stammkneipe.dev /api"]
  Ory[Ory via Custom Tab]
  HC[(Health Connect)]
  UI --> VM
  VM --> Model
  VM --> Data
  Data --> Net
  Net --> API
  VM --> Health
  Health --> HC
  UI --> Ory
  FGS --> VM
  phone <-->|DataClient snapshot and outbox| watch
  WUI --> HS
```

The phone owns the draft and the POST. The watch is a remote control plus a heart-rate sensor. Health Connect is written only after the server has accepted the row.

## 4. Modules

| Module          | Kind            | Depends on                                                   | Job                                        |
| --------------- | --------------- | ------------------------------------------------------------ | ------------------------------------------ |
| `:core:model`   | JVM             | coroutines                                                   | Types, rules, ports. No Android, no OkHttp |
| `:core:network` | JVM             | model, OkHttp, serialization                                 | HTTP and the OpenAPI lock                  |
| `:core:data`    | Android library | model, Room, DataStore                                       | Draft, mirror, outbox, token file          |
| `:core:health`  | Android library | model, Health Connect                                        | `HealthSink` and `HealthSource`            |
| `:app`          | Application     | all of the above, Compose                                    | UI, graph, foreground service, login       |
| `:wear`         | Application     | model, Health Services, Wear Compose, Play services wearable | Watch UI. No network, no token             |

`applicationId` for `:app` and `:wear` is `dev.stammkneipe.makarra`. `compileSdk` is 37. `targetSdk` is 36. `minSdk` is 34. JDK toolchain 21. Versions live only in `android/gradle/libs.versions.toml`.

`:app` constructs `AppGraph` in one file: `TokenStore`, `MakarraApi`, repositories, `WorkoutReducer`, `HealthSink`. ViewModels take interfaces from `:core:model`. They do not import OkHttp, Room, or Health Connect classes.

## 5. Domain types and rules

Package `dev.stammkneipe.makarra.model`. Files:

| File          | Types                                                               |
| ------------- | ------------------------------------------------------------------- |
| `Ids.kt`      | `CalendarDate`, `LocalId`, `appRequestId`, `healthConnectRequestId` |
| `Enums.kt`    | Kinds, statuses, `HealthRecorder`, `Muscle`, `Tier`                 |
| `Exercise.kt` | `Exercise`, settings                                                |
| `Session.kt`  | `Session`, `NewStrengthSession`, `NewBikeSession`, `NewSwimSession` |
| `Planning.kt` | `Plan`, `Template`                                                  |
| `Programs.kt` | `Program`, `ProgramRun`, `ProgressionRule`                          |
| `Account.kt`  | Profile, bodyweight, tokens, errors, stats, progression             |
| `Draft.kt`    | `WorkoutDraft`, `WorkoutCommand`, `WorkoutEffect`, `WorkoutReducer` |
| `Watch.kt`    | `WatchSnapshot`, `WatchCommand`, `WatchFlow`                        |
| `Rules.kt`    | Calendar, sets, supersets, warm-ups, tiers, swim pace               |
| `Ports.kt`    | `MakarraApi`, stores, `HealthSink`, `HealthSource`, `ApiFailure`    |

JSON names are snake_case. Kotlin properties are camelCase. `@SerialName` is added in phase 2, not by renaming properties. Server timestamps stay `String`. `Instant` is only for the draft clock, the rest end, and heart-rate samples.

### Rules to implement

`CalendarRules` matches `src/domain/dates.ts`. Time zone `Europe/Berlin`. Invalid dates throw `IllegalArgumentException`. Weekday 1 is Monday.

`SetRules.checkLoggedSet` matches `src/domain/set-kind.ts`, including the English messages. A cardio set cannot be a warm-up. A bike exercise has no set kind.

`SupersetRules` matches `src/domain/supersets.ts`. `maxMembers` is 4. Messages stay English: `Only strength exercises form a superset.` and `A superset has at most 4 exercises.`

`WarmupRules.ramp` matches `ios/Makarra/Features/Training/WarmupRamp.swift`: bar 20 kg, step 2.5 kg, rest 60 s, fractions empty-bar/10, 0.5/5, 0.7/3, 0.85/1. Round half away from zero to 2.5 kg. Drop a step that is below the bar, not strictly above the previous step, or not strictly below the work weight. Null or work weight at most 20 kg returns an empty list. The setting defaults to off.

`TierRules.covers` matches `src/domain/tiers.ts`. Order is none, plus, premium, vip. `covers(tier, None)` is true.

`SwimRules.pace` matches `src/domain/swim.ts`: minutes per 100 m, `m:ss`, null when distance is null or not positive.

`WatchFlow` matches `ios/Shared/WorkoutFlow.swift`. Warm-ups first, then superset rounds. `AfterSet.Next` inside an open round, otherwise `AfterSet.Rest` with that set's `restSeconds`. A cardio set rests like any other set once the stopwatch has finished. Headings are `A1` … `D`. A lone superset number is not a group.

### `WorkoutReducer.reduce`

Pure. `at` is the only clock. Default rest is 120 seconds when a set's `restSeconds` is 0 and the set is a work set that is not in an open superset round. A stored `restSeconds` of 0 on a warm-up or an explicit 0 stays 0 and produces `RestState.Idle`.

| Command                                                    | Result                                                                                                                                                                                   |
| ---------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ToggleSet` on an open set that does not use the stopwatch | Mark done. Apply `WatchFlow.after`. Rest effect or `None` when the next superset member is open.                                                                                         |
| `ToggleSet` on a done set                                  | Mark not done. Do not change `rest` or `stopwatch`.                                                                                                                                      |
| `ToggleSet` on a stopwatch set                             | No change.                                                                                                                                                                               |
| `EditSet` on an open set                                   | Replace reps and weight. Ignore when the set is done.                                                                                                                                    |
| `CompleteSet`                                              | Set reps, weight, done. Then the same after-set rule as a toggle. A second complete of the same set is a no-op.                                                                          |
| `StartStopwatch`                                           | Only when no stopwatch is running, the set is open, and `usesStopwatch`. Clear rest. Effect `StopwatchStarted`.                                                                          |
| `CompleteStopwatch`                                        | Elapsed seconds are `round(at - startedAt)`, clamped to 1…36000. Write them into `holdSeconds` or `cardio.durationS`. Mark the set done. Apply after-set. No running stopwatch: no-op.   |
| `SkipRest`                                                 | `RestState.Idle`, effect `RestSkipped`.                                                                                                                                                  |
| `Finish`                                                   | `newWorkout` null means effect `FinishRefused` and the draft stays. Otherwise effect `ReadyToPost` and the draft stays until `MarkPosted`.                                               |
| `Discard`                                                  | Effect `Discarded`. The draft value is unchanged. The store deletes it.                                                                                                                  |
| `MarkPosted`                                               | Effect `DraftCleared`. The store deletes the draft. Only call this after a successful POST and, when `planId` is set, a successful plan-complete or a stored outbox entry for that plan. |

`newWorkout` keeps done sets only, splits warm-ups from work sets, uses 0 kg when weight is null, reps 1 for holds and cardio, and skips an exercise with nothing done. Notes are the plan title when `planId` is set, otherwise null. No done work and no done warm-up returns null.

`fromPlan` copies plan exercises in order, warm-ups then work sets, `done = false`, a new `LocalId` per set, `startedAt = at`, `recorder = Off` until the caller sets it. Time exercises become `holdSeconds` (the plan's `durationS`, or 30 when that is null) and reps 1. Cardio targets become `CardioInterval`. `free` is an empty exercise list and the given title.

`appRequestId()` is `app-` plus a UUID. Retries reuse the draft's id. Imports use `hc-` plus the Health Connect record id, lowercase.

## 6. API client

Handwritten. One `MakarraApi` implementation in `:core:network`. Base URL production `https://makarra.stammkneipe.dev`. Debug builds may set `http://10.0.2.2:8787` through a `buildConfigField` and a cleartext exception that exists only in the debug manifest.

Every `/api` call sends `Authorization: Bearer` and `Accept-Language` (`de`, `en`, `es`, `pt`, `uk` or `ar`). Exercise and program reads also send `locale` as that same code. `POST /auth/app/exchange` sends no bearer.

Decode `ErrorBody` on non-2xx. Map status and `error.code` onto `ApiFailure`. `401` is `Unauthorized`. `409` is `Conflict` and carries `details.id` and `details.reason` when present. `503` with `Retry-After` is `Unavailable`. `200` with header `X-Idempotent-Replay: true` sets `Idempotent.replayed`. Do not POST a second session when `replayed` is true.

Unknown enum values: drop that list element. Unknown `equipment` becomes null. Do not fail the document. A test feeds a list of two exercises, one with `kind: "future"`, and expects one exercise.

The contract test reads `openapi.json` at the repo root via a relative path from the module. It fails when any path that `MakarraApi` calls is missing, or when a required JSON property of `Session`, `Exercise`, `Plan`, `Template`, `Program`, `ProgramRun`, `Profile`, `Bodyweight`, or `ErrorBody` disappears. It does not start a server.

## 7. Offline and sync

Room is the mirror. The UI reads the mirror. A successful GET replaces that table. The open draft is not in those tables. It is one row, JSON, in `DraftStore`, written after every `reduce`.

The outbox stores finished work that has not been acknowledged: create session, patch plan to `done`, bodyweight create/update/delete, and the other `OutboxKind` values. Flush on launch, when connectivity returns, and after finish. A `401` stops the flush and signs out. A network failure keeps the row and increments `attempts`. A replayed `200` removes the row. There is no merge of two edited server rows. The server is the owner of committed data. The draft is the owner until `MarkPosted`.

Active workout notification: a foreground service of type `health` with `FOREGROUND_SERVICE_HEALTH`, only while a draft exists. The notification is ongoing, not dismissible, and uses `setUsesChronometer(true)` and `setChronometerCountDown(true)` with `setWhen(endsAt)` while a rest runs. Tapping it opens the workout. Finish and discard stop the service.

Rest-end sound: `AlarmManager.setExactAndAllowWhileIdle` with `SCHEDULE_EXACT_ALARM`. Not `USE_EXACT_ALARM`. If the service is still alive at `endsAt`, it plays the sound once and cancels the alarm. If the process was killed, the alarm's notification plays the sound. When `recorder` is `Watch`, the phone does not schedule that alarm. The watch vibrates. The phone gong plays only while the workout screen is resumed.

Process death does not lose sets. The draft is in Room. The rest end is an `Instant`, not a ticking counter.

## 8. Wear OS

ADR-021. Paths `/makarra/snapshot` and `/makarra/outbox`. The watch applies `playing` locally the way `WatchSnapshot.playing` does on iOS: show the tap immediately, correct it when `applied` contains the id.

`ExerciseClient` exercise type is strength training. No location permission. `foregroundServiceType="health"`. Ongoing activity with a static and an animated icon, both black and white vectors. Ambient mode does not redraw the heart rate. If Health Services ends the exercise (`AUTO_END_PERMISSION_LOST` or another app), keep the draft on the phone, clear the ongoing activity, and show a notification on the watch. The phone does not discard the draft because the sensor stopped.

The tile shows the ongoing workout when `WatchContext` is a workout, otherwise the latest week count from a snapshot the phone wrote to `/makarra/week`. Update the tile at most once a minute.

## 9. Health Connect

ADR-022. Permissions, and no others:

| Record           | Read | Write |
| ---------------- | ---- | ----- |
| Exercise session | yes  | yes   |
| Heart rate       | no   | yes   |
| Active calories  | no   | yes   |
| Distance         | yes  | yes   |
| Weight           | yes  | yes   |

The rationale activity is shown from the workout screen and from the bike, swim, and weight screens the first time that screen needs it, not at launch. Copy the intent filters from the current [Get started](https://developer.android.com/health-and-fitness/health-connect/get-started) page rather than from memory.

Import on resume of those screens. Skip own `dataOrigin`. Rides and swims become `NewBikeSession` and `NewSwimSession` with `healthConnectRequestId`. Weight uses the latest sample per Berlin day, 30 kg to 300 kg, and PATCH on `409` `measured_on_taken`. Advance the changes token only after the POST or PATCH succeeds.

Write strength from `startedAt` to the finish instant. Without `startedAt`, do not write a session. Bike and swim use the performed day as a window of `durationMin` ending at the post time when the form has no start instant. Weight uses noon Europe/Berlin on `measuredOn` as the sample time.

## 10. Auth

ADR-023, as Henry decided on 2026-12-06. The worker runs OIDC and PKCE. The app opens a Custom Tab on `/auth/oidc/ory/start?client=android`, catches `makarra://auth/finish?code=…`, and exchanges the code. The exchange returns an `stk_v1_` Talos key (`talosKeySchema` in `src/talos.ts`). The app sends that key as `Authorization: Bearer`. It does not send a Hydra access token. `src/bearer.ts` resolves `stk_v1_` through Talos.

`POST /auth/app/exchange` today always calls `mintApiToken()` and returns `ft_` (`src/routes/app-login.ts`). iOS keeps that. The Android exchange, in [#173](https://github.com/henrysachs/makarra/issues/173), issues the key with `issueTalosKey` (`src/talos.ts`) and returns that secret once. The app saves the handoff result only when it matches `talosKeySchema`. Paste still accepts a bearer `src/bearer.ts` accepts, `ft_` or `stk_v1_`, and rejects anything else before `save`.

Until #173 is deployed, production handoff does not exist for Android. Paste works. `exchangeHandoff` is tested with MockWebServer.

Sign-out clears the token, the draft, the mirror, and the outbox, then returns to the login screen. It does not revoke the token unless the user taps revoke on that row.

## 11. UI

Material 3, `dynamicColor` false. Map the tokens in `docs/ios/design-tokens.md`: `paper` is the background, `surface` is cards, `ink` is on-surface, `kraft` / `rad` / `wasser` / `stahl` are the four data colors, `danger` is error. Cards have a 1 dp hairline and no shadow. Numbers use a tabular, rounded family (`FontFamily.SansSerif` is acceptable if a rounded face is not bundled; do not download a font). Accent colors are not used for body text.

Four destinations: Kraft, Tracking, Verlauf, Einstellungen. Width from 840 dp uses a navigation rail and a list-detail split on Verlauf and the catalog. Below that, a navigation bar. Touch targets are at least 48 dp. Strings are `sp`. TalkBack labels on icon buttons. The rest countdown is a live region when it starts and when it hits zero.

Source language is German, in `values/strings.xml`. `values-en`, `values-es`, `values-pt`, `values-uk` and `values-ar` ship in the same change as any new key. The system language is used when it is `de`, `en`, `es`, `pt`, `uk` or `ar`. Otherwise German. That code is the `locale` query and `Accept-Language`. `res/xml/locales_config.xml` lists the same languages for the per-app language setting.

Do not copy the iOS layout one to one. Use Material lists, top app bars, and sheets. Keep the four data colors so a screenshot is recognizable.

## 12. Testing and verification

| Layer                                  | Command                                          | What it proves                                                |
| -------------------------------------- | ------------------------------------------------ | ------------------------------------------------------------- |
| Domain                                 | `./gradlew :core:model:check`                    | Dates, set-kind, supersets, warm-up, reducer, flow. No device |
| API                                    | `./gradlew :core:network:check`                  | MockWebServer and the OpenAPI lock                            |
| Room and token                         | `./gradlew :core:data:testDebugUnitTest`         | Robolectric, in-memory database, round-trip of a draft        |
| UI                                     | `./gradlew :app:pixel6Api36PlayDebugAndroidTest` | Managed device `pixel6Api36`, AOSP ATD, API 36                |
| Wear unit                              | `./gradlew :wear:testPlayDebugUnitTest`          | Protocol and reducer only. A paired watch is not in CI        |
| Everything that does not need a device | `./gradlew check`                                | ktlint, detekt, unit tests, lint                              |

`check` must not depend on an emulator. The managed-device task is the phase exit for UI work. If KVM is missing, say so and do not claim the UI was verified.

A suppression (`@Suppress`, detekt, ktlint, Android lint) is allowed only with a reason on the same line or the line above. `!!` is not allowed. `as` needs a `// SAFETY:` comment that says why the cast cannot fail. `runBlocking` is allowed only in the three `WearableListenerService` receive paths (their `onDataChanged` is not a coroutine and the work must finish before the process may die) and in tests; a guard test enforces it. `:core:model` sources must not contain the substrings `android.`, `androidx.`, or `okhttp3.`. A test or a Gradle task enforces that.

## 13. CI

Henry approved this on 2026-12-06 for one workflow only. It is [#174](https://github.com/henrysachs/makarra/issues/174). This pull request does not change `.github/**`.

The workflow runs on `ubuntu-latest`:

- `actions/setup-java` Temurin 21
- `cd android && ./gradlew check --stacktrace`
- It does not run `mise run check` and does not change the existing workflow.

Managed devices stay out of that job until a runner with KVM is confirmed. Local verification of UI is the managed-device command above.

## 14. Release

Henry confirmed this on 2026-12-06. He creates the Play listing and the upload key. Agents do not open Play Console or Google Cloud. Channels, signing, versioning, and the release workflow are in [release.md](release.md); note AGP 9 removed embedded wear apps, so the wear module ships as its own play-only bundle instead of an embedded `wearApp`.

- One listing, package `dev.stammkneipe.makarra` for phone and watch, Play App Signing. AGP 9 removed `wearApp` embedding (Play no longer supports embedded wear apps), so the wear module ships as its own play-only bundle under the same package and key. The upload key stays off CI and off agent machines.
- Tracks: internal, then closed, then production. No production upload is part of this plan.
- Data safety: fitness and health data, account email, not sold, not used for ads. The answers must match Health Connect and the account delete call.
- Health apps declaration: activity and fitness, plus nutrition and weight management for bodyweight. Explain each declared type. The privacy policy URL is `https://privacy.stammkneipe.dev/makarra/`, the same URL the rationale screen opens.
- Foreground service type `health` declared in the console.
- Target API: phone and watch target 36, which meets [the Play requirement](https://developer.android.com/google/play/requirements/target-sdk) of API 36 for phones and API 35 or higher for Wear OS as of 31 August 2026.

## 15. Risks

- The Data Layer drops messages when the package name or the signing key differs. Both modules must use `dev.stammkneipe.makarra` and the same upload key.
- A custom scheme can be registered by another app. The handoff code is single-use and expires in 60 seconds (`src/routes/app-login.ts`). That is the accepted risk from ADR-004.
- Health Services on a device might also insert an exercise. The phone write uses the same `clientRecordId` and a higher `clientRecordVersion`. Confirm on a watch image that Health Connect shows one session after finish.
- `SCHEDULE_EXACT_ALARM` can be revoked. The chronometer still counts. The sound may be late. The workout does not block on that permission.
- `detekt` 1.23.8 may not parse Kotlin 2.5. The static-analysis change replaces the version using the rule in `docs/android/dependencies.md`.

## 16. Decisions (2026-12-06)

Henry decided these. They are not open.

1. **API credential.** The worker performs OIDC and PKCE. The app receives an `stk_v1_` Talos key through the handoff and sends it as Bearer. Hydra JWTs are not sent to `/api`, because `src/bearer.ts` does not accept them. A later move of iOS and Android app sessions to short-lived Hydra access tokens with refresh is not part of this plan. `stk_` would remain the long-lived agent and MCP key.
2. **`minSdk` 34.** Confirmed. Health Connect is part of the OS from Android 14, so the app does not ship the separate Health Connect package.
3. **`client=android`.** Confirmed as its own backend pull request, [#173](https://github.com/henrysachs/makarra/issues/173). New migration, do not edit `migrations/0006_app_login.sql`, extend `loginClientSchema` and OpenAPI, and treat `android` like `ios` in `login-finish.ts`. The Android exchange returns the `stk_` key from decision 1. The iOS exchange keeps `mintApiToken()`.
4. **GitHub Actions.** Confirmed for one workflow that only runs `./gradlew check`, [#174](https://github.com/henrysachs/makarra/issues/174). Superseded by ADR-026: the approved `.github/**` edits are that check job, the `foss-reproducible` job in `android.yml`, and the tag-triggered `android-release.yml`.
5. **Play listing.** One listing, `applicationId` `dev.stammkneipe.makarra` for phone and watch, Play App Signing. AGP 9 removed `wearApp` embedding, so the wear module ships as its own play-only bundle (ADR-026), not embedded. The Data Layer requires the shared id and the same signing key. Henry creates the listing and the upload key.
6. **Gold share.** Out of Android for now. Phase 10 is the static stats card. The Gold font and video stay on iOS.

## 17. Phases

Each phase ends when its command prints `BUILD SUCCESSFUL` and the checklist box is ticked. `mise run check` stays green. Do not tick a box whose command was not run.

### Phase 1 — Domain

Exit: `./gradlew :core:model:check`.

Calendar, set-kind, supersets, warm-ups, tiers, swim pace, workout flow, reducer. ktlint and detekt are on, and `:core:model` rejects Android imports.

### Phase 2 — API

Exit: `./gradlew :core:network:check`.

Serialization with `@SerialName`, unknown-enum drop, `MakarraApi`, error mapping, idempotent replay header, OpenAPI lock.

### Phase 3 — Local store

Exit: `./gradlew :core:data:testDebugUnitTest`.

Room schema, draft JSON, outbox, mirror replace, encrypted token file. Robolectric. No UI.

### Phase 4 — Shell and login

Exit: `./gradlew :app:pixel6Api36PlayDebugAndroidTest` covers login paste against MockWebServer and an empty Kraft screen. `./gradlew :app:assemblePlayDebug` succeeds.

Theme, four destinations, German/English/Spanish strings, `AppGraph`, token store, Custom Tab client, 401.

### Phase 5 — Catalog and live workout

Exit: the managed-device test starts a free workout, completes a rep set, sees the rest notification, completes a hold with the stopwatch, and finishes. A second finish with the same `clientRequestId` is asserted as replay on MockWebServer. The draft is gone only after success.

### Phase 6 — Planning

Exit: a test creates a template, saves a plan, starts a program run, and handles `409` `active_run` by not sending `replace: true` until a confirmation flag is set.

### Phase 7 — Tracking, stats, settings

Exit: bike, swim, weight with `409` PATCH, stats screens render fixture JSON, account delete sends the email and clears the token. Reminder is a local notification for Sunday 18:00 Europe/Berlin when the week target is open.

### Phase 8 — Health Connect

Exit: JVM or Robolectric tests with a fake `HealthConnectClient` if the testing artifact is on the classpath. Otherwise unit-test the mapper and keep the instrumented test behind the managed device. Write uses `clientRecordId`. Import skips `dev.stammkneipe.makarra`. No background permission in the manifest.

### Phase 9 — Wear

Exit: `./gradlew :wear:testPlayDebugUnitTest` for the outbox and snapshot. A manual note in the pull request if no watch image was booted. The phone applies a command once. The watch module has no `OkHttp` dependency.

### Phase 10 — Widgets and share

Exit: the week widget reads a snapshot file and has no token API. The share card renders a bitmap from a finished session without the camera and without the Gold pack.

## 18. Checklist

Tick the box in the pull request that finishes the item. Order and dependencies are on the tracking issue [#175](https://github.com/henrysachs/makarra/issues/175).

### Phase 1

- [x] Static analysis and the pure-model check. [#145](https://github.com/henrysachs/makarra/issues/145)
- [x] Calendar, set-kind, supersets, warm-ups, tiers, swim pace. [#146](https://github.com/henrysachs/makarra/issues/146)
- [x] Workout flow, rest timer, draft reducer. [#147](https://github.com/henrysachs/makarra/issues/147)
- [x] GitHub Actions workflow, `./gradlew check` only. [#174](https://github.com/henrysachs/makarra/issues/174)

### Phase 2

- [x] Serialization and the OpenAPI lock. [#148](https://github.com/henrysachs/makarra/issues/148)
- [x] HTTP client. [#149](https://github.com/henrysachs/makarra/issues/149)

### Phase 3

- [x] Room draft and outbox. [#150](https://github.com/henrysachs/makarra/issues/150)
- [x] Sync repositories. [#151](https://github.com/henrysachs/makarra/issues/151)

### Phase 4

- [x] App shell, theme, navigation, strings. [#152](https://github.com/henrysachs/makarra/issues/152)
- [x] Login, token store, 401. [#153](https://github.com/henrysachs/makarra/issues/153)
- [x] `client=android` on the worker, separate pull request. [#173](https://github.com/henrysachs/makarra/issues/173)

### Phase 5

- [x] Exercise catalog. [#154](https://github.com/henrysachs/makarra/issues/154)
- [x] Live strength workout. [#155](https://github.com/henrysachs/makarra/issues/155)
- [x] Rest notification and foreground service. [#156](https://github.com/henrysachs/makarra/issues/156)
- [x] Stopwatch for holds and cardio sets. [#157](https://github.com/henrysachs/makarra/issues/157)
- [x] Supersets and warm-ups in the live workout. [#158](https://github.com/henrysachs/makarra/issues/158)
- [x] Finish and discard. [#159](https://github.com/henrysachs/makarra/issues/159)

### Phase 6

- [x] Plans, templates, routines. [#160](https://github.com/henrysachs/makarra/issues/160)
- [x] Programs and runs. [#161](https://github.com/henrysachs/makarra/issues/161)

### Phase 7

- [x] History, bike, swim. [#162](https://github.com/henrysachs/makarra/issues/162)
- [x] Bodyweight. [#163](https://github.com/henrysachs/makarra/issues/163)
- [x] Strength stats. [#164](https://github.com/henrysachs/makarra/issues/164)
- [x] Settings, export, account deletion, codes. [#165](https://github.com/henrysachs/makarra/issues/165)

### Phase 8

- [x] Health Connect write. [#166](https://github.com/henrysachs/makarra/issues/166)
- [x] Health Connect import. [#167](https://github.com/henrysachs/makarra/issues/167)

### Phase 9

- [x] Phone and watch data layer. [#168](https://github.com/henrysachs/makarra/issues/168)
- [x] Wear workout, heart rate, ongoing activity. [#169](https://github.com/henrysachs/makarra/issues/169)
- [x] Wear tile. [#170](https://github.com/henrysachs/makarra/issues/170)

### Phase 10

- [x] Home screen widgets. [#171](https://github.com/henrysachs/makarra/issues/171)
- [x] Static share card. [#172](https://github.com/henrysachs/makarra/issues/172)

## 19. Backend, separate pull request

Do not implement this in the Android app pull requests or in the plan pull request. Henry approved it on 2026-12-06 as [#173](https://github.com/henrysachs/makarra/issues/173).

| Change                                                                                                                                                                                                                                                                 | Why                                                           |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------- |
| `android` in `loginClientSchema`, the OpenAPI enum, and a new migration for the CHECK on `login_transactions.client`. Do not edit `migrations/0006_app_login.sql`. `src/routes/login-finish.ts` redirects `android` the same way as `ios`, to `makarra://auth/finish`. | Production handoff                                            |
| For `client=android` only, `POST /auth/app/exchange` returns an `stk_v1_` key from `issueTalosKey` (`src/talos.ts`). The `ios` branch keeps `mintApiToken()` (`src/routes/app-login.ts`).                                                                              | Decision 1. The exchange today returns `ft_` for every client |

Paste against production works before #173. The handoff does not. Health Connect ids fit in `client_request_id`. Stats stay on the server. No other backend change.

## 20. Platform sources

Checked December 2026.

- Play target API: [developer.android.com/google/play/requirements/target-sdk](https://developer.android.com/google/play/requirements/target-sdk) and [Play Console Help](https://support.google.com/googleplay/android-developer/answer/11926878).
- Compose BOM `2026.12.00` and `compileSdk` 37: [Compose setup](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler).
- AGP 9.4 and Gradle 9.6.0: [AGP 9.4 release notes](https://developer.android.com/build/releases/agp-9-4-0-release-notes) and [AGP/Gradle table](https://developer.android.com/build/releases/about-agp). Kotlin 2.5.0 supports that range: [Kotlin Gradle](https://kotlinlang.org/docs/gradle-configure-project.html).
- Health Connect permissions, 30-day read, background and history: [Get started](https://developer.android.com/health-and-fitness/health-connect/get-started), [Read data](https://developer.android.com/health-and-fitness/health-connect/read-data).
- Play Health declaration: [Publish your health app](https://developer.android.com/health-and-fitness/health-connect/publish), [declaration form](https://support.google.com/googleplay/android-developer/answer/14738291), [Health Content and Services](https://support.google.com/googleplay/android-developer/answer/16679511).
- Wear exercise, ongoing activity, quality: [ExerciseClient](https://developer.android.com/health-and-fitness/health-services/active-data), [Ongoing activity](https://developer.android.com/training/wearables/notifications/ongoing-activity), [Wear quality](https://developer.android.com/docs/quality-guidelines/wear-app-quality).
- Data Layer: [Overview](https://developer.android.com/training/wearables/data/overview), [Client types](https://developer.android.com/training/wearables/data/client-types).
- Exact alarms: [Schedule alarms](https://developer.android.com/develop/background-work/services/alarms).
