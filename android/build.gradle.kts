plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
}

/**
 * One deterministic version for phone and wear (docs/android/release.md). No timestamps,
 * no git queries, no properties: the two literals below are the single source, bumped
 * together in the release commit (the `android-v*` tag must name `makarraVersionName`;
 * the release workflow fails otherwise). F-Droid's checkupdates parses exactly these
 * lines at tagged revisions (UpdateCheckData in the fdroiddata recipe), so keep the
 * `val name = value` shape. The code must equal `major*10000 + minor*100 + patch`
 * (`0.1.0` -> `100`, `0.2.1` -> `201`); the require below catches a mismatched bump.
 * A `-suffix` name is pre-release only: it does not change the code, so never upload
 * both `0.2.0-rc1` and `0.2.0` to a store.
 */
val makarraVersionName = "0.3.10"
val makarraVersionCode = 310

val versionNameParts =
    Regex("""^(\d+)\.(\d+)\.(\d+)(?:-.*)?$""").matchEntire(makarraVersionName)
        ?: throw GradleException(
            "makarraVersionName must be major.minor.patch[-suffix], was '$makarraVersionName'",
        )
val (versionMajor, versionMinor, versionPatch) = versionNameParts.destructured
val derivedVersionCode =
    versionMajor.toInt() * 10_000 + versionMinor.toInt() * 100 + versionPatch.toInt()
require(makarraVersionCode == derivedVersionCode) {
    "makarraVersionCode $makarraVersionCode does not match derived $derivedVersionCode for '$makarraVersionName'"
}

extra["makarraVersionName"] = makarraVersionName
extra["makarraVersionCode"] = makarraVersionCode
