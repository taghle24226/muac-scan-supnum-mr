plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "mr.supnum.muacscan"
    // AndroidX Compose 1.13 requires compileSdk 37.1 (minor SDK release).
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "mr.supnum.muacscan"
        minSdk = 24 // ARCore minimum (spec §3)
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // offline (default): no INTERNET permission at all. sync: adds INTERNET + WorkManager upload (phase 7).
    flavorDimensions += "network"
    productFlavors {
        create("offline") {
            dimension = "network"
            isDefault = true
            buildConfigField("boolean", "SYNC_AVAILABLE", "false")
        }
        create("sync") {
            dimension = "network"
            applicationIdSuffix = ".sync"
            versionNameSuffix = "-sync"
            buildConfigField("boolean", "SYNC_AVAILABLE", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Model files are already compressed; keep them uncompressed so they can be memory-mapped.
    androidResources {
        noCompress += listOf("tflite", "task", "onnx")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.arcore)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
