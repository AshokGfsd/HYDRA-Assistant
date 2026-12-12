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
        // Everything else from Maven Central also goes through the mirror first: CI runners are
        // rate-limited (HTTP 429) by repo.maven.apache.org for large test jars such as Robolectric.
        maven {
            name = "GoogleMavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}
rootProject.name = "HydraAssistant"
include(":app")
