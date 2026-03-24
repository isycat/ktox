pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "ktox"

include("ktox-core")
include("ktox-lua")
include("ktox-cpp")
include("ktox-js")
include("ktox-annotations")
include("ktox-panorama")
include("ktox-dota")
include("ktox-dota-lib")
