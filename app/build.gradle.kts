import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.util.zip.ZipFile

val sdkBuildToolsVersion = "36.0.0"

val releaseStoreFile = providers.environmentVariable("LIVE_CAPTION_STORE_FILE").orNull
    ?: providers.gradleProperty("LIVE_CAPTION_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("LIVE_CAPTION_STORE_PASSWORD").orNull
    ?: providers.gradleProperty("LIVE_CAPTION_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("LIVE_CAPTION_KEY_ALIAS").orNull
    ?: providers.gradleProperty("LIVE_CAPTION_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("LIVE_CAPTION_KEY_PASSWORD").orNull
    ?: providers.gradleProperty("LIVE_CAPTION_KEY_PASSWORD").orNull
val releaseSigningInputs = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
val releaseSigningProvided = releaseSigningInputs.any { !it.isNullOrBlank() }
require(!releaseSigningProvided || releaseSigningInputs.all { !it.isNullOrBlank() }) {
    "Set all four LIVE_CAPTION signing values or none of them"
}
val sdkRoot = providers.environmentVariable("ANDROID_HOME")
    .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.livecaption.app"
    compileSdk = 36
    buildToolsVersion = sdkBuildToolsVersion

    defaultConfig {
        applicationId = "com.livecaption.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigningProvided) {
            create("externalRelease") {
                storeFile = file(checkNotNull(releaseStoreFile))
                storePassword = checkNotNull(releaseStorePassword)
                keyAlias = checkNotNull(releaseKeyAlias)
                keyPassword = checkNotNull(releaseKeyPassword)
            }
        }
    }

    buildTypes {
        debug {
            // Run Whisper/ONNX natively on Intel emulators instead of translating ARM code.
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            if (releaseSigningProvided) signingConfig = signingConfigs.getByName("externalRelease")
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = true
            isShrinkResources = true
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

    kotlin {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
    }

    buildFeatures {
        compose = true
    }

    // Compose compiler is configured via kotlin-compose plugin
    // No composeOptions block needed for Kotlin 2.0+

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.register("verifyRelease") {
    group = "verification"
    description = "Build and inspect the minified release APK, native libraries, manifest, and signing state"
    notCompatibleWithConfigurationCache("Release inspection invokes Android SDK tools from the build script")
    dependsOn("assembleRelease")
    doLast {
        val apk = File(
            layout.buildDirectory.dir("outputs/apk/release").get().asFile,
            if (releaseSigningProvided) "app-release.apk" else "app-release-unsigned.apk"
        )
        check(apk.isFile) { "Expected release APK ${apk.name} is missing" }
        check(layout.buildDirectory.file("outputs/mapping/release/mapping.txt").get().asFile.isFile) {
            "Release minification mapping is missing"
        }
        ZipFile(apk).use { archive ->
            val entries = archive.entries().asSequence().map { it.name }.toSet()
            check("AndroidManifest.xml" in entries && entries.any { it.matches(Regex("classes[0-9]*\\.dex")) }) {
                "Release APK is missing its manifest or DEX code"
            }
            for (library in listOf("libonnxruntime.so", "libsherpa-onnx-jni.so")) {
                check("lib/arm64-v8a/$library" in entries) { "Release APK is missing $library for arm64-v8a" }
            }
            check(entries.none { it.startsWith("lib/") && !it.startsWith("lib/arm64-v8a/") }) {
                "Release APK contains an unexpected native ABI"
            }
        }

        val toolsDir = File(sdkRoot.orNull ?: error("ANDROID_HOME or ANDROID_SDK_ROOT is required"),
            "build-tools/$sdkBuildToolsVersion")
        fun runTool(vararg command: String): String {
            val process = ProcessBuilder(*command).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            check(process.waitFor() == 0) { "Release inspection failed: $output" }
            return output
        }
        val badging = runTool(File(toolsDir, "aapt2").absolutePath, "dump", "badging", apk.absolutePath)
        check("package: name='com.livecaption.app'" in badging &&
            "minSdkVersion:'29'" in badging && "targetSdkVersion:'36'" in badging &&
            "uses-permission: name='android.permission.RECORD_AUDIO'" in badging &&
            "uses-permission: name='android.permission.FOREGROUND_SERVICE_MICROPHONE'" in badging &&
            "application-debuggable" !in badging
        ) { "Release package or microphone permissions are incorrect" }
        val manifest = runTool(File(toolsDir, "aapt2").absolutePath, "dump", "xmltree",
            "--file", "AndroidManifest.xml", apk.absolutePath)
        check(Regex("CaptionService[^\\n]*\\n[^\\n]*\\n[^\\n]*foregroundServiceType[^\\n]*0x00000080")
            .containsMatchIn(manifest)) { "Release service must use the microphone foreground type" }

        if (releaseSigningProvided) {
            runTool(File(toolsDir, "apksigner").absolutePath, "verify", "--verbose", apk.absolutePath)
            println("Verified signed release APK: ${apk.name}")
        } else {
            check("unsigned" in apk.name) { "Expected an unsigned release APK without signing inputs" }
            println("Verified unsigned release APK: ${apk.name}; signing and device acceptance remain pending")
        }
    }
}

dependencies {
    // Compose BOM
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.foundation)
    debugImplementation(libs.compose.ui.tooling)

    // Lifecycle
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation("androidx.appcompat:appcompat:1.7.0")

    // Coroutines
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)

    // DataStore
    implementation(libs.datastore.preferences)

    // Sherpa-ONNX local AAR
    // Place the AAR file in app/libs/ (e.g., sherpa-onnx-1.x.x.aar)
    implementation(files("libs/sherpa-onnx-1.12.20.aar"))

    // xg.glass Phase 0 simulator-only dependency. Keep vendor adapters opt-in.
    implementation("io.github.hkust-spark:xgglass-core:0.3.0")
    implementation("io.github.hkust-spark:xgglass-core-android:0.3.0")
    implementation("io.github.hkust-spark:xgglass-app-contract:0.3.0")
    implementation("io.github.hkust-spark:xgglass-device-simulator:0.3.0")

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
