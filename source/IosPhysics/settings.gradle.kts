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
        mavenCentral()
        // Xposed API (если недоступен — см. README, вариант с app/libs/api-82.jar)
        maven("https://api.xposed.info/")
    }
}
rootProject.name = "IosPhysics"
include(":app")
