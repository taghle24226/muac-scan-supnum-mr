plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kover)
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
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.serialization.json)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    // ./gradlew :core:test -Pmuac.writeFixtures=true regenerates cross-language fixtures.
    systemProperty("muac.writeFixtures", providers.gradleProperty("muac.writeFixtures").getOrElse("false"))
}

kover {
    reports {
        verify {
            rule {
                minBound(80)
            }
        }
    }
}
