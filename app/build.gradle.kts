plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("com.google.gms.google-services")
}

android {
    namespace = "com.intercom.app"
    compileSdk = 35          // matches AGP 9.0.1 max supported API

    defaultConfig {
        applicationId = "com.intercom.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true      // change from false to true
            isShrinkResources = true    // add this line
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        viewBinding = true   // keep for any XML layouts (RecyclerView, service notifications)
    }
}

// AGP 9.x: set JVM target via toolchain instead of kotlinOptions
kotlin {
    jvmToolchain(21)
}

dependencies {
    // ── From your version catalog ────────────────────────────────────────────
    implementation(libs.androidx.core.ktx)                  // 1.10.1
    implementation(libs.androidx.lifecycle.runtime.ktx)     // 2.6.1
    implementation(libs.androidx.activity.compose)          // 1.8.0
    implementation(libs.material)                           // Added to fix "Theme.MaterialComponents" not found

    // Compose BOM — controls all compose/* versions from composeBom = "2024.09.00"
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // ── Extra dependencies for Intercom features ─────────────────────────────

    // Lifecycle ViewModel (same family as your lifecycleRuntimeKtx 2.6.1)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Navigation for Compose
    implementation(libs.androidx.navigation.compose)

    // Firebase BOM — manages all Firebase versions automatically
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)   // WebRTC signaling
    implementation(libs.firebase.auth)        // anonymous session

    // WebRTC — peer-to-peer voice
    implementation(libs.stream.webrtc)

    // Coroutines (aligned with Kotlin 2.0.21)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // ── Testing — using your exact catalog versions ──────────────────────────
    testImplementation(libs.junit)                           // 4.13.2
    androidTestImplementation(libs.androidx.junit)           // 1.1.5
    androidTestImplementation(libs.androidx.espresso.core)   // 3.5.1
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}