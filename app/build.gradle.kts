plugins {
    id("com.android.application")
}

android {
    namespace = "com.clipverse.geckotest"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.clipverse.geckotest"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }

    // one APK per phone type: arm64 for real phones, x86_64 for the emulator
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    // store the engine's native files compressed: a much smaller APK to download
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    // Firefox's engine (release channel, newest version)
    implementation("org.mozilla.geckoview:geckoview:+")
}

// This Gradle plugin knows Android 36 at most; the app is compiled against Android 37 (installed in CI),
// so the check that GeckoView asks for 37 is turned off.
tasks.matching { it.name.startsWith("check") && it.name.endsWith("AarMetadata") }.configureEach { enabled = false }
