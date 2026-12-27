plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "ru.spbpu.fanet.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.spbpu.fanet.app"
        minSdk = 26          // Android 8.0
        targetSdk = 33   // 34+ требует foregroundServiceType, которого нет в aapt для API 23
        versionCode = 145
        versionName = "1.1.0"
    }

    buildTypes {
        // Для измерений нужна release-сборка (в debug-сборке ART выполняет код медленнее).
        // Подписывается отладочным ключом, чтобы ставить её без настройки подписи.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets["main"].java.srcDirs("src/main/kotlin")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))
}
