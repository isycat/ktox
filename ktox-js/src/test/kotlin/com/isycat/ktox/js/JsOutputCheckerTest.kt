package com.isycat.ktox.js

import com.isycat.ktox.js.engine.V8Engine
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * checkJsOutput's verdict, on the V8 the build supplies: the version Valve's Panorama runs, never a node found on the
 * machine. Parse only: a file that parses is clean however it would behave, and one that does not is reported with
 * the engine's located error.
 */
class JsOutputCheckerTest {
    private val dir: File = Files.createTempDirectory("ktox-js-output-checker").toFile()
    private val engine: File = V8TestEngine.engineDir

    private fun js(
        name: String,
        text: String,
    ): File = File(dir, name).apply { writeText(text) }

    @Test
    fun `the engine is the V8 Panorama runs`() {
        val result = V8Engine.run(engine, listOf("-e", "print(version())"))
        assertEquals(V8Engine.PANORAMA_VERSION, result.output.trim())
    }

    @Test
    fun `scripts parse in batches and a broken one is reported where it breaks`() {
        // More files than one runner call takes, so the broken one sits in a later batch.
        val good = (1..45).map { js("Good$it.js", "var g$it = $it;\n") }
        val broken = js("Broken.js", "var ok = 1;\nlet x = ;\n")
        val failures = JsOutputChecker.check(engine, good + broken, modules = false)
        assertEquals(setOf(broken), failures.keys)
        assertTrue(failures.getValue(broken).contains(":2: SyntaxError"), failures.toString())
    }

    @Test
    fun `a module is parsed alone, and an import it cannot reach is not a parse failure`() {
        val module = js("Uses.js", "import { a } from \"./Missing.js\";\nexport const b = a + 1;\n")
        val broken = js("BrokenModule.js", "import { a } from \"./Missing.js\";\nexport const b = ;\n")
        val failures = JsOutputChecker.check(engine, listOf(module, broken), modules = true)
        assertEquals(setOf(broken), failures.keys)
        assertTrue(failures.getValue(broken).contains(":2: SyntaxError"), failures.toString())
    }
}
