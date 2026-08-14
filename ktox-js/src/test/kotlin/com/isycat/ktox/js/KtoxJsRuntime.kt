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
    /** The target-agnostic runtime — see `ktox_lib.js`. */
    val lib: String by lazy { read("ktox_lib.js") }

    /** The panorama half: panels, grafting, the view proxy. Needs [lib] loaded first. */
    val panorama: String by lazy { read("ktox_panorama.js") }

    /** Both, in load order — what a panorama page has in scope. */
    val all: String by lazy { lib + "\n" + panorama }

    /**
     * Writes [lib] beside an emitted ESM/CommonJS file so its `import "./ktox_lib.js"` resolves.
     * A module target names the runtime rather than assuming it is already loaded.
     */
    fun installBeside(directory: File) {
        File(directory, "ktox_lib.js").writeText(lib)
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
