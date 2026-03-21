plugins {
    kotlin("jvm")
    id("com.isycat.ktox-lua")
}

dependencies {
    val dotaTypesVersion: String by project
    implementation("com.isycat.dota:lua-types:$dotaTypesVersion")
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
