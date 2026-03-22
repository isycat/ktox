plugins {
    kotlin("jvm") version "2.3.10"
    id("com.isycat.ktox.lua")
}

repositories {
    mavenCentral()
}

dependencies {
    val dotaLuaTypesVersion: String by project
    implementation("com.isycat.dota:lua-types:$dotaLuaTypesVersion")
    implementation("com.isycat:ktox-annotations:0.1.0")
    compileOnly("com.isycat:ktox-lua")
}

kotlinToLua {
    // Strip "com.isycat.dota" from all paths so generated Lua sits at the project root
    rootNamespace = "com.isycat.dota"
    // Entry point executed by `./gradlew runLua`
    luaEntryPoint = "Main.lua"
    // Output directory for generated Lua (committed to source control)
    outputDirectory = layout.projectDirectory.dir("outputDir/vscripts")
    skipRequirePackages =
        setOf(
            "com.isycat.dota.lua",
        )
}
