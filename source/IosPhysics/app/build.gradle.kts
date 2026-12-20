plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.iosphysics"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.iosphysics"
        minSdk = 33              // RuntimeShader/AGSL требует API 33+
        targetSdk = 34
        versionCode = 2
        versionName = "0.2"
        ndk { abiFilters += "arm64-v8a" }   // POCO F7: только arm64, меньше APK
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets["main"].java.srcDir("src/main/kotlin")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    // Вариант без maven-репозитория: положите api-82.jar в app/libs и замените строку выше на
    // compileOnly(files("libs/api-82.jar"))
    implementation("org.luckypray:dexkit:2.0.3")   // проверьте актуальную 2.0.x на GitHub LuckyPray/DexKit
}
