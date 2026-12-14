# Android — release channels

Three channels ship from the same source. The phone app (`:app`) has two product flavors on the `distribution` dimension; the wear module (`:wear`) exists only for the play channel.

| Channel          | Artifact                                                        | Google Play Services?  | Watch companion?  |
| ---------------- | --------------------------------------------------------------- | ---------------------- | ----------------- |
| Google Play      | `play` AAB (later; no account yet) + `play` APK for sideloading | yes (Wear Data Layer)  | yes, separate AAB |
| F-Droid          | `foss` APK, built from source by F-Droid                        | no                     | no                |
| GitHub/Obtainium | `foss` and `play` APKs on the GitHub Release                    | only in the `play` APK | only in `play`    |

## Flavors and the foss guarantee

- `play`: `src/play` carries `PlayWearTransport` (Play Services Data Layer) and the three `WearableListenerService`s; `playImplementation(libs.play.services.wearable)`; the play manifest overlay (`src/play/AndroidManifest.xml`) declares the Data Layer services.
- `foss`: `src/foss` carries `defaultWatchTransport` returning `PhoneWatchLink.NoOpTransport`. Shared code only sees the `PhoneWatchLink.Transport` interface and `WatchTransportException`; no `com.google.android.gms` type appears in `src/main`. A watch simply never receives a snapshot — every phone feature works as before.
- `:app:verifyFossNoGms` fails `check` when `fossDebugRuntimeClasspath` or `fossReleaseRuntimeClasspath` resolves any `com.google.android.gms`, `com.google.firebase`, or `play-services-*` component. Adding a proprietary dependency to the shared or `foss` configuration breaks the build, not just this document.
- `:wear` has only the `play` flavor: its Data Layer and Health Services code needs Play Services, so there is no foss wear variant and the `foss` phone build embeds no wear APK. AGP 9 removed `wearApp` embedding entirely (Play no longer supports embedded wear apps), so the wear module ships as its own bundle (see Play TODO).
- Health Connect (`androidx.health.connect:connect-client`, 1.1.0) is Apache-2.0 (verified in its published POM) and AndroidX code talks to the Health Connect service that ships inside Android 14+ (`minSdk` is 34), so it needs no Google Play Services and is fine for F-Droid.

## Versioning

One deterministic version for phone and wear: two literals in `android/build.gradle.kts` (`makarraVersionName`, `makarraVersionCode`), bumped together in the release commit. No timestamps, no git queries, no properties — same inputs, same version, so release builds stay reproducible. F-Droid's checkupdates parses exactly those literal lines at tagged revisions (see the recipe's `UpdateCheckData`), and the root build fails if the code does not match the name.

- `versionCode = major*10000 + minor*100 + patch` (`0.1.0` → `100`, `0.2.1` → `201`). Minor and patch must stay below 100.
- The tag must name the literal: `android-v0.1.0` for `0.1.0`. The release workflow fails on a mismatch.
- A `-suffix` name (`0.2.0-rc1`) is pre-release only: the suffix does not change the code, so never upload both an rc and its final to a store (Play rejects the duplicate versionCode).

## Signing

Release signing comes from the environment only. Never commit a keystore or a password.

| Variable                    | Meaning                     |
| --------------------------- | --------------------------- |
| `MAKARRA_KEYSTORE_PATH`     | path to the upload keystore |
| `MAKARRA_KEYSTORE_PASSWORD` | keystore password           |
| `MAKARRA_KEY_ALIAS`         | key alias                   |
| `MAKARRA_KEY_PASSWORD`      | key password                |

- All four set → release builds are signed (phone and wear with the same key; the Data Layer requires it).
- None set → release builds are unsigned (`app-…-release-unsigned.apk`).
- Some set → Gradle configuration fails, so a half-set CI secret cannot ship silently.

Create the real upload key once, locally, and keep it out of the repo (password manager/backup):

```bash
keytool -genkeypair -keystore makarra-upload.keystore -alias makarra \
  -keyalg RSA -keysize 2048 -validity 10000
```

Use the same password for keystore and key, or add `-storetype JKS`: with the default PKCS12 store, `keytool` silently ignores a distinct key password, and signing then fails with a padding error.

For CI, store the keystore base64-encoded as the `MAKARRA_KEYSTORE_BASE64` repository secret, plus the other three as plain secrets. The release workflow decodes it into `$RUNNER_TEMP` and exports the four variables above.

Release builds run R8 with resource shrinking (`proguard-android-optimize.txt` + `proguard-rules.pro` per module; library AARs ship their own consumer rules). After changing keep rules or dependencies, smoke-test the release APK, not just debug:

```bash
cd android
./gradlew :app:assembleFossRelease   # signed when the variables above are set
adb install app/build/outputs/apk/foss/release/app-foss-release.apk
adb shell am start -W -n dev.stammkneipe.makarra/.MakarraActivity
```

