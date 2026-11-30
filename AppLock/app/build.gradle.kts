plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Optional own signing key (so that updates install over the previous build).
// Without these variables the release APK is signed with the auto-generated debug key.
val ownKeystore: String? = System.getenv("APPLOCK_KEYSTORE")

android {
    namespace = "com.minimal.applock"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.minimal.applock"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        if (ownKeystore != null) {
            create("own") {
                storeFile = file(ownKeystore)
                storePassword = System.getenv("APPLOCK_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("APPLOCK_KEY_ALIAS")
                keyPassword = System.getenv("APPLOCK_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Non-debuggable (so `adb run-as` cannot read the private data), shrunk, tiny.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (ownKeystore != null) {
                signingConfigs.getByName("own")
            } else {
                signingConfigs.getByName("debug")
            }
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
    // Intentionally no runtime dependencies: plain framework APIs only.
    testImplementation("junit:junit:4.13.2")
}
