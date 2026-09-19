package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Arguments are evaluated LEFT TO RIGHT, as Kotlin evaluates them, EXECUTED under LuaJ.
 *
 * Kotlin evaluates a call's arguments in the order they are WRITTEN, whatever slots they name. Every target receives
 * them positionally, so core reorders them into their slots - and that reordered the EVALUATION with them, in lua,
 * JS and C++ alike. The values landed in the right places, so nothing complained; only the effects ran in the wrong
 * order, silently. Cpp/JsArgumentOrderTest run the same shapes.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaArgumentOrderTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-argorder").toFile()

    private var trace = ""

    private fun step(name: String): Int {
        trace += name
        return name.length
    }

    private fun taking(
        a: Int,
        b: Int,
        c: Int,
    ): String = "$a$b$c"

    private fun named(): String {
        trace = ""
        val answer = taking(c = step("a"), a = step("bb"), b = step("ccc"))
        return "$trace/$answer"
    }

    private fun namedInsideAnIf(): String {
        trace = ""
        val answer = if (trace.isEmpty()) taking(c = step("x"), a = step("yy"), b = step("zzz")) else "none"
        return "$trace/$answer"
    }

    private fun runProbe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    @Test
    fun `named arguments evaluate where they are written, not where they land`() {
        assertEquals(
            named(),
            runProbe(
                """
                var trace = ""

                fun step(name: String): Int {
                    trace += name
                    return name.length
                }

                fun taking(a: Int, b: Int, c: Int): String = "${'$'}a${'$'}b${'$'}c"

                fun probe(): String {
                    val answer = taking(c = step("a"), a = step("bb"), b = step("ccc"))
                    return "${'$'}trace/${'$'}answer"
                }
                """,
            ),
        )
    }

    @Test
    fun `an out-of-order call inside a branch keeps its turn`() {
        assertEquals(
            namedInsideAnIf(),
            runProbe(
                """
                var trace = ""

                fun step(name: String): Int {
                    trace += name
                    return name.length
                }

                fun taking(a: Int, b: Int, c: Int): String = "${'$'}a${'$'}b${'$'}c"

                fun probe(): String {
                    val answer =
                        if (trace.isEmpty()) taking(c = step("x"), a = step("yy"), b = step("zzz")) else "none"
                    return "${'$'}trace/${'$'}answer"
                }
                """,
            ),
        )
    }
}
