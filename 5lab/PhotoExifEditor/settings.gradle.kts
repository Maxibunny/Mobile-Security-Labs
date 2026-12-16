// Репозитории плагинов Gradle.
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
// Зависимости приложения берутся из Google Maven и Maven Central.
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
// Один модуль приложения.
rootProject.name = "PhotoExifEditor"
include(":app")
