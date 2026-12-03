pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Same Maven Central artifacts, via Google's documented HTTPS mirror.
        // Restrict the alternate endpoint to Shizuku modules.
        maven {
            name = "GoogleMavenCentralShizuku"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            content { includeGroup("dev.rikka.shizuku") }
        }
        mavenCentral()
    }
}
rootProject.name = "HydraAssistant"
include(":app")
