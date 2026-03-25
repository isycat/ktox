pluginManagement {
    // Pull Kotlin and the ktox plugin suite from the parent ktox multi-project
    // build rather than from Maven Central so that everything resolves to the
    // local sources during development.
    includeBuild("..")
    val kotlinVersion: String by settings
    plugins {
        kotlin("jvm") version kotlinVersion
        id("com.isycat.maven-central-publisher") version "1.0.0"
    }
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

// Include the parent build for dependency substitution so that
// `compileOnly("com.isycat:ktox-annotations")` and
// `implementation("com.isycat.dota:lua-types:...")` resolve correctly.
includeBuild("..")

rootProject.name = "ktox-dota-lib"
