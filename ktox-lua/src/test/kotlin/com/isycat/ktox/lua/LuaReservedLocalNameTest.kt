package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Locals and parameters named with a word JavaScript or C++ reserves, EXECUTED under LuaJ.
 *
 * Kotlin allows `new`, `default`, `function`, `let`, `const`, `delete`, `yield`, `arguments` and `int` as the name of a
 * local, a parameter, a lambda parameter, a destructured local, a loop variable or a caught exception. JavaScript
 * reserves most of them; the JS twin (JsReservedLocalNameTest) is where they failed to load. Core renames them for
 * every target, so this pins the same shapes here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaReservedLocalNameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-reserved-local").toFile()

    private fun f(
        new: Int,
        default: Int = 2,
    ): Int {
        val int = new + default
        val function = { let: Int -> let * int }
        return function(3)
    }

    private fun destructured(): String {
        val (delete, typename) = Pair(1, 2)
        var const = 0
        for (yield in 1..3) const += yield
        val arguments = delete + typename
        return "" + arguments + "," + const
    }

    private fun caught(): String =
        try {
            throw IllegalStateException("boom")
        } catch (default: IllegalStateException) {
            "caught " + default.message
        }

    private fun nullable(): String {
        val switch: Int? = null
        val eval: String? = null
        return "x" + switch + eval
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
    fun `reserved-word parameters, locals and lambda parameters`() {
        assertEquals(
            "" + f(1) + "," + f(default = 5, new = 1),
            runProbe(
                """
                fun f(new: Int, default: Int = 2): Int {
                    val int = new + default
                    val function = { let: Int -> let * int }
                    return function(3)
                }

                fun probe(): String = "" + f(1) + "," + f(default = 5, new = 1)
                """,
            ),
        )
    }

    @Test
    fun `reserved-word destructured locals and loop variables`() {
        assertEquals(
            destructured(),
            runProbe(
                """
                fun destructured(): String {
                    val (delete, typename) = Pair(1, 2)
                    var const = 0
                    for (yield in 1..3) const += yield
                    val arguments = delete + typename
                    return "" + arguments + "," + const
                }

                fun probe(): String = destructured()
                """,
            ),
        )
    }

    @Test
    fun `a reserved-word caught exception`() {
        assertEquals(
            caught(),
            runProbe(
                """
                fun caught(): String =
                    try {
                        throw IllegalStateException("boom")
                    } catch (default: IllegalStateException) {
                        "caught " + default.message
                    }

                fun probe(): String = caught()
                """,
            ),
        )
    }

    @Test
    fun `reserved-word nullable locals keep their types`() {
        assertEquals(
            nullable(),
            runProbe(
                """
                fun nullable(): String {
                    val switch: Int? = null
                    val eval: String? = null
                    return "x" + switch + eval
                }

                fun probe(): String = nullable()
                """,
            ),
        )
    }
}
