pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

includeBuild("build-logic")

rootProject.name = "ktox"

include("ktox-core")
include("ktox-lua")
include("ktox-cpp")
include("ktox-annotations")
