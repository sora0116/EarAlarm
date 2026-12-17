plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.earalarm"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.earalarm"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    // 毎回同じキーで署名しないと、端末上のアプリを上書き更新できない
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("signing.keystore")
            storePassword = "android"
            keyAlias = "earalarm"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // アプリ内で言語を切り替えるので、App Bundle でも全言語を含める
    bundle {
        language {
            enableSplit = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
