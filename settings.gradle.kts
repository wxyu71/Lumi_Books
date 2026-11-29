pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com[.]android.*")
                includeGroupByRegex("com[.]google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Resolve the complete Central graph (including parent POMs and BOMs)
        // through Google's existing Maven Central mirror, not one group at a time.
        // The Foojay plugin is distributed by the Gradle Plugin Portal.
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2") {
            content { excludeGroupByRegex("org[.]gradle[.]toolchains([.].*)?") }
        }
        mavenCentral {
            content { excludeGroupByRegex("org[.]gradle[.]toolchains([.].*)?") }
        }
        gradlePluginPortal()
    }
    // Bypass intermittent Hilt plugin-marker lookup by resolving its
    // published implementation artifact directly. Keep version pinned.
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "com.google.dagger.hilt.android" && requested.version != null) {
                useModule("com.google.dagger:hilt-android-gradle-plugin:${requested.version}")
            }
        }
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com[.]android.*")
                includeGroupByRegex("com[.]google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Same complete Central mirror for application and test dependencies.
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}

rootProject.name = "EBookReader"
include(":app")
include(":benchmark")
include(":third_party:subsampling-scale-image-view")

include(":third_party:backdrop")
include(":third_party:word-converters")
