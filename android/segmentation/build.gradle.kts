// MobileSAM inference through the ONNX Runtime Java API (T3.5). Pure JVM so it runs in unit tests
// with the desktop ONNX Runtime; the app supplies onnxruntime-android (same API) at runtime.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":core"))
    compileOnly(libs.onnxruntime.jvm)
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.serialization.json)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    // Model files are produced by research/scripts/export_mobilesam_onnx.py into the app assets.
    val models = rootProject.file("app/src/main/assets/models")
    systemProperty("muac.models.dir", models.absolutePath)
    inputs.files(fileTree(models) { include("*.onnx") }).withPropertyName("onnxModels")
    maxHeapSize = "2g"
}
