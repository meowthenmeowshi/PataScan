import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** Files that never go into git: the signing key and the developer's details for the credits page. */
val privateDir = rootProject.layout.projectDirectory.dir("private")

val signing = Properties().apply {
    providers.fileContents(privateDir.file("signing.properties")).asText.orNull?.let { load(it.reader()) }
}

android {
    namespace = "com.patascan"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.patascan.offline"
        minSdk = 24
        targetSdk = 36
        versionCode = 21
        versionName = "2.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        androidResources { localeFilters += listOf("en") }
    }

    signingConfigs {
        if (signing.isNotEmpty()) {
            create("release") {
                storeFile = privateDir.file(signing.getProperty("storeFile")).asFile
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug { applicationIdSuffix = ".debug" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // Compressed native code keeps the .apk small enough to pass around.
        jniLibs.useLegacyPackaging = true
        resources.excludes += listOf("META-INF/*.version", "META-INF/{AL2.0,LGPL2.1}", "kotlin/**", "DebugProbesKt.bin")
    }

    testOptions { unitTests { isIncludeAndroidResources = true } }

    lint { checkReleaseBuilds = false }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

/** Turns private/credits.properties and private/credit_photo.jpg into resources, or neutral stand-ins. */
abstract class CreditsTask : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val details: ConfigurableFileCollection

    @get:InputFile @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val placeholder: RegularFileProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        val out = output.get().asFile.apply { deleteRecursively() }
        val files = details.files.filter { it.exists() }.associateBy { it.name }
        val text = Properties()
        files["credits.properties"]?.reader(Charsets.UTF_8)?.use { text.load(it) }
        fun value(key: String, fallback: String) =
            (text.getProperty(key) ?: fallback).replace("&", "&amp;").replace("<", "&lt;").replace("'", "\\'")
        out.resolve("values").mkdirs()
        out.resolve("values/credits.xml").writeText(
            """
            <resources>
                <string name="credits_heading">${value("heading", "This app has been developed by:")}</string>
                <string name="credits_name">${value("name", "The PataScan developer")}</string>
                <string name="credits_contact">${value("contact", "")}</string>
            </resources>
            """.trimIndent(),
        )
        val photo = files["credit_photo.jpg"]
        if (photo != null) {
            photo.copyTo(out.resolve("drawable-nodpi/credit_photo.jpg"))
        } else {
            placeholder.get().asFile.copyTo(out.resolve("drawable/credit_photo.xml"))
        }
    }
}

val credits = tasks.register<CreditsTask>("creditsResources") {
    details.from(privateDir.file("credits.properties"), privateDir.file("credit_photo.jpg"))
    placeholder.set(layout.projectDirectory.file("credits/placeholder_photo.xml"))
}

androidComponents {
    onVariants { variant -> variant.sources.res?.addGeneratedSourceDirectory(credits, CreditsTask::output) }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.splash)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.navigation)
    implementation(libs.androidx.exif)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.zxing)
    implementation(libs.tesseract)
    implementation(libs.reorderable)

    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.espresso)
}
