import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

/** Production. A debug build may point at `wrangler dev` with `-Pmakarra.baseUrl=http://10.0.2.2:8787`. */
val productionBaseUrl = "https://makarra.stammkneipe.dev"
val debugBaseUrl: String =
    providers.gradleProperty("makarra.baseUrl").getOrElse(productionBaseUrl).also { url ->
        // Debug cleartext is allowed for the emulator host only (res/xml/network_security_config.xml in src/debug).
        require(url.startsWith("https://") || url.startsWith("http://10.0.2.2:")) {
            "makarra.baseUrl must be https:// or the emulator host http://10.0.2.2:<port>, was $url"
        }
    }

/**
 * Release signing comes from the environment only (docs/android/release.md): all four
 * variables set -> the `release` build type is signed; none set -> release builds stay
 * unsigned (`*-release-unsigned.apk`); some set -> configuration fails, so a half-set CI
 * secret can never silently ship an unsigned release. Never commit a keystore or password.
 */
val releaseKeystorePath = System.getenv("MAKARRA_KEYSTORE_PATH")
val releaseKeystorePassword = System.getenv("MAKARRA_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("MAKARRA_KEY_ALIAS")
val releaseKeyPassword = System.getenv("MAKARRA_KEY_PASSWORD")
val releaseSigningValues =
    listOf(
        "MAKARRA_KEYSTORE_PATH" to releaseKeystorePath,
        "MAKARRA_KEYSTORE_PASSWORD" to releaseKeystorePassword,
        "MAKARRA_KEY_ALIAS" to releaseKeyAlias,
        "MAKARRA_KEY_PASSWORD" to releaseKeyPassword,
    )
val hasReleaseSigning = releaseSigningValues.all { (_, value) -> !value.isNullOrBlank() }
require(hasReleaseSigning || releaseSigningValues.none { (_, value) -> !value.isNullOrBlank() }) {
    "Release signing needs all of MAKARRA_KEYSTORE_PATH, MAKARRA_KEYSTORE_PASSWORD, " +
        "MAKARRA_KEY_ALIAS, MAKARRA_KEY_PASSWORD, or none of them."
}

val makarraVersionName = rootProject.extra["makarraVersionName"].toString()
val makarraVersionCode = rootProject.extra["makarraVersionCode"].toString().toInt()

android {
    namespace = "dev.stammkneipe.makarra"
    // Pinned toolchain for reproducible foss builds (docs/android/release.md): AGP and the
    // Kotlin/Gradle versions are pinned in the catalog and wrapper, JDK is 21 (toolchain
    // below), and build-tools is pinned here instead of whichever the machine defaults to.
    buildToolsVersion = "36.0.0"
    compileSdk = 37
    // Compose BOM 2026.12.00 (Compose UI 1.13.1) needs the 37.1 minor SDK. Still API level 37 (PLAN.md section 4).
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "dev.stammkneipe.makarra"
        minSdk = 34
        targetSdk = 36
        // One deterministic version for phone and wear, from the root project (see there).
        versionCode = makarraVersionCode
        versionName = makarraVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "MAKARRA_BASE_URL", "\"$productionBaseUrl\"")
    }

    // Channels (docs/android/release.md): `play` carries Play Services (Wear Data Layer,
    // the wear module) for Google Play; `foss` builds with no proprietary dependency at
    // all (no com.google.android.gms, play-services, or Firebase) for F-Droid/Obtainium.
    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
        }
        create("foss") {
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
        debug {
            buildConfigField("String", "MAKARRA_BASE_URL", "\"$debugBaseUrl\"")
        }
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Reproducibility (foss channel, docs/android/release.md): VCS info embeds the
            // build machine's checkout path and revision state in the APK, which differs
            // between the release machine and the F-Droid build server. Off for release.
            vcsInfo.include = false
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
        // Local-only Maestro harness (docs/android/maestro.md): an isolated app id, its own
        // manifest in src/maestro, and no prod components, network/health permissions or data.
        // Normal debug and release variants stay untouched.
        create("maestro") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".maestro"
            versionNameSuffix = "-maestro"
            matchingFallbacks += listOf("debug")
        }
        // Live local Maestro harness (docs/android/maestro.md): separate app id and manifest in
        // src/maestroLive, real OkHttp against a local Wrangler Worker on 127.0.0.1 only.
        create("maestroLive") {
            initWith(getByName("maestro"))
            applicationIdSuffix = ".maestro.live"
            versionNameSuffix = "-maestro-live"
            matchingFallbacks += listOf("maestro", "debug")
        }
    }

    // The Maestro scene files live beside their flow under android/maestro/flows/<area>/.
    sourceSets.getByName("maestro").assets.srcDir("../maestro/flows")
    // Only the minimal in-memory graph seam is shared. The live variant must never compile
    // src/maestro/kotlin: no MaestroApi, scene fixtures, fake drafts or fake tokens.
    sourceSets.getByName("maestro").kotlin.srcDir("src/maestroShared/kotlin")
    sourceSets.getByName("maestroLive").kotlin.srcDir("src/maestroShared/kotlin")
    sourceSets.getByName("maestroLive").assets.srcDir("../maestro/live")

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // Robolectric reads the merged manifest and resources of the app.
        unitTests.isIncludeAndroidResources = true
        // PLAN.md section 12. Not part of `check`; run `./gradlew :app:pixel6Api36PlayDebugAndroidTest`.
        managedDevices {
            localDevices {
                create("pixel6Api36") {
                    device = "Pixel 6"
                    apiLevel = 36
                    systemImageSource = "aosp-atd"
                }
            }
        }
    }
}

