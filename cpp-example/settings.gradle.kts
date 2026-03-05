pluginManagement {
    // Pull the ktox-cpp plugin from the shared build-logic build without
    // publishing it.  See ../build-logic/settings.gradle.kts for details.
    includeBuild("../build-logic")
}

rootProject.name = "ktox-cpp-example"
