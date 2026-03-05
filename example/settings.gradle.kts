pluginManagement {
    // Pull the ktox-lua plugin from the shared build-logic build without
    // publishing it.  build-logic re-exports all ktox plugin sub-projects so
    // that both example/ and cpp-example/ can be included in the root
    // composite simultaneously without back-reference conflicts.
    includeBuild("../build-logic")
}

rootProject.name = "ktox-lua-example"