/**
 * Foss-variant reproducibility settings (docs/android/release.md). F-Droid publishes our
 * signed foss APK only after rebuilding from source byte-for-byte (signature copied with
 * apksigcopier), so the foss APK must not embed machine- or environment-specific metadata:
 * dependency metadata files are off for foss, and the baseline-profile (ArtProfile) tasks
 * are disabled because `baseline.prof` generation is not stable across machines/CPU counts.
 */
androidComponents {
    beforeVariants(selector().withFlavor("distribution", "foss")) { variantBuilder ->
        variantBuilder.dependenciesInfo.includeInApk = false
        variantBuilder.dependenciesInfo.includeInBundle = false
    }
}

tasks.matching { it.name.contains("Foss") && it.name.contains("ArtProfile") }.configureEach {
    enabled = false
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
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(project(":core:health"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)
    implementation(libs.browser)
    implementation(libs.datastore)
    implementation(libs.glance.appwidget)
    // Play flavor only: the Wear Data Layer. The foss flavor must not see these (verifyFossNoGms below).
    add("playImplementation", libs.play.services.wearable)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coroutines.core)

    // Hosts the empty activity that createComposeRule starts; debug only.
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(platform(libs.compose.bom))
    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(kotlin("test"))
    // Brings androidx.test:runner (AndroidJUnitRunner) through espresso-core.
    androidTestImplementation(libs.compose.ui.test.junit4)
}

/**
 * The foss channel promise (docs/android/release.md): no proprietary Google dependency may
 * enter the `foss` runtime graph. Fails `check` when a `com.google.android.gms`,
 * `com.google.firebase`, or `play-services-*` component resolves into a foss variant.
 * Compile-time proof comes from the flavors themselves: the shared sources only see the
 * `Transport` interface, GMS code lives in `src/play`, and the no-op transport in `src/foss`.
 */
val bannedFossGroups = setOf("com.google.android.gms", "com.google.firebase")
val verifyFossNoGms =
    tasks.register("verifyFossNoGms") {
        group = "verification"
        description = "Fails when a foss variant resolves a proprietary Google dependency (GMS/Firebase/play-services)."
        doLast {
            val offenders = mutableListOf<String>()
            for (configurationName in listOf("fossDebugRuntimeClasspath", "fossReleaseRuntimeClasspath")) {
                val configuration = configurations.getByName(configurationName)
                configuration.incoming.resolutionResult.allComponents.forEach { component ->
                    val id = component.id
                    if (id is ModuleComponentIdentifier &&
                        (id.group in bannedFossGroups || id.module.startsWith("play-services-"))
                    ) {
                        offenders += "$configurationName resolves ${id.group}:${id.module}:${id.version}"
                    }
                }
            }
            check(offenders.isEmpty()) {
                buildString {
                    appendLine("The foss flavor must stay free of proprietary Google dependencies:")
                    offenders.forEach { appendLine("  $it") }
                }
            }
        }
    }

tasks.named("check") {
    dependsOn(verifyFossNoGms)
}
