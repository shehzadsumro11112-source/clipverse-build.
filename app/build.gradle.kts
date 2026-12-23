import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Upload key from GitHub Secrets (written by CI into keystore.properties); without it a debug key is used
val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.desk.browser"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.rayanbrowser.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 32
        versionName = "3.3.0"
    }

    signingConfigs {
        if (!signing.isEmpty) create("upload") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (!signing.isEmpty) signingConfig = signingConfigs.getByName("upload")
        }
        // Test copy built without the store key (no GitHub needed): installs NEXT TO the real browser
        create("local") {
            initWith(getByName("release"))
            applicationIdSuffix = ".test"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // the engine's native files stored compressed: a smaller download
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    // one APK per phone type (arm64 for phones, x86_64 for the emulator); the Play Store bundle has them all
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.recyclerview:recyclerview:1.1.0")
    implementation("com.google.android.material:material:1.12.0")
    // QR codes: Google's scanner screen from Play services (no camera permission needed in the app)
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // AdMob banners on the Rayan Search page, and the consent form where the law needs it
    implementation("com.google.android.gms:play-services-ads:25.6.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    // Firefox's engine (release channel, newest version)
    implementation("org.mozilla.geckoview:geckoview:+")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// This Gradle plugin knows Android 36 at most; the app is compiled against Android 37 (installed in CI),
// which GeckoView asks for, so that check is turned off.
tasks.matching { it.name.startsWith("check") && it.name.endsWith("AarMetadata") }.configureEach { enabled = false }
