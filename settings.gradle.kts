pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "fanet-ke"

// :core — криптографическое ядро, протоколы, калибровки и модель (Kotlin/JVM).
// :app  — Android-приложение.
include(":core")
include(":app")
