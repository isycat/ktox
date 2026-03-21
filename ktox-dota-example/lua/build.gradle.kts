import com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask

plugins {
    kotlin("jvm") version "2.3.10"
    id("com.isycat.ktox-lua")
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("com.isycat.dota:lua-types:0.0.12")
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

// ── Speed benchmark instrumentation ──────────────────────────────────────────
// Prints elapsed milliseconds after every transpileKotlinToLua execution.
// Run once to measure a full build, then touch a source file and run again
// to measure the incremental hot path.
//
//   Full rebuild:          ./gradlew :lua:transpileKotlinToLua --rerun-tasks
//   Incremental rebuild:   touch src/main/kotlin/.../Main.kt
//                          ./gradlew :lua:transpileKotlinToLua
tasks.withType<TranspileKotlinToLuaTask>().configureEach {
    var startMs = 0L
    doFirst { startMs = System.currentTimeMillis() }
    doLast {
        val elapsedMs = System.currentTimeMillis() - startMs
        logger.lifecycle("[ktox benchmark] transpileKotlinToLua: ${elapsedMs}ms")
    }
}
