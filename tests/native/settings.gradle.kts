pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("androidx\\..*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\.(android|mlkit|firebase|testing).*")
            }
        }
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../../miaoji/gradle/libs.versions.toml")) }
    }
}
rootProject.name = "miaoji-ui-tests"
