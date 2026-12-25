pluginManagement {
    repositories {
        // Google's copy of Maven Central comes first: Maven Central limits downloads per address, and
        // on shared build servers such as Render's it answers "429 Too Many Requests".
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
    }
}

plugins {
    // Downloads a matching JDK automatically if Java 21 isn't installed.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "saferoute-backend"
