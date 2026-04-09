group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    id("com.isycat.ktox.lua")
    id("com.isycat.ktox.js")
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-dota-lib"
    name = "ktox Dota library"
    description = "Opinionated Kotlin definitions with auto-transpiled Lua & JS sources for use with ktox-dota projects"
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
    compileOnly("com.isycat:ktox-js")
    // Provides GameEvent, EventKey, listenToGameEvent and other Dota VScript types.
    implementation("com.isycat.dota:lua-types:${properties["dotaLuaTypesVersion"]}")
    // Provides Panel, DollarStatic and other Dota 2 Panorama JS types.
    compileOnly("com.isycat.dota:panorama-types:${properties["dotaPanoramaTypesVersion"]}")
    compileOnly("com.isycat.ktox:panorama-layout-kts:${properties["dotaPanoramaTypesVersion"]}")
}

kotlinToLua {
    // Strip packages that map to global Lua APIs — no require() should be emitted for them.
    skipRequirePackages =
        setOf(
            "com.isycat.dota.lua",
            "com.isycat.ktox.",
        )
}

kotlinToJs {
    // Strip packages that map to global Panorama JS APIs — no import() should be emitted.
    skipImportPackages.addAll(
        "com.isycat.dota.panorama.",
    )
    // Strip the full package prefix so PanoramaPanel.js lands at the root of the
    // output directory (alongside other Panorama scripts) rather than in a deeply
    // nested path that Panorama's script loader cannot find.
    rootNamespace.set("com.isycat.ktox.dota.lib.panorama")
}

kotlin {
    jvmToolchain(21)
}
