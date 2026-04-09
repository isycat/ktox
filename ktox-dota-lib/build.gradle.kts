group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    id("com.isycat.ktox.lua")
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-dota-lib"
    name = "ktox Dota library"
    description = "Opinionated Kotlin definitions with auto-transpiled Lua sources for the ktox Dota library"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-dota-lib/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("com.isycat:ktox-annotations")
    compileOnly("com.isycat:ktox-lua")
    // Provides GameEvent, EventKey, listenToGameEvent and other Dota VScript types.
    implementation("com.isycat.dota:lua-types:${properties["dotaLuaTypesVersion"]}")
}

kotlinToLua {
    // Strip packages that map to global Lua APIs — no require() should be emitted for them.
    skipRequirePackages =
        setOf(
            "com.isycat.dota.lua",
            "com.isycat.ktox.",
        )
}

kotlin {
    jvmToolchain(21)
}
