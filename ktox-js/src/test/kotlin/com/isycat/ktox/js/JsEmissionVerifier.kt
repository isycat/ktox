package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxEmissionVerifier
import com.isycat.ktox.core.KtoxEmittedFile
import java.io.File
import java.nio.file.Files

/**
 * Parses every JS file a test emits on the V8 the build supplies ([V8TestEngine]), at the version Valve's Panorama runs:
 * an ES module as a module, a script, a CommonJS or an AMD file as a script. Parse only, nothing runs ([JsOutputChecker], the
 * check `checkJsOutput` runs on a consumer's output).
 */
class JsEmissionVerifier : KtoxEmissionVerifier {
    override val language: String = "js"

    override fun problemIn(file: KtoxEmittedFile): String? {
        val modules =
            when (file.dialect) {
                "module" -> true
                "script", "commonjs", "amd" -> false
                else -> error("ktox: no JS parse for dialect ${file.dialect}")
            }
        val dir = Files.createTempDirectory("ktox-js-emission").toFile()
        try {
            val emitted = File(dir, file.sourceName.substringBeforeLast('.') + ".js").apply { writeText(file.text) }
            // A script is parsed by the test JVM's one runner ([V8Session]); one that does not parse is asked again of a
            // runner of its own, which says where.
            if (!modules && V8Session.parses(emitted) == true) return null
            return JsOutputChecker.checkFile(V8TestEngine.engineDir, emitted, modules)
        } finally {
            dir.deleteRecursively()
        }
    }
}
