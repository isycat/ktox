package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Locals and parameters core renames because a target reserves their name, EXECUTED under LuaJ.
 *
 * Core renames a local or plain parameter named `end`, `then` or `self` for every target. The rename has to keep
 * what the program means: a call that names the parameter still has to reach it, and the new spelling must not be a
 * name the file already uses, where it would shadow that name or be shadowed by it.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaReservedLocalRenameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-reserved-rename").toFile()

    private fun f(
        end: Int,
        then: Int = 2,
    ): Int = end * 10 + then

    private fun shadowed(): Int {
        val end_ = 1
        var r = 0
        run {
            val end = 2
            r = end_ * 10 + end
        }
        return r
    }

    private fun lambdaShadowed(): Int {
        val then_ = 5
        val g = { then: Int -> then_ * 10 + then }
        return g(7)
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
            globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message}\n\n$lua" }
    }

    @Test
    fun `a named argument reaches a renamed parameter`() {
        assertEquals(
            "" + f(then = 3, end = 1) + "," + f(end = 4),
            runProbe(
                """
                fun f(end: Int, then: Int = 2): Int = end * 10 + then

                fun probe(): String = "" + f(then = 3, end = 1) + "," + f(end = 4)
                """,
            ),
        )
    }

    private fun h(end: Int?): String = "x" + end

    @Test
    fun `a renamed nullable parameter keeps its type`() {
        assertEquals(
            h(null) + "," + h(3),
            runProbe(
                """
                fun h(end: Int?): String = "x" + end

                fun probe(): String = h(null) + "," + h(3)
                """,
            ),
        )
    }

    @Test
    fun `a renamed local does not take the name of one the file already has`() {
        assertEquals(
            "" + shadowed(),
            runProbe(
                """
                fun shadowed(): Int {
                    val end_ = 1
                    var r = 0
                    run {
                        val end = 2
                        r = end_ * 10 + end
                    }
                    return r
                }

                fun probe(): String = "" + shadowed()
                """,
            ),
        )
    }

    @Test
    fun `a renamed lambda parameter does not take the name of one the file already has`() {
        assertEquals(
            "" + lambdaShadowed(),
            runProbe(
                """
                fun lambdaShadowed(): Int {
                    val then_ = 5
                    val g = { then: Int -> then_ * 10 + then }
                    return g(7)
                }

                fun probe(): String = "" + lambdaShadowed()
                """,
            ),
        )
    }
}
