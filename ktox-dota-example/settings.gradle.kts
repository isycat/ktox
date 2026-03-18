pluginManagement {
    includeBuild("..")
}

// Include the ktox build for dependency substitution so that plugin and library
// dependencies resolve to local projects rather than published Maven artifacts.
includeBuild("..")

rootProject.name = "ktox-dota-example"

include(":lua")
include(":panorama")
