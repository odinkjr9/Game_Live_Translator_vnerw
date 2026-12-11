plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.falah.gametranslator"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.falah.gametranslator.v73"
        minSdk = 29
        targetSdk = 35
        versionCode = 87
        versionName = "8.7-DualMic-DualDir"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ""
            versionNameSuffix = "-debug"
        }
    }

    androidResources {
        noCompress += listOf("mdl", "fst", "conf", "int", "stats", "dubm", "ie", "mat")
    }

    packaging {
        jniLibs {
            pickFirsts += listOf("**/libjnidispatch.so", "**/libvosk.so")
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
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("com.google.mlkit:translate:17.0.3")
}
