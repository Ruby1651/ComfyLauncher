plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.comfy.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.comfy.launcher"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "V12"
    }

    // Khóa ký cố định để các bản V2, V3… cài đè lên được mà không mất bố cục.
    signingConfigs {
        create("comfy") {
            storeFile = file("comfy-key.jks")
            storePassword = "comfy123"
            keyAlias = "comfy"
            keyPassword = "comfy123"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("comfy")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("comfy")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
}
