pluginManagement {
    repositories {
        google()
        // See below; this block is read on its own.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Google's mirror of Maven Central comes first: Central answers 429 Too Many Requests to the shared addresses of
        // the CI runners, sometimes for longer than any retry lasts. What the mirror lacks still comes from Central.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "Sonora"
include(":shared", ":androidApp")
