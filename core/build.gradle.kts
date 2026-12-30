import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Everything here is plain Kotlin with no Android classes, so the scan engine and the
// file writers can be tested on a desktop JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
}

tasks.test {
    // Scenes and output folders for the optional checks that need files on disk.
    listOf("patascan.scenes", "patascan.out").forEach { key ->
        providers.systemProperty(key).orNull?.let { systemProperty(key, it) }
    }
    testLogging { showStandardStreams = true }
}
