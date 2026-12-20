plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// -PwithLlama=true builds the native llama.cpp library for the offline language model (arm64 only)
val withLlama = project.findProperty("withLlama") == "true"

android {
    namespace = "com.industrial.simulator"
    compileSdk = 34

    // Fixed debug key (app/debug.keystore) so every debug APK installs as an update over the previous one.
    // This key is for test builds only; store releases are signed with the private release key (see below).
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "9e46IXVeDhywGA0dpKHR"
            keyAlias = "madarestandebug"
            keyPassword = "9e46IXVeDhywGA0dpKHR"
        }
    }

    defaultConfig {
        applicationId = "ir.madarestan.app"   // permanent after the first store upload
        minSdk = 26
        targetSdk = 34
        // Store builds pass -PappVersionCode=<n> (always increasing); local/debug builds use minutes since 1970.
        versionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: (System.currentTimeMillis() / 60000L).toInt()
        versionName = "1.2.3"
        if (withLlama) {
            ndk { abiFilters += listOf("arm64-v8a") }
            externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_static") } }
        }
    }
    if (withLlama) {
        externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    }
    // Release signing key comes from environment variables (GitHub Secrets) - it is NEVER stored in the repo.
    val releaseKeystore = System.getenv("KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    if (releaseKeystore != null) {
        signingConfigs.create("release") {
            storeFile = releaseKeystore
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"        // debug and release builds can be installed side by side
        }
        release {
            isMinifyEnabled = true                // R8: smaller APK and obfuscated code
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the private release key the release build stays UNSIGNED (never signed with the debug key).
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // front camera for the video door phone screen
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
}

tasks.withType<Test> { testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
