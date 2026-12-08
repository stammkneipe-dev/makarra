plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

android {
    namespace = "dev.stammkneipe.makarra.data"
    compileSdk = 37

    defaultConfig {
        minSdk = 34
    }

    testOptions {
        // Robolectric reads the merged manifest and resources of the library.
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    jvmToolchain(21)
}

room {
    schemaDirectory("$projectDir/schemas")
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("detekt.yml"))
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:network"))
    // MakarraDatabase is public and extends RoomDatabase, so callers that open it need the type.
    api(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.coroutines.core)
    implementation(libs.serialization.json)
    ksp(libs.room.compiler)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
}
