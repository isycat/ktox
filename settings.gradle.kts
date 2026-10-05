pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "ktox"

include("ktox-core")
include("ktox-runtime")
include("ktox-lua")
include("ktox-cpp")
include("ktox-js")
include("ktox-annotations")
include("ktox-panorama")
include("ktox-conformance")
