plugins {
    kotlin("jvm") version "2.3.10"
    id("com.isycat.ktox-lua")
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("com.isycat.dota:lua-types:0.0.9")
    implementation("com.isycat:ktox-annotations:0.1.0")
    compileOnly("com.isycat:ktox-lua")
}

kotlinToLua {
    rootNamespace = "com.isycat.dotaaddon"
    luaEntryPoint = "Main.lua"
    skipRequirePackages =
        setOf(
            "com.isycat.dota.lua",
        )
}
