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
 * no git queries: the same inputs always produce the same versionName/versionCode, which
 * keeps release builds reproducible.
 *
 * - `-Pmakarra.versionName=0.2.1` (default `0.1.0`), a numeric `major.minor.patch` triple
 *   with an optional `-suffix` that does not take part in the code derivation.
 * - `-Pmakarra.versionCode=20201` overrides the derived code.
 * - Without an override the code is `major * 10000 + minor * 100 + patch`
 *   (`0.1.0` -> `100`, `0.2.1` -> `201`), so it grows monotonically with the name and
 *   minor/patch stay below 100. A name with three numeric parts always derives.
 */
val makarraVersionName: String = providers.gradleProperty("makarra.versionName").getOrElse("0.1.0")
val versionNameParts =
    Regex("""^(\d+)\.(\d+)\.(\d+)(?:-.*)?$""").matchEntire(makarraVersionName)
        ?: throw GradleException(
            "makarra.versionName must be major.minor.patch[-suffix], was '$makarraVersionName'",
        )
val (versionMajor, versionMinor, versionPatch) = versionNameParts.destructured
val derivedVersionCode =
    versionMajor.toInt() * 10_000 + versionMinor.toInt() * 100 + versionPatch.toInt()
val makarraVersionCode: Int =
    providers.gradleProperty("makarra.versionCode").orNull?.toIntOrNull() ?: derivedVersionCode
require(makarraVersionCode > 0) { "makarra.versionCode must be positive, was $makarraVersionCode" }

extra["makarraVersionName"] = makarraVersionName
extra["makarraVersionCode"] = makarraVersionCode
