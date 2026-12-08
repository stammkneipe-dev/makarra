plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

kotlin {
    jvmToolchain(21)
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("detekt.yml"))
}

tasks.test {
    // OpenApiLockTest reads the repo root contract, so it is a test input.
    inputs
        .file(rootProject.file("../openapi.json"))
        .withPropertyName("openApi")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    api(project(":core:model"))
    implementation(libs.serialization.json)
    implementation(libs.coroutines.core)
    implementation(libs.okhttp)
    testImplementation(kotlin("test"))
    testImplementation(libs.okhttp.mockwebserver)
}
