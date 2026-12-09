import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    id("com.google.dagger.hilt.android")

}

// Release signing (upload key). Read from keystore.properties in the project
// root (local builds; gitignored) or from environment variables (CI, filled
// from GitHub secrets). Without them the release build is left unsigned.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(property: String, env: String): String? =
    keystoreProperties.getProperty(property)?.takeIf { it.isNotBlank() }
        ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "CHOREVO_KEYSTORE_FILE")

// One App Check debug token for every debug build on this machine (see AppCheckInstaller in src/debug).
// From local.properties (appCheckDebugToken=...), the APP_CHECK_DEBUG_TOKEN environment variable, or the
// committed appcheck-debug.properties; empty when none is set, in which case each device makes its own token.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
// The committed appcheck-debug.properties is the default for the MVP; local.properties or the environment override it.
val sharedAppCheckProperties = Properties().apply {
    val file = rootProject.file("appcheck-debug.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val appCheckDebugToken: String =
    localProperties.getProperty("appCheckDebugToken")?.takeIf { it.isNotBlank() }
        ?: System.getenv("APP_CHECK_DEBUG_TOKEN")?.takeIf { it.isNotBlank() }
        ?: sharedAppCheckProperties.getProperty("appCheckDebugToken")?.takeIf { it.isNotBlank() }
        ?: ""

android {
    namespace = "com.example.physiolens"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.chorevo"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Debug-only opt-in for local end-to-end runs against the Firebase emulators:
        // ./gradlew :app:assembleDebug -Pphysiolens.useEmulators=true (default false; release ignores it).
        buildConfigField(
            "boolean", "USE_FIREBASE_EMULATORS",
            (project.findProperty("physiolens.useEmulators")?.toString() == "true").toString()
        )
        // Host the emulators are reached at: 10.0.2.2 for the Android emulator; "localhost" with
        // `adb reverse` ports for a physical phone (-Pphysiolens.emulatorHost=localhost).
        buildConfigField(
            "String", "EMULATOR_HOST",
            "\"" + (project.findProperty("physiolens.emulatorHost")?.toString() ?: "10.0.2.2") + "\""
        )
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }
    }

    signingConfigs {
        releaseStoreFile?.let { path ->
            create("release") {
                storeFile = rootProject.file(path)
                storePassword = signingValue("storePassword", "CHOREVO_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "CHOREVO_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "CHOREVO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "APP_CHECK_DEBUG_TOKEN", "\"$appCheckDebugToken\"")
        }
        release {
            // Release builds never carry a debug token; they use Play Integrity.
            buildConfigField("String", "APP_CHECK_DEBUG_TOKEN", "\"\"")
            signingConfig = signingConfigs.findByName("release")
            // Upload R8 mapping files to Crashlytics only for signed (shippable) builds,
            // not for every unsigned CI build.
            configure<CrashlyticsExtension> {
                mappingFileUploadEnabled = releaseStoreFile != null
            }
            // R8: shrinks and obfuscates the release build (keep rules in proguard-rules.pro).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }

    testOptions {
        animationsDisabled = true

        // Optional but often helpful if you ever run tests that touch Android resources in unit tests
        unitTests.isIncludeAndroidResources = true
    }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/LICENSE.md",
                "META-INF/LICENSE-notice.md",
                "META-INF/NOTICE.md",
                "META-INF/NOTICE",
                "META-INF/LICENSE",
                "META-INF/*.kotlin_module",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1"
            )
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// Room writes each database version's schema here (commit app/schemas); migration
// tests read them from the androidTest assets.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Kotlin 2.2+ removed `kotlinOptions`; same JVM target as compileOptions.
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    // Shared Kotlin Multiplatform code (also built for iOS)
    implementation(project(":shared"))

    //Hilt
    implementation(libs.hilt.android)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // --- Core Android / Lifecycle ---
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    // --- Jetpack Compose ---
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // --- Room ---
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.compose.runtime)
    ksp(libs.androidx.room.compiler)

    // --- DataStore ---
    implementation(libs.androidx.datastore.preferences)

    // --- CameraX ---
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.extensions)

    // --- MediaPipe ---
    implementation(libs.mediapipe.tasks.vision)
    implementation(libs.tensorflow.lite)
    implementation(libs.tensorflow.lite.gpu)
    implementation(libs.tensorflow.lite.gpu.api)

    implementation(libs.coil.compose)

    // Group invite QR codes: scanning (Play services) and generating (ZXing)
    implementation(libs.play.services.code.scanner)
    implementation(libs.zxing.core)

    // --- Firebase ---
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.functions)
    implementation(libs.firebase.storage)
    implementation(libs.kotlinx.coroutines.play.services)
    // App Check: Play Integrity in release builds; the debug provider only in
    // debug builds (it must never ship). See AppCheckInstaller in src/debug and src/release.
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    // --- Media3 / ExoPlayer ---
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.database)

    // --- ViewModel ---
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // --- WorkManager ---
    implementation(libs.androidx.work.runtime.ktx)

    // --- Unit Tests ---
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.play.services.tasks)
    testImplementation(libs.turbine)

    // --- Android Tests ---
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.monitor)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(libs.mockk.android)
    androidTestImplementation(libs.kotlinx.coroutines.test)

    debugImplementation(libs.androidx.compose.ui.tooling)
}


