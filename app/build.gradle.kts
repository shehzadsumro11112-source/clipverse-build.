import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
}

android {
    namespace = "com.clipverse.app"
    compileSdk = 36

    defaultConfig {
        // Package name must stay com.clipverse.app: it replaces the live Play Store app.
        applicationId = "com.clipverse.app"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 24
        targetSdk = 36
        // Play Console already has 12 and 13 (used by a draft), so this build is 14. Every new upload needs a HIGHER number.
        versionCode = 75
        versionName = "4.9"

        // AdMob. By default the Google TEST ids are used (safe: never counts as a real ad click).
        // For the real ads set ADMOB_APP_ID and ADMOB_INTERSTITIAL_ID in gradle.properties (or as environment variables / GitHub secrets).
        fun adId(name: String, test: String): String =
            (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() } ?: System.getenv(name)?.takeIf { it.isNotBlank() } ?: test
        manifestPlaceholders["admobAppId"] = adId("ADMOB_APP_ID", "ca-app-pub-3940256099942544~3347511713")
        buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"" + adId("ADMOB_INTERSTITIAL_ID", "ca-app-pub-3940256099942544/1033173712") + "\"")
    }

    // Release signing: put your keystore details in keystore.properties (see keystore.properties.example).
    // The file is NOT part of the project and NEVER goes into code or chat.
    val keystoreFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties()
    if (keystoreFile.exists()) keystoreProps.load(FileInputStream(keystoreFile))

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystoreFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
        // Test copy built without the store key (no GitHub needed): installs NEXT TO the real app as "ClipVerse Test".
        // Google sign-in does not work in it (its key is not registered); the editor and everything else does.
        create("local") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".test"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
            // phones only (arm64), so the file is smaller
            ndk { abiFilters += listOf("arm64-v8a") }
        }
        debug {
            // Same key as release (from GitHub Secrets) so "Continue with Google" works in test APKs too:
            // Google sign-in only accepts keys whose SHA-1 is registered in Firebase; the runner's random debug key never is.
            if (keystoreFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    // Robolectric: Android code tested on the computer, without a phone or emulator (gradle testLocalUnitTest)
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                // Robolectric downloads its Android jars itself: the same Google copy of Maven Central
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
                it.systemProperty("robolectric.dependency.repo.id", "google-maven-central")
            }
        }
    }

    lint {
        // a lint warning must never stop a release build
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    // the Pro editor uses many icons
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Slice 1B: Firebase login + Google sign-in (Credential Manager) + profile photo
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    // Push notifications
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.google.googleid)
    implementation(libs.coil.compose)
    // Pro editor: video-frame thumbnails on the timeline
    implementation(libs.coil.video)

    // Slice 1C: native video player (Media3 ExoPlayer)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)

    // Slice 1D: upload (trim/compress with Media3 Transformer, resumable upload to Bunny with OkHttp)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    // in-app camera (Record a video): preview + video recording with pause / resume
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-video:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation(libs.okhttp)
    // Pro editor drafts (the edit is saved as JSON)
    implementation("com.google.code.gson:gson:2.11.0")
    // Background Remove: on-device person segmentation (the model is bundled, no download, no server)
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")

    // Hybrid: the web app (other pages) opens full screen through this (Trusted Web Activity).
    implementation(libs.google.androidbrowserhelper)
    implementation(libs.google.play.services.ads)
}