## Build everything

```bash
cd android
./gradlew check                                            # lint, ktlint, detekt, unit tests, verifyFossNoGms
./gradlew :app:assembleFossRelease :app:assemblePlayRelease
./gradlew :app:bundlePlayRelease :wear:bundlePlayRelease   # AABs for Play (artifact only for now)
```

`check` runs the unit tests of both phone flavors; no emulator needed. Note the `play` flavor in task names (`:app:testPlayDebugUnitTest`, `:app:assemblePlayRelease`, …) and that `:wear` tasks carry the flavor too (`:wear:assemblePlayRelease`).

## Cutting a GitHub release (Obtainium)

1. Bump the two version literals in `android/build.gradle.kts` (name and derived code) in the release commit.
2. Make sure all four signing secrets exist (see Signing): the workflow refuses to publish anything unsigned.
3. Add the fastlane changelog for the new versionCode: `android/fastlane/metadata/android/<locale>/changelogs/<versionCode>.txt` (100 for `0.1.0`).
4. Tag and push: `git tag android-v1.4.2 && git push origin android-v1.4.2`.
5. After the workflow publishes the release, verify the Obtainium filters (see below): `python3 android/scripts/obtainium_links.py --check` must match exactly one asset per config. If `android/scripts/obtainium_links.py` changed, run its unit tests too.

`.github/workflows/android-release.yml` then verifies the foss graph, builds the signed `foss` and `play` APKs plus both play AABs, and creates the GitHub Release with assets:

- `makarra-<version>-foss.apk`
- `makarra-<version>-play.apk`
- `SHA256SUMS.txt`

The AABs (`makarra-<version>-play.aab`, `makarra-<version>-wear-play.aab`) are kept as workflow artifacts only — no Play upload happens from CI. The `foss` APK carries our signature everywhere it is served (GitHub Release and F-Droid publish that same signed APK after verifying the rebuild), so switching between GitHub and F-Droid needs no uninstall. The `play` channel will differ once Play App Signing re-signs it; switching to or from Play then needs an uninstall.

### Obtainium setup

One tap: the README badges ("Obtainium – mit Watch" = play, "Obtainium – ohne Google" = foss) are one-tap install links — no URL or regex typing. Both configs share the package ID `dev.stammkneipe.makarra`, so a device can hold only one of them. The play config adds the Wear companion (Play Services); the foss config has neither Google services nor a watch link.

The links come from `android/scripts/obtainium_links.py` (stdlib only), the single source of truth for both configs: names, badge labels, `about` texts and the `apkFilterRegEx` values. Never edit the encoded URLs by hand — regenerate instead:

```bash
python3 android/scripts/obtainium_links.py            # redirect + bare obtainium:// links
python3 android/scripts/obtainium_links.py --badges   # README badge lines, in CONFIGS order
python3 android/scripts/obtainium_links.py --json     # decoded configs (manual setup, PRs)
```

The configs are minimal, per the Obtainium directory's CONTRIBUTING rule: the top level is `id`/`url`/`author`/`name`/`additionalSettings`, and inside `additionalSettings` only `apkFilterRegEx` and `about` are set — everything else stays at Obtainium's defaults. The unit test pins every emitted key against the known-valid key sets of a real-world export, so an unknown key fails loudly:

```bash
python3 -m unittest discover -s android/scripts -p 'test_obtainium_links.py'
```

The test is not wired into `mise run check` or the Gradle `check` (both gates stay as they are); run it as part of the release checklist (step 5 above) whenever the script changes.

After each release, verify every `apkFilterRegEx` still matches exactly one asset of the new release (non-zero exit otherwise):

```bash
python3 android/scripts/obtainium_links.py --check                       # latest release
python3 android/scripts/obtainium_links.py --check --tag android-v1.4.2  # pinned tag
```

The badge links go through the redirect page at `apps.obtainium.imranr.dev/redirect?r=obtainium://app/...`, which per their BADGING notes loads Plausible analytics and AdSense and only then forwards to Obtainium (or shows a "get Obtainium" prompt when the app is missing). The bare `obtainium://app/...` links in the script's default output skip that hop — prefer them anywhere the redirect page is not acceptable.

Manual fallback (no tap): add the app in Obtainium from this GitHub repo (`stammkneipe-dev/makarra`), source = GitHub Releases, then set the asset filter ("Filter APKs by" / include filter) to exactly one channel:

- foss channel: `makarra-[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?-foss\.apk$`
- play channel: `makarra-[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?-play\.apk$`

The optional suffix group covers pre-release tags such as `android-v0.2.0-rc1` (asset `makarra-0.2.0-rc1-foss.apk`).

