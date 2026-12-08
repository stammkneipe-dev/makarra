# Android: detekt, ktlint, and the pure-model check

Labels: `area:android`, `phase:1`, `priority:high`

## Goal

Turn `./gradlew check` into the Android gate for `:core:model`: ktlint, detekt, and a check that the module stays free of Android and OkHttp.

## Prerequisites

None. Branch from `main` after https://github.com/henrysachs/makarra/pull/120. Follows ADR-020. No open question.

## Files

- `android/build.gradle.kts` — apply ktlint and detekt to subprojects, or apply them in the module
- `android/core/model/build.gradle.kts`
- `android/detekt.yml` — new, empty custom rules only where the defaults are wrong, each with a comment
- `android/core/model/src/test/kotlin/dev/stammkneipe/makarra/model/ModelStaysPureTest.kt`
- `docs/android/dependencies.md` — only if the detekt version changes

## Types and signatures

No new domain types. The test reads the module sources:

```kotlin
class ModelStaysPureTest {
    @Test
    fun modelDoesNotImportAndroidOrHttp()
}
```

It fails if any file under `android/core/model/src/main` contains `android.`, `androidx.`, or `okhttp3.`.

## Steps

1. Apply `org.jlleitschuh.gradle.ktlint` 14.2.0 and `io.gitlab.arturbosch.detekt` 1.23.8 from the version catalog.
2. Run `./gradlew :core:model:ktlintCheck :core:model:detekt`.
3. If detekt 1.23.8 cannot parse Kotlin 2.5, replace that catalog row with the newest detekt release that can. A 2.x alpha is allowed only when no stable release parses these sources. Record the version in `docs/android/dependencies.md`.
4. Format the existing model sources with ktlint so the check is green. Do not change type names.
5. Add `ModelStaysPureTest`.
6. Wire both tasks and the test into `check`.

## Edge cases

- A comment that mentions `androidx` must not fail the purity test. Match import lines and fully qualified type names, not every substring in a comment. The plan's wording "must not contain the substrings" is the rule for code. Exclude lines whose trimmed text starts with `//` or `*`.
- ktlint and detekt disagree: follow ktlint for formatting and detekt for bugs. Do not disable one to silence the other.

## What not to do

- Do not add `@Suppress` or a baseline file.
- Do not weaken a rule to make the current sources pass. Fix the source.
- Do not add Android Gradle Plugin to `:core:model`.
- Do not edit `mise.toml` or `.github/**`.

## Acceptance criteria

- [ ] `./gradlew :core:model:check` is `BUILD SUCCESSFUL`
- [ ] A temporary `import android.os.Bundle` in a main source fails the purity test
- [ ] Removing that import makes the test pass again
- [ ] No suppression without a reason on the same line or the line above

## Verification

```bash
cd android && ./gradlew :core:model:check --stacktrace
```

Expected: `BUILD SUCCESSFUL`.

## References

`docs/android/PLAN.md` sections 12 and 17, phase 1. ADR-020. PR https://github.com/henrysachs/makarra/pull/120.
