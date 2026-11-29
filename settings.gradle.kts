pluginManagement {
    repositories {
        // Resolve the pinned Hilt plugin and its parent POM from the existing
        // Google Cloud-hosted Central mirror before the rate-limited CDN.
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2") {
            content {
                includeGroup("com.google.dagger")
                includeGroup("com.google.dagger.hilt.android")
                includeModule("org.sonatype.oss", "oss-parent")
            }
        }
        // Keep the official Central alternative restricted to Dagger.
        maven(url = "https://repo1.maven.org/maven2") {
            content {
                includeGroup("com.google.dagger")
                includeGroup("com.google.dagger.hilt.android")
            }
        }
        mavenCentral()
        google()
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
        google()
        // Resolve the Hilt parent metadata from the same existing mirror.
        // Keep Robolectric and JetBrains Compose mirror scopes unchanged.
        maven(url = "https://maven-central.storage-download.googleapis.com/maven2") {
            content {
                includeGroup("com.google.dagger")
                includeModule("org.sonatype.oss", "oss-parent")
                includeGroup("org.robolectric")
                includeGroupByRegex("org[.]jetbrains[.]compose[.].*")
            }
        }
        maven(url = "https://repo1.maven.org/maven2") {
            content {
                includeGroup("com.google.dagger")
                includeGroupByRegex("org[.]jetbrains[.]compose[.].*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "EBookReader"
include(":app")
include(":benchmark")
include(":third_party:subsampling-scale-image-view")

include(":third_party:backdrop")
include(":third_party:word-converters")
