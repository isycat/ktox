import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask

plugins {
    kotlin("jvm") version "2.3.10"
    id("com.isycat.ktox-panorama")
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("com.isycat:ktox-js")
}

ktoxPanorama {
    rootNamespace = "com.isycat.dotaaddon.panorama"
}

// ── Speed benchmark instrumentation ──────────────────────────────────────────
// Prints elapsed milliseconds after every transpileKotlinToV8Js execution.
// Run once to measure a full build, then touch a source file and run again
// to measure the incremental hot path.
//
//   Full rebuild:          ./gradlew :panorama:transpileKotlinToV8Js --rerun-tasks
//   Incremental rebuild:   touch src/main/kotlin/.../PanoramaInit.kt
//                          ./gradlew :panorama:transpileKotlinToV8Js
tasks.withType<TranspileKotlinToJsTask>().configureEach {
    var startMs = 0L
    doFirst { startMs = System.currentTimeMillis() }
    doLast {
        val elapsedMs = System.currentTimeMillis() - startMs
        logger.lifecycle("[ktox benchmark] transpileKotlinToV8Js: ${elapsedMs}ms")
    }
}
