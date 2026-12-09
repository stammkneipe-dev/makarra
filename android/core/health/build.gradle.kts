plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

android {
    namespace = "dev.stammkneipe.makarra.health"
    compileSdk = 37

    defaultConfig {
        minSdk = 34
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
    api(project(":core:model"))
    // HealthAccess, HealthRecords, and the permission contract expose Health Connect types to :app.
    api(libs.health.connect)
    implementation(libs.coroutines.core)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
