pluginManagement {
    includeBuild("..")
}

// Also include the ktox build for regular dependency substitution so that
// `compileOnly("com.isycat:ktox-lua")` resolves to the local project rather
// than attempting to fetch a published artifact from Maven Central.
includeBuild("..")

rootProject.name = "ktox-dota-lua-example"
