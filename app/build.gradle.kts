import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.androidx.room)
}

// Signing secrets come from the environment (CI secrets) or a git-ignored keystore.properties
// (local). They are NOT committed, so the repo can be public without exposing the signing key.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
// A secret set but left empty counts as missing, so the build falls back (or says what is absent).
fun signingSecret(name: String): String? =
    System.getenv(name)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(name)?.takeIf { it.isNotBlank() }
val keystoreFile = file(signingSecret("KEYSTORE_FILE") ?: "cripta-release.keystore")
val hasSigning = keystoreFile.exists() && signingSecret("KEYSTORE_PASSWORD") != null

// Room writes the database schema of each version here (committed): a later migration can be
// checked against the schema it starts from.
room {
    schemaDirectory("$projectDir/schemas")
}

android {
    namespace = "com.cripta.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.cripta.app"
        minSdk = 31
        targetSdk = 34
        versionCode = ((project.findProperty("buildNumber") as String?)?.toIntOrNull()) ?: 1
        versionName = "0.1.0" + ((project.findProperty("buildLabel") as String?)?.let { "-$it" } ?: "")
        // yt-dlp, ffmpeg, ONNX Runtime and SQLCipher ship native code per ABI: 64-bit ARM only.
        // With minSdk 31 (Android 12) the phones are 64-bit; the 32-bit copies weighed about
        // 54 MB of every APK and update, and x86 is only for emulators.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        if (hasSigning) create("shared") {
            storeFile = keystoreFile
            storePassword = signingSecret("KEYSTORE_PASSWORD")
            keyAlias = signingSecret("KEY_ALIAS") ?: "cripta"
            keyPassword = signingSecret("KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // Sign with the shared key when available (CI / local), so updates install in place.
            // Without it (e.g. a public clone with no keystore) fall back to the default debug key.
            if (hasSigning) signingConfig = signingConfigs.getByName("shared")
            // Ship the CI "debug" APK as a non-debuggable build: keeps the same
            // applicationId (updates in place) and debug cert, but lets ART fully
            // optimize and drops Compose debug overhead -> much smoother scrolling.
            isDebuggable = false
        }
        release {
            // R8 on for release, with conservative keep rules for every reflective / JNI library
            // (see proguard-rules.pro). Resource shrinking stays off: some bundled libraries
            // (yt-dlp payload, PdfBox, Media3 UI) look resources up at runtime, and the few KB it
            // would save aren't worth a resource vanishing only in release builds.
            isMinifyEnabled = true
            isShrinkResources = false
            if (hasSigning) signingConfig = signingConfigs.getByName("shared")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // BouncyCastle comes with PDFBox; the tables of its post-quantum algorithms (several MB)
        // are never read: PDFBox only opens PDFs, never with those algorithms.
        resources.excludes += "org/bouncycastle/pqc/**"
        // youtubedl-android must be able to extract its Python .so payloads at runtime.
        jniLibs.useLegacyPackaging = true
    }
}

dependencies {
    implementation(project(":crypto"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.material3)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.sqlcipher)
    implementation(libs.androidx.sqlite)
    implementation(libs.androidx.sqlite.ktx)

    implementation(libs.tink.android)
    implementation(libs.androidx.biometric)
    // Links open in a Custom Tab over Cripta (Back returns here) instead of the browser app.
    implementation(libs.androidx.browser)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource)
    implementation(libs.media3.extractor)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.common)
    implementation(libs.media3.inspector)

    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.documentfile)
    implementation(libs.pdfbox.android)

    implementation(libs.youtubedl.android)
    implementation(libs.youtubedl.ffmpeg)

    // Face recognition (YuNet + SFace); the JVM build runs the same models in the unit tests.
    implementation(libs.onnxruntime.android)
    testImplementation(libs.junit)
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(libs.robolectric)
    // Compose UI tests on the JVM (Robolectric): words are never split at 320/360dp, font scale 1 and 2.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(libs.kotlinx.coroutines.test)
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
