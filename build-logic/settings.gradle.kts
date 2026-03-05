pluginManagement {
    // Kotlin plugin version applied to all sub-projects in this build-logic
    // composite (ktox-core, ktox-lua, ktox-cpp, ktox-annotations).
    plugins {
        kotlin("jvm") version "2.1.21"
    }
    repositories {
        gradlePluginPortal()
    }
}

// Shared plugin-management build used by both example/ and cpp-example/.
// Both examples declare `pluginManagement { includeBuild("../build-logic") }` in
// their own settings.gradle.kts.  Because they reference the SAME build-logic
// directory, Gradle deduplicates the included build and both projects can
// resolve their respective ktox plugins (com.isycat.ktox.lua and
// com.isycat.ktox.cpp) from this single composite without back-reference
// conflicts.

rootProject.name = "build-logic"

// Map the plugin-module sub-projects to their actual directories.
// These directories are the same ones included as subprojects in the root
// build, but they live in a different build context here (build-logic), so
// there is no project-name clash with the root build.
include("ktox-annotations")
include("ktox-core")
include("ktox-lua")
include("ktox-cpp")

project(":ktox-annotations").projectDir = file("../ktox-annotations")
project(":ktox-core").projectDir     = file("../ktox-core")
project(":ktox-lua").projectDir      = file("../ktox-lua")
project(":ktox-cpp").projectDir      = file("../ktox-cpp")
