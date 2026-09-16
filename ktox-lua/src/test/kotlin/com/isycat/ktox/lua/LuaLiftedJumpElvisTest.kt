package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A jump-elvis core LIFTS out of an expression keeps what it is, EXECUTED under LuaJ.
 *
 * Core lifts `g(f(x) ?: return "E/" + calls)` into a `val` before the statement, and used to insert a COPY of that
 * declaration, so the moved nodes lost the frontend's analysis and every stamp the lowering had put on them. The C++
 * twin (CppLiftedJumpElvisTest) is where that showed as a wrong answer; this pins the same shape here, where `+` on a
 * String has to be told apart from `+` on numbers.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class LuaLiftedJumpElvisTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-lifted-jump-elvis").toFile()

    private var calls = 0

    private fun f(x: Int?): Int? {
        calls++
        return x
    }

    private fun g(n: Int): String = "g$n"

    private fun lifted(x: Int?): String {
        calls = 0
        return g(f(x) ?: return "E/$calls")
    }

    @Test
    fun `a lifted jump-elvis keeps the frontend's types`() {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            var calls = 0

                            fun f(x: Int?): Int? {
                                calls++
                                return x
                            }

                            fun g(n: Int): String = "g" + n

                            fun lifted(x: Int?): String {
                                calls = 0
                                return g(f(x) ?: return "E/" + calls)
                            }

                            fun probe(): String = lifted(5) + "|" + lifted(null)
                            """.trimIndent(),
                        )
                    }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        val answer = runCatching { globals.get("probe").call().tojstring() }.getOrElse { "!! ${it.message}\n\n$lua" }
        assertEquals(lifted(5) + "|" + lifted(null), answer)
    }
}
