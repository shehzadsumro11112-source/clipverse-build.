import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// VEXORA Creative Studio: the editor as its own app (package com.vexora.studio), built from this same code.
// Build it with  -Pvexora  (e.g. gradle assembleLocal -Pvexora / bundleRelease -Pvexora). Without it: ClipVerse, unchanged.
val vexora = (project.findProperty("vexora") as String?)?.let { it != "false" } ?: (System.getenv("VEXORA") == "1")

// ClipVerse uses the google-services plugin. VEXORA reads its Firebase values itself (below), so its
// test copy and release build do not need a google-services.json entry for its package.
if (!vexora) apply(plugin = "com.google.gms.google-services")

/** Firebase values for VEXORA: from app/vexora-google-services.json (Firebase console > add Android app
 *  com.vexora.studio > download), else the ClipVerse ones (same project: login and data work, Google
 *  sign-in needs VEXORA's own entry with its SHA-1). */
fun vexoraFirebase(): Map<String, String> {
    val own = file("vexora-google-services.json")
    val f = if (own.exists()) own else file("google-services.json")
    if (!f.exists()) return emptyMap()
    @Suppress("UNCHECKED_CAST")
    val root = groovy.json.JsonSlurper().parse(f) as Map<String, Any?>
    val info = root["project_info"] as Map<String, Any?>
    val clients = root["client"] as List<Map<String, Any?>>
    fun pkg(c: Map<String, Any?>) = ((c["client_info"] as Map<String, Any?>)["android_client_info"] as Map<String, Any?>)["package_name"]
    val c = clients.firstOrNull { pkg(it) == "com.vexora.studio" } ?: clients.first()
    val key = ((c["api_key"] as List<Map<String, Any?>>).first())["current_key"] as String
    val web = (c["oauth_client"] as List<Map<String, Any?>>?)?.firstOrNull { (it["client_type"] as Number?)?.toInt() == 3 }?.get("client_id") as String?
    val m = linkedMapOf(
        "google_app_id" to ((c["client_info"] as Map<String, Any?>)["mobilesdk_app_id"] as String),
        "google_api_key" to key,
        "google_crash_reporting_api_key" to key,
        "gcm_defaultSenderId" to (info["project_number"] as String),
        "project_id" to (info["project_id"] as String)
    )
    (info["storage_bucket"] as String?)?.let { m["google_storage_bucket"] = it }
    web?.let { m["default_web_client_id"] = it }
    return m
}

