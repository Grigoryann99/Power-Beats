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
        maven {
            url = uri("vendor/maven")
            content { includeGroup("com.alphacephei"); includeGroup("net.java.dev.jna") }
            metadataSources { mavenPom(); artifact(); ignoreGradleMetadataRedirection() }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "PowerBeats"

include(":app")
include(":core-jni")
include(":core-storage")
include(":core-media")
include(":core-ui")
include(":feature-timeline")
include(":feature-graph")
include(":feature-color")
include(":feature-export")
include(":feature-projects")
include(":feature-editor")
