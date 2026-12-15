import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

ksp {
    // Room schema history: needed to write and test future migrations (T5.4).
    arg("room.schemaLocation", "$projectDir/schemas")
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
        // Every ARCore Depth API phone is 64-bit ARM: shipping one ABI keeps the APK under 80 MB (§3).
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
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
            // HTTPS only: cleartext forbidden by the network security config (src/sync/res/xml).
            applicationIdSuffix = ".sync"
            versionNameSuffix = "-sync"
            buildConfigField("boolean", "SYNC_AVAILABLE", "true")
        }
    }

    // T9.1 — release key kept OUTSIDE the repository (§9 T9.1). Properties file:
    // $MUAC_KEYSTORE_PROPERTIES or ~/.muac-scan/keystore.properties (see android/scripts/create_release_key.sh).
    // Without it, release APKs are built unsigned and must be signed before distribution.
    val keystoreProps = (System.getenv("MUAC_KEYSTORE_PROPERTIES")?.let(::File)
        ?: File(System.getProperty("user.home"), ".muac-scan/keystore.properties"))
        .takeIf { it.isFile }
        ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
    signingConfigs {
        if (keystoreProps != null) {
            create("release") {
                storeFile = File(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // Room schemas are read by MigrationTest (instrumented).
    sourceSets.getByName("androidTest").assets.directories.add("$projectDir/schemas")
    // MobileSAM parity on device (SamParityInstrumentedTest): same reference images as the JVM, iOS and Python tests.
    sourceSets.getByName("androidTest").assets.directories.add("$rootDir/segmentation/src/test/resources")

    // The interface language is chosen inside the app (§2.7): every language must ship in the base.
    bundle {
        language {
            enableSplit = false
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

    packaging {
        // Compress native libraries inside the APK (smaller download; extracted at install).
        jniLibs.useLegacyPackaging = true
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
    implementation(libs.androidx.navigation.compose)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.room.testing)
    constraints {
        // room-testing needs kotlinx-serialization ≥ 1.8; the app otherwise resolves 1.7.3
        // transitively, and the test classpath is pinned to the app's versions.
        implementation(libs.kotlinx.serialization.core)
    }
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(project(":segmentation"))
    // WorkManager only in the sync flavor: the offline APK contains no network code (§0 rule 2).
    "syncImplementation"(libs.androidx.work.runtime.ktx)
    testImplementation(libs.junit4)
    implementation(libs.arcore)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite.ktx)
    implementation(libs.mediapipe.tasks.vision)
    implementation(libs.onnxruntime.android)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// ---------------------------------------------------------------------------------------------
// T3.1 — Model files. Downloaded at BUILD time only (never at run time, §0 rule 2), not committed.
// MobileSAM ONNX files are produced by research/scripts/export_mobilesam_onnx.py.
// ---------------------------------------------------------------------------------------------
val modelsDir = layout.projectDirectory.dir("src/main/assets/models")
val downloadableModels = mapOf(
    "pose_landmarker_full.task" to
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/latest/pose_landmarker_full.task",
    "selfie_multiclass_256x256.tflite" to
        "https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/latest/selfie_multiclass_256x256.tflite",
)

val downloadModels by tasks.registering {
    description = "Downloads the MediaPipe models into assets/models if missing (T3.1)."
    group = "muac"
    outputs.files(downloadableModels.keys.map { modelsDir.file(it) })
    doLast {
        downloadableModels.forEach { (name, url) ->
            val f = modelsDir.file(name).asFile
            if (!f.exists() || f.length() == 0L) {
                f.parentFile.mkdirs()
                logger.lifecycle("Downloading $name")
                val tmp = File(f.parentFile, "$name.part")
                uri(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                check(tmp.renameTo(f)) { "could not write $f" }
            }
        }
    }
}

val checkModels by tasks.registering {
    description = "Fails with instructions if a model file is missing (T3.1)."
    group = "muac"
    dependsOn(downloadModels)
    val required = listOf("mobile_sam_encoder.onnx", "mobile_sam_decoder.onnx") + downloadableModels.keys
    doLast {
        val missing = required.filter { !modelsDir.file(it).asFile.exists() }
        check(missing.isEmpty()) {
            "Missing model files in app/src/main/assets/models: $missing\n" +
                "Generate MobileSAM ONNX with:\n" +
                "  python research/scripts/export_mobilesam_onnx.py --weights research/models/mobile_sam.pt " +
                "--out android/app/src/main/assets/models\n(see README, section Modèles)"
        }
    }
}

tasks.named("preBuild") { dependsOn(checkModels) }

// §0 rule 2 guard (all variants): ONNX Runtime's telemetry auto-start provider must stay removed.
listOf("OfflineDebug", "OfflineRelease", "SyncDebug", "SyncRelease").forEach { v ->
    tasks.matching { it.name == "process${v}Manifest" }.configureEach {
        doLast {
            val dir = v.replaceFirstChar { it.lowercase() }
            fileTree(layout.buildDirectory.dir("intermediates/merged_manifests/$dir")) { include("**/AndroidManifest.xml") }.files.forEach { f ->
                val text = f.readText()
                listOf(
                    "ai.onnxruntime.TelemetryInitializer",
                    "datatransport.runtime.backends.TransportBackendDiscovery",
                    "datatransport.runtime.scheduling.jobscheduling.JobInfoSchedulerService",
                    "datatransport.runtime.scheduling.jobscheduling.AlarmManagerSchedulerBroadcastReceiver",
                ).forEach { c -> check(!text.contains(c)) { "telemetry component $c is back in $f" } }
            }
        }
    }
}

// §0 rule 2 / §4.3 guard: the offline flavor must never declare network permissions, even if a
// new dependency adds them (ONNX Runtime and MediaPipe's datatransport already do).
listOf("Debug", "Release").forEach { type ->
    tasks.matching { it.name == "processOffline${type}Manifest" }.configureEach {
        doLast {
            val merged = fileTree(layout.buildDirectory.dir("intermediates/merged_manifests/offline$type")) {
                include("**/AndroidManifest.xml")
            }.files
            check(merged.isNotEmpty()) { "offline $type merged manifest not found" }
            merged.forEach { f ->
                val forbidden = listOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE")
                    .filter { f.readText().contains("\"$it\"") }
                check(forbidden.isEmpty()) { "offline flavor must not declare $forbidden (${f.path})" }
            }
        }
    }
}
