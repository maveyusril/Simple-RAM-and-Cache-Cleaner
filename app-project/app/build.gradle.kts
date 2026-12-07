plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "android.gamespace"
    compileSdk = 34

    defaultConfig {
        applicationId = "android.gamespace"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "2.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Module APK only needs to be installable; debug key is fine for a priv-app.
            signingConfig = signingConfigs.getByName("debug")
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

dependencies {
    // Material Design 3 for the app UI (the in-game overlay stays plain framework views)
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
