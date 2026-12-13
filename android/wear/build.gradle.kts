plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

android {
    namespace = "dev.stammkneipe.makarra.wear"
    compileSdk = 37

    defaultConfig {
        // Same applicationId as the phone and the same signing key, or the Data Layer lets
        // nothing through (ADR-021). The watch has no token and no OkHttp.
        applicationId = "dev.stammkneipe.makarra"
        minSdk = 34
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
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
    implementation(libs.coroutines.core)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
