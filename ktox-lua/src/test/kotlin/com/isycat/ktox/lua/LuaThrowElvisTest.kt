package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An elvis whose right side throws — `m[k] ?: throw …`, or a call to a function that returns `Nothing` — in a VALUE
 * position, EXECUTED under LuaJ.
 *
 * The C++ twin (CppThrowElvisTest) is where these failed to compile; this pins the same shapes here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case, and every case asks for
 * a key that is present and one that is not.
 */
class LuaThrowElvisTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-throw-elvis").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        val actual =
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message} // $lua" }
        assertEquals(expected, actual)
    }

    private object Jvm {
        fun body(
            m: Map<String, Int>,
            k: String,
        ): Int = m[k] ?: throw IllegalStateException("missing $k")

        fun twice(v: Int): Int = v * 2

        fun argument(
            m: Map<String, Int>,
            k: String,
        ): Int = twice(m[k] ?: throw IllegalArgumentException("no $k"))

        fun templated(
            m: Map<String, Int>,
            k: String,
        ): String = "v=${m[k] ?: throw IllegalStateException("gone $k")}"

        fun guarded(
            m: Map<String, Int>,
            k: String,
            on: Boolean,
        ): Boolean = on && (m[k] ?: throw IllegalStateException("absent $k")) > 3

        fun fail(message: String): Nothing = throw IllegalStateException("failed: $message")

        fun nothing(
            m: Map<String, Int>,
            k: String,
        ): Int = m[k] ?: fail(k)

        fun <T> check(block: () -> T): String =
            try {
                "" + block()
            } catch (e: IllegalStateException) {
                "ISE " + e.message
            } catch (e: IllegalArgumentException) {
                "IAE " + e.message
            }
    }

    private val m = mapOf("x" to 7)

    // The same plain `check` per case as the C++ twin, so the three backends run the same source.
    private fun checkOf(call: String): String =
        """
        fun check(m: Map<String, Int>, k: String): String {
            try {
                return "" + $call
            } catch (e: IllegalStateException) {
                return "ISE " + e.message
            } catch (e: IllegalArgumentException) {
                return "IAE " + e.message
            }
        }
        """.trimIndent()

    private fun sourceFor(
        declarations: String,
        call: String,
        probe: String = "check(m, \"x\") + \"|\" + check(m, \"y\")",
    ): String =
        listOf(
            declarations.trimIndent(),
            checkOf(call),
            "fun probe(): String {",
            "    val m = mapOf(\"x\" to 7)",
            "    return $probe",
            "}",
            "",
        ).joinToString(System.lineSeparator())

    @Test
    fun `a throwing elvis as a function body`() {
        assertProbe(
            sourceFor(
                """
                fun body(m: Map<String, Int>, k: String): Int = m[k] ?: throw IllegalStateException("missing ${'$'}k")
                """,
                "body(m, k)",
            ),
            Jvm.check { Jvm.body(m, "x") } + "|" + Jvm.check { Jvm.body(m, "y") },
        )
    }

    @Test
    fun `a throwing elvis as an argument`() {
        assertProbe(
            sourceFor(
                """
                fun twice(v: Int): Int = v * 2

                fun argument(m: Map<String, Int>, k: String): Int = twice(m[k] ?: throw IllegalArgumentException("no ${'$'}k"))
                """,
                "argument(m, k)",
            ),
            Jvm.check { Jvm.argument(m, "x") } + "|" + Jvm.check { Jvm.argument(m, "y") },
        )
    }

    @Test
    fun `a throwing elvis in a template`() {
        assertProbe(
            sourceFor(
                """
                fun templated(m: Map<String, Int>, k: String): String = "v=${'$'}{m[k] ?: throw IllegalStateException("gone ${'$'}k")}"
                """,
                "templated(m, k)",
            ),
            Jvm.check { Jvm.templated(m, "x") } + "|" + Jvm.check { Jvm.templated(m, "y") },
        )
    }

    @Test
    fun `a throwing elvis on the right of and`() {
        assertProbe(
            sourceFor(
                """
                fun guarded(m: Map<String, Int>, k: String, on: Boolean): Boolean =
                    on && (m[k] ?: throw IllegalStateException("absent ${'$'}k")) > 3
                """,
                "guarded(m, k, k != \"z\")",
                "check(m, \"x\") + \"|\" + check(m, \"y\") + \"|\" + guarded(m, \"y\", false)",
            ),
            Jvm.check { Jvm.guarded(m, "x", true) } + "|" + Jvm.check { Jvm.guarded(m, "y", true) } + "|" +
                Jvm.guarded(m, "y", false),
        )
    }

    @Test
    fun `an elvis whose right side returns Nothing`() {
        assertProbe(
            sourceFor(
                """
                fun fail(message: String): Nothing = throw IllegalStateException("failed: ${'$'}message")

                fun nothing(m: Map<String, Int>, k: String): Int = m[k] ?: fail(k)
                """,
                "nothing(m, k)",
            ),
            Jvm.check { Jvm.nothing(m, "x") } + "|" + Jvm.check { Jvm.nothing(m, "y") },
        )
    }
}