Without a filter Obtainium may pick either APK; the names are distinct precisely so the filter is a one-line regex. The `foss` APK is the one to publish in instructions for de-googled devices.

#### Later: Obtainium directory

Not eligible yet: the directory at `apps.obtainium.imranr.dev` requires at least 35 GitHub stars and a repository age of at least 4 months. This repo was created 2026-11-26 and is below both bars today, so the earliest possible submission is 2027-03-26 — and only if it has 35+ stars by then. When eligible, the entry goes to `public/data/apps/complex/dev.stammkneipe.makarra.json` in that repo: a `configs` array with the two variants (`altLabel` per variant), generated with their `scripts/generate_from_url.py` from our redirect links. Nothing is submitted from here; this is a note for later.

## F-Droid

F-Droid publishes **our signature**, not its own: the `Binaries:` URL in the recipe points at the signed `foss` APK on the GitHub Release, `AllowedAPKSigningKeys` pins the one acceptable signing certificate (fingerprint below), and `fdroid publish` only ships that APK after F-Droid's source rebuild reproduces it byte-for-byte (our signature is copied onto F-Droid's unsigned build with apksigcopier and must verify). If the rebuild differs, that version is skipped, never silently re-signed by F-Droid.

For that to work the `foss` release build is reproducible:

- Pinned toolchain: JDK 21 (`jvmToolchain(21)`, CI `setup-java`), AGP/Kotlin/Gradle pinned in `android/gradle/libs.versions.toml` and the wrapper, `buildToolsVersion = "36.0.0"` in both app modules.
- Deterministic version: the literals in `android/build.gradle.kts`, no timestamps (see Versioning).
- foss-only disables in `android/app/build.gradle.kts`: `dependenciesInfo` metadata (`includeInApk`/`includeInBundle = false` for foss variants), the ArtProfile/baseline-profile tasks (their output is not stable across machines), and `vcsInfo.include = false` on the release build type (it embeds the checkout path).
- kotlinx-coroutines ServiceLoader entry points are kept in `proguard-rules.pro`, because R8's ServiceLoader optimization can order them non-deterministically.

Check it locally and in CI — two clean, cache-free builds must produce identical unsigned APKs. The script's second build runs from a copy of the tree at a different path with a fresh `GRADLE_USER_HOME` and a pinned `SOURCE_DATE_EPOCH`, so checkout path and cache/daemon state cannot leak in:

```bash
cd android && ./scripts/verify-foss-reproducible.sh
```

CI runs the same script on Linux (job `foss-reproducible` in `.github/workflows/android-foss-reproducible.yml`, on pushes to main and on PRs touching `android/`, ADR-032), so a macOS-vs-Linux difference shows up as different hashes for the same commit. Honest limit: that proves same-toolchain reproducibility across paths and caches, not equality with F-Droid's build server (different JDK/OS/SDK). That last check happens at `fdroid publish` time; until a submission exists, treat cross-machine reproducibility as unverified.

Store metadata lives in `android/fastlane/metadata/android/<locale>/` (`title.txt`, `short_description.txt` ≤ 80 chars, `full_description.txt`, `changelogs/<versionCode>.txt`), in `de-DE` and `en-US`. F-Droid reads the same layout from the `android` subdir, so the fdroiddata entry only adds build fields.

Draft `fdroiddata/metadata/dev.stammkneipe.makarra.yml` (not submitted yet):

```yaml
AntiFeatures:
  TetheredNet:
    en-US: Syncs with the developer's server (makarra.stammkneipe.dev); there is no option to use another instance.
Categories:
  - Workout
License: MIT
AuthorName: Stammkneipe
AuthorEmail: support@stammkneipe.dev
WebSite: https://makarra.stammkneipe.dev/
SourceCode: https://github.com/stammkneipe-dev/makarra
IssueTracker: https://github.com/stammkneipe-dev/makarra/issues
Changelog: https://github.com/stammkneipe-dev/makarra/releases
RepoType: git
Repo: https://github.com/stammkneipe-dev/makarra.git
Binaries: https://github.com/stammkneipe-dev/makarra/releases/download/android-v%v/makarra-%v-foss.apk
AllowedAPKSigningKeys: 4d84c2ad92579fdab2a031a8a90bcfb8c5c4da8251f9cd7eb0f77b47681cd29b

Builds:
  - versionName: 0.1.0
    versionCode: 100
    # fdroiddata requires the full commit hash here, not the tag name.
    # Full hash of the android-v0.1.0 tag commit.
    commit: 7b858ec19ceecc6392bc3b5ab84bdd7d96eeb54b
    subdir: android
    gradle:
      - foss
    output: app/build/outputs/apk/foss/release/app-foss-release-unsigned.apk
    scanignore:
      - android/wear

AutoUpdateMode: Version
UpdateCheckMode: Tags ^android-v[0-9]+\.[0-9]+\.[0-9]+$
UpdateCheckData: 'android/build.gradle.kts|makarraVersionCode = (\d+)|.|makarraVersionName = "([^"]+)"'
CurrentVersion: 0.1.0
CurrentVersionCode: 100
```

