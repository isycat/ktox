package com.isycat.ktox.js

import com.isycat.ktox.js.engine.V8Engine
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A plain (non-panorama) JS target has a runtime, and the helpers it emits actually run.
 *
 * EXECUTED as a real module: the emitted file is written to disk with nothing beside it but the
 * runtime the transpile task ships, and V8 loads it the way a consumer would. Nothing here is
 * concatenated or pre-seeded, because that is exactly what hid the hole — every `ktox_*` helper
 * lived in ktox_panorama.js, so outside panorama each one was a ReferenceError on first use and
 * the emitters had been working around it one call site at a time.
 */
class JsPlainTargetRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-plain-runtime").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToJsTranspiler()
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        // Exactly what the transpile task lays down: the emitted module, and the runtime it names.
        KtoxJsRuntime.installBeside(tempDir)
        File(tempDir, "emitted.mjs").writeText(js + "\nglobalThis.__probe = probe;\n")
        val runner =
            File(tempDir, "run.mjs").apply {
                writeText(
                    "import \"./emitted.mjs\";\n" +
                        "const got = String(globalThis.__probe());\n" +
                        "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n",
                )
            }
        val result = V8Engine.run(V8TestEngine.engineDir, listOf("--module", runner.absolutePath))
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}\n\n$js")
    }

    @Test
    fun `a range membership test runs`() {
        assertProbe("fun probe(): String = (7 in 6..8).toString()", "true")
    }

    @Test
    fun `a downward range runs`() {
        assertProbe(
            """
            fun probe(): String {
                var n = 0
                for (i in 3 downTo 1) n += i
                return n.toString()
            }
            """,
            "6",
        )
    }

    @Test
    fun `collection equality compares contents`() {
        assertProbe("fun probe(): String = (listOf(1, 2) == listOf(1, 2)).toString()", "true")
    }

    @Test
    fun `a keyed lookup raises for a missing key, as Kotlin does`() {
        assertProbe(
            """
            fun probe(): String {
                try {
                    return mapOf("a" to 1).getValue("b").toString()
                } catch (e: Exception) {
                    return "threw"
                }
            }
            """,
            "threw",
        )
    }

    @Test
    fun `structural element and key equality runs on the plain target`() {
        // Every helper the comparer-driven emissions call must live in ktox_lib.js alone — under
        // panorama the whole lib is preloaded, so ONLY this harness proves the plain target stands.
        assertProbe(
            """
            data class P(val a: Int)

            fun probe(): String {
                val set = setOf(P(1), P(1)).size
                val found = P(1) in listOf(P(1))
                val read = mapOf(P(1) to "x")[P(1)]
                val eq = setOf(P(1)) == setOf(P(1))
                return "${'$'}set/${'$'}found/${'$'}read/${'$'}eq"
            }
            """,
            "1/true/x/true",
        )
    }

    @Test
    fun `a mutable list drops its first and last`() {
        assertProbe(
            """
            fun probe(): String {
                val xs = mutableListOf(1, 2, 3)
                xs.removeFirst()
                xs.removeLast()
                return xs.joinToString(",")
            }
            """,
            "2",
        )
    }

    @Test
    fun `a StringBuilder runs on the plain target`() {
        // The runtime's StringBuilder is a class; an emitted `new ktox_StringBuilder()` under ESM reaches it
        // only through globalThis, as it reaches every function.
        assertProbe(
            """
            fun probe(): String {
                val sb = StringBuilder()
                sb.append("a")
                sb.append(1)
                return sb.toString()
            }
            """,
            "a1",
        )
    }
}
