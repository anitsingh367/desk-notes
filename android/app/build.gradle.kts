plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.anit.desknotes"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.anit.desknotes"
        minSdk = 28
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        // Only modern phone chips (all recent phones, the Nothing Phone 3 too).
        // Keeps the app small: the AI library is big for each chip type.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        // A fixed key kept in the repo, so every new build installs as an
        // update over the previous one (for personal use, not a store key).
        create("release") {
            storeFile = file("desknotes-release.jks")
            storePassword = "desknotes"
            keyAlias = "desknotes"
            keyPassword = "desknotes"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        // MediaPipe's chat-AI part; only its small text model is used here.
        jniLibs.excludes += "**/libmediapipe_tasks_textgenai_jni.so"
    }
    androidResources {
        noCompress.add("tflite")   // the AI model is read straight from the app file
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // On-device text model runner (task labels); no data leaves the phone.
    implementation("com.google.mediapipe:tasks-text:1.3.0")
}
