package com.isycat.ktox.js

import java.io.File

/**
 * The shipped runtime, for tests that EXECUTE emitted JS.
 *
 * Emitted output calls `ktox_*` helpers by bare name, so a harness that runs it has to provide the
 * same runtime the transpile task copies beside the output. Read from the jar, never re-implemented
 * here: a test carrying its own copy of a helper is a test that passes while the shipped one is
 * broken.
 */
object KtoxJsRuntime {
    /** The target-agnostic runtime — see `ktox_lib.js` — and the runtime library written in Kotlin, in load order. */
    val lib: String by lazy { libFile + "\n" + library }

    /** `ktox_lib.js` alone. */
    val libFile: String by lazy { read("ktox_lib.js") }

    /** The runtime library written in Kotlin, as a build deploys it ([KotlinToJsTranspiler.runtimeLibraryFiles]). */
    val library: String by lazy { KotlinToJsTranspiler.runtimeLibraryFiles.values.joinToString("\n") }

    /** The panorama half: panels, grafting, the view proxy. Needs [lib] loaded first. */
    val panorama: String by lazy { read("ktox_panorama.js") }

    /** Both, in load order — what a panorama page has in scope. */
    val all: String by lazy { lib + "\n" + panorama }

    /**
     * Writes the runtime beside an emitted ESM/CommonJS file so its `import "./ktox_lib.js"` and the runtime library's
     * imports resolve. A module target names the runtime rather than assuming it is already loaded.
     */
    fun installBeside(directory: File) {
        File(directory, "ktox_lib.js").writeText(libFile)
        for ((path, text) in KotlinToJsTranspiler.runtimeLibraryFiles) {
            File(directory, path).apply { parentFile.mkdirs() }.writeText(text)
        }
    }

    private fun read(name: String): String =
        KtoxJsRuntime::class.java.classLoader
            .getResourceAsStream(name)
            ?.readBytes()
            ?.decodeToString()
        // The sibling module's resources are not on this module's test classpath in every build
        // shape; the checked-in file is the same bytes the jar ships.
            ?: File("../ktox-panorama/src/main/resources/$name")
                .takeIf { it.exists() }
                ?.readText()
            ?: error("$name is missing from the test classpath")
}
