rootProject.name = "AdultAristocrat"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":composeApp")
// Маленькое приложение для телефона: загрузить архив проекта в репозиторий GitHub
include(":uploader")
