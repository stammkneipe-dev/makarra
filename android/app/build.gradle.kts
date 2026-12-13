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

android {
    namespace = "dev.stammkneipe.makarra"
    compileSdk = 37
    // Compose BOM 2026.12.00 (Compose UI 1.13.1) needs the 37.1 minor SDK. Still API level 37 (PLAN.md section 4).
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "dev.stammkneipe.makarra"
        minSdk = 34
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "MAKARRA_BASE_URL", "\"$productionBaseUrl\"")
    }

    buildTypes {
        debug {
            buildConfigField("String", "MAKARRA_BASE_URL", "\"$debugBaseUrl\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // Robolectric reads the merged manifest and resources of the app.
        unitTests.isIncludeAndroidResources = true
        // PLAN.md section 12. Not part of `check`; run `./gradlew :app:pixel6Api36DebugAndroidTest`.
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
    implementation(libs.glance.appwidget)
    implementation(libs.play.services.wearable)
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