Recipe notes, checked against the F-Droid Build Metadata Reference: `gradle: [foss]` builds only the foss flavor (`assembleFossRelease`) — `yes` would build all flavors. The explicit `output:` glob (relative to `subdir: android`) points fdroidserver at the flavored APK path `android/app/build/outputs/apk/foss/release/app-foss-release-unsigned.apk` that the build actually produces; without it, fdroidserver only searches `<subdir>/build/outputs/apk` and finds nothing, since the app module lives in `android/app`. There is no separate `build:` step (it would run in addition to Gradle, and `%%VERSIONNAME%%` is not a substitution F-Droid performs). The version literals need no substitution: they sit in `android/build.gradle.kts` at the tagged commit. With `UpdateCheckMode: Tags`, `AutoUpdateMode` is plain `Version` (the tag is used directly as the commit ref), and `UpdateCheckData` extracts versionCode and versionName from those literal lines instead of relying on defaults. The tag regex also keeps `-rc` pre-release tags out of auto-updates. `scanignore: [android/wear]` only silences the source scanner: with the entry removed, `fdroid scanner` reports exactly one problem, `libs.play.services.wearable` in `android/wear/build.gradle.kts`; `android/app/build.gradle.kts`, the version catalog and `src/play/` are not flagged. The wear module is play-only and the foss APK contains no Play Services at all (`:app:verifyFossNoGms`), and there is no `scandelete` entry because the checkout is already clean. Verified against the `android-v0.1.0` tag: `fdroid lint`, `rewritemeta`, `checkupdates`, and a local `fdroid build -l` whose unsigned rebuild matched the release APK through apksigcopier and carried the allowed signer.

Submission steps (when ready):

1. Decide the license and add it to the repo root; open-source the source tree F-Droid builds from.
2. Ship a real app icon — the manifest still points at the system placeholder, which neither F-Droid nor Play accepts as a listing icon.
3. Verify a clean offline-friendly build: no prebuilt binaries in the repo (only the Gradle wrapper), dependencies resolve from Maven Central/Google through the version catalog, no timestamps in versioning (see Versioning). Run `./scripts/verify-foss-reproducible.sh` and attach the output: F-Droid can only publish our signed APK when the rebuild matches. Also verify the fingerprint before submitting: download the GitHub foss APK of a release and run `apksigner verify --print-certs <apk> | grep SHA-256` (or `keytool -printcert -jarfile`) — its lower-case hexdigest must equal `AllowedAPKSigningKeys`. The value in the recipe is the operator-provided upload-key fingerprint; if the key is ever recreated, update it here, in ADR-026, and in fdroiddata together, or `fdroid update` silently drops every APK.
4. Run the recipe locally against an `android-v*` tag, then open the submission PR at `fdroiddata` with the recipe above and the fastlane metadata. Note the recipe pins our signature (`Binaries:` + `AllowedAPKSigningKeys`): F-Droid will publish the upstream-signed APK from the GitHub Release, and only after its rebuild verifies byte-for-byte.
5. Expect review questions on the network service: Makarra talks to the operator's own server (`makarra.stammkneipe.dev`), which is free software but a specific instance — be ready to explain the multi-user OIDC model and why there is no tracking.

## Play TODO (no account yet)

Nothing uploads to Play from CI. When the account exists:

1. Create the developer account (one-time fee, identity verification), then the listing for `dev.stammkneipe.makarra` with Play App Signing. Upload key = the keystore from Signing; store the backup/reset codes offline.
2. New personal accounts must run a closed test with at least 12 testers for 14 days before production access — start that clock early.
3. Upload the phone `play` AAB; handle the watch: AGP 9 dropped embedded wear apps because Play dropped support, so confirm in Console whether the wear AAB uploads as a second artifact on the same listing (same applicationId and key) or needs the separate Wear OS listing flow, and document the outcome here.
4. Data safety: fitness/health data (workouts, heart rate, weight), account email; not sold, not shared for ads, encrypted in transit; deletion via in-app account deletion. Answers must match the Health Connect permissions.
5. Health apps declaration: list exactly the declared Health Connect types (exercise read/write, heart rate write, calories write, distance read/write, weight read/write), explain each, and link the privacy policy (`https://privacy.stammkneipe.dev/makarra/`).
6. Declarations: foreground service type `health`; exact alarms (`SCHEDULE_EXACT_ALARM` — the rest-end sound, revocable, inexact fallback documented in the declaration).
7. Listing assets: real icon (see F-Droid note), feature graphic, screenshots. Target API 36 already meets the current Play requirement.
