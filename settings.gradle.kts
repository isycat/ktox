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

// ktox-dota-lib stays as its own build because it applies local ktox Gradle
// plugins. Expose it through the root composite build so root invocations like
// `:ktox-dota-lib:publishAllPublicationsToSonatypeCentralRepository` work.
includeBuild("ktox-dota-lib")