android {
    // the two neutral test videos of the editor (also used by .github/editor-apk.sh)
    sourceSets["androidTest"].assets.srcDir(rootProject.file(".github/editor"))
    namespace = "com.clipverse.app"
    compileSdk = 36

    defaultConfig {
        // Package name must stay com.clipverse.app: it replaces the live Play Store app.
        applicationId = "com.clipverse.app"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 24
        targetSdk = 36
        // Play Console already has 12 and 13 (used by a draft), so this build is 14. Every new upload needs a HIGHER number.
        versionCode = 95
        versionName = "5.12.0"

        // AdMob. By default the Google TEST ids are used (safe: never counts as a real ad click).
        // For the real ads set ADMOB_APP_ID and ADMOB_INTERSTITIAL_ID in gradle.properties (or as environment variables / GitHub secrets).
        fun adId(name: String, test: String): String =
            (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() } ?: System.getenv(name)?.takeIf { it.isNotBlank() } ?: test
        manifestPlaceholders["admobAppId"] = adId(if (vexora) "VEXORA_ADMOB_APP_ID" else "ADMOB_APP_ID", "ca-app-pub-3940256099942544~3347511713")
        buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"" + (if (vexora) adId("VEXORA_ADMOB_INTERSTITIAL_ID", "ca-app-pub-3940256099942544/1033173712") else adId("ADMOB_INTERSTITIAL_ID", "")) + "\"")
        buildConfigField("boolean", "IS_VEXORA", vexora.toString())
        // feed ads (ClipVerse): banner under the feed, and an interstitial between videos (every 5). The 2nd export ad has
        // its own id if ADMOB_INTERSTITIAL_ID_2 is set (else the first id). Empty = use the first interstitial id.
        buildConfigField("String", "ADMOB_INTERSTITIAL_ID_2", "\"" + adId("ADMOB_INTERSTITIAL_ID_2", "") + "\"")
        buildConfigField("String", "ADMOB_FEED_INTERSTITIAL_ID", "\"" + adId("ADMOB_FEED_INTERSTITIAL_ID", "") + "\"")
        buildConfigField("String", "ADMOB_BANNER_ID", "\"" + adId("ADMOB_BANNER_ID", "ca-app-pub-3940256099942544/9214589741") + "\"")

        if (vexora) {
            applicationId = "com.vexora.studio"
            // its own numbers on Play: every new VEXORA upload needs a higher versionCode
            versionCode = 1
            versionName = "1.0"
            for ((k, v) in vexoraFirebase()) resValue("string", k, v)
        }
    }

    // VEXORA: its own manifest (launcher = VEXORA home, the editor; no ClipVerse feed) and its own name and icon.
    if (vexora) {
        sourceSets.getByName("main").manifest.srcFile("src/vexora/AndroidManifest.xml")
        sourceSets.getByName("debug").res.setSrcDirs(listOf("src/vexora/res", "src/vexoraName/res"))
        sourceSets.getByName("release").res.setSrcDirs(listOf("src/vexora/res", "src/vexoraName/res"))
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
            // shrunk and quick like the Play build, so what works here works there too
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Always Google's own test ads here: this copy is not on Google Play, and AdMob counts real ads in it as an unknown app
            // ("Apps to confirm": com.clipverse.app.test). The Play build (release) has the real ids, see the check at the end of this file.
            manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
            buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"ca-app-pub-3940256099942544/1033173712\"")
            buildConfigField("String", "ADMOB_INTERSTITIAL_ID_2", "\"\"")
            buildConfigField("String", "ADMOB_FEED_INTERSTITIAL_ID", "\"\"")
            buildConfigField("String", "ADMOB_BANNER_ID", "\"ca-app-pub-3940256099942544/9214589741\"")
            matchingFallbacks += listOf("debug")
            // phones only (arm64), so the file is smaller; the check on an emulator needs -PlocalAbi=x86_64
            ndk { abiFilters.clear(); abiFilters += (project.findProperty("localAbi") as String?) ?: "arm64-v8a" }
        }
        if (vexora) sourceSets.getByName("local").res.setSrcDirs(listOf("src/vexora/res", "src/vexoraLocal/res"))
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
    // the camera effects are drawn with real OpenGL on the computer (GlamLookTest)
    testImplementation("net.java.dev.jna:jna:5.14.0")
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
    implementation(libs.play.services.auth)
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
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-video:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation(libs.okhttp)
    // Pro editor drafts (the edit is saved as JSON)
    implementation("com.google.code.gson:gson:2.11.0")
    // Background Remove: on-device person segmentation (the model is bundled, no download, no server)
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
    // Glam Camera / Hide My Face: 468 points of the face, on the phone itself (bundled model; uses the library Background Remove already has)
    implementation("com.google.mlkit:face-mesh-detection:16.0.0-beta3")
    // Catch It: finds the hand in the camera's picture, on the phone (two small models in assets/play, Apache 2.0)
    implementation("com.google.ai.edge.litert:litert:1.4.1")
    // a friend's link (Catch It, One Roof) still works after the app had to be installed first
    implementation("com.android.installreferrer:installreferrer:2.2")
    // one note a day for who was not in the app (the ads library brings the same version along)
    implementation("androidx.work:work-runtime:2.7.0")

    // Hybrid: the web app (other pages) opens full screen through this (Trusted Web Activity).
    implementation(libs.google.androidbrowserhelper)
    implementation(libs.google.play.services.ads)
    implementation(libs.google.ump)
}

// ClipVerse release (Play Store) builds: only with the REAL AdMob ids. The build stops if one is missing
// (test ads in a Play build earn nothing). The local test copy may use Google's test ids.
gradle.taskGraph.whenReady {
    val release = allTasks.any { t -> t.project == project && (t.name == "bundleRelease" || t.name == "assembleRelease") }
    if (release && !vexora) {
        fun real(n: String) = ((project.findProperty(n) as String?)?.takeIf { it.isNotBlank() } ?: System.getenv(n)?.takeIf { it.isNotBlank() })
            ?.takeIf { !it.startsWith("ca-app-pub-3940256099942544") }
        val missing = listOf("ADMOB_APP_ID", "ADMOB_BANNER_ID").filter { real(it) == null }
        if (missing.isNotEmpty()) throw GradleException("Real AdMob ids missing for the Play build: " + missing.joinToString() +
            " (gradle.properties or GitHub Secrets, see ADS-SETUP.txt)")
    }
}
