pluginManagement {
    // The installed AGP bundles an R8 older than Kotlin 2.3's supported 9.x floor.
    // Override it only for the explicit minification experiment.
    buildscript {
        repositories { google() }
        dependencies {
            if (gradle.startParameter.projectProperties["swifflePreviewMinify"] == "true") {
                classpath("com.android.tools:r8:9.0.32")
            }
        }
    }
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "Swiffle"
include(":app")
