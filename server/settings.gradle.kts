// Eigener Gradle-Build für den Server, damit er ohne Android-SDK baut (Docker, CI).
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "kochbuch-server"

// Gemeinsame Logik (Zutaten, Nährwerte, Einkaufsliste) aus ../core mitbauen
include(":core")
project(":core").projectDir = file("../core")
