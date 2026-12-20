import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Reine Kotlin-Logik ohne Android-Bezug: wird von der App und vom Server genutzt.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Datenformat der Server-API (gemeinsam für App und Server)
    api("org.jetbrains.kotlinx:kotlinx-serialization-core:1.7.3")
    testImplementation("junit:junit:4.13.2")
}
