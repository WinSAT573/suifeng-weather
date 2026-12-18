pluginManagement {
    repositories {
        // Local seeded repository first so builds also work offline /
        // behind restricted networks; remote repos remain as fallback.
        maven { url = uri(".local-maven") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri(".local-maven") }
        google()
        mavenCentral()
    }
}
rootProject.name = "weather-app"
include(":app")
