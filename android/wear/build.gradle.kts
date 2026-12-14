plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

/**
 * Same release signing as :app (docs/android/release.md): the Data Layer requires phone
 * and watch to share applicationId and signing key. All four environment variables set
 * -> signed; none set -> unsigned release; some set -> configuration fails.
 */
val releaseKeystorePath = System.getenv("MAKARRA_KEYSTORE_PATH")
val releaseKeystorePassword = System.getenv("MAKARRA_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("MAKARRA_KEY_ALIAS")
val releaseKeyPassword = System.getenv("MAKARRA_KEY_PASSWORD")
val releaseSigningValues =
    listOf(releaseKeystorePath, releaseKeystorePassword, releaseKeyAlias, releaseKeyPassword)
val hasReleaseSigning = releaseSigningValues.all { !it.isNullOrBlank() }
require(hasReleaseSigning || releaseSigningValues.none { !it.isNullOrBlank() }) {
    "Release signing needs all of MAKARRA_KEYSTORE_PATH, MAKARRA_KEYSTORE_PASSWORD, " +
        "MAKARRA_KEY_ALIAS, MAKARRA_KEY_PASSWORD, or none of them."
}

val makarraVersionName = rootProject.extra["makarraVersionName"].toString()
val makarraVersionCode = rootProject.extra["makarraVersionCode"].toString().toInt()

android {
    namespace = "dev.stammkneipe.makarra.wear"
    // Pinned like :app (docs/android/release.md).
    buildToolsVersion = "36.0.0"
    compileSdk = 37
    // Compose BOM 2026.12.00 (Compose UI 1.13.1) needs the 37.1 minor SDK, like :app.
    compileSdkMinor = 1

    defaultConfig {
        // Same applicationId as the phone and the same signing key, or the Data Layer lets
        // nothing through (ADR-021). The watch has no token and no OkHttp.
        applicationId = "dev.stammkneipe.makarra"
        minSdk = 34
        targetSdk = 36
        // One deterministic version for phone and wear, from the root project (see there).
        versionCode = makarraVersionCode
        versionName = makarraVersionName
    }

    // The wear module exists only for the play channel (docs/android/release.md): its Data
    // Layer and Health Services code needs Play Services, so there is no foss wear variant.
    // The phone's foss flavor embeds no wear APK.
    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    jvmToolchain(21)
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("detekt.yml"))
}

dependencies {
    implementation(project(":core:model"))
    implementation(libs.play.services.wearable)
    implementation(libs.health.services)
    implementation(libs.wear.ongoing)
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.core.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.core)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
