pluginManagement {
    includeBuild("..")
    // Pick up the Kotlin version defined in gradle.properties so that all
    // subprojects use the same version without repeating it in each build file.
    val kotlinVersion: String by settings
    plugins {
        kotlin("jvm") version kotlinVersion
    }
}

// Include the ktox build for dependency substitution so that plugin and library
// dependencies resolve to local projects rather than published Maven artifacts.
includeBuild("..")

rootProject.name = "ktox-dota-example"

include(":lua")
include(":panorama")
