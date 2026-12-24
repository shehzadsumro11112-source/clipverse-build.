pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Robolectric's large Android jars: Google's copy of Maven Central (Maven Central limits them per address)
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            content { includeGroup("org.robolectric"); includeGroup("net.java.dev.jna") }
        }
        mavenCentral()
    }
}
rootProject.name = "ClipVerse"
include(":app")
