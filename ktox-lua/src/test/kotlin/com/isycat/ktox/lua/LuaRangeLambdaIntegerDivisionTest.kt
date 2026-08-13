package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Division by a lambda parameter over an INTEGER RANGE truncates, as Kotlin's does.
 *
 * EXECUTED, because a float divide answers a number rather than an error: the fraction indexes a
 * table at 0.125 (nil), rounds a position half a unit out, or measures a size that is not one.
 */
class LuaRangeLambdaIntegerDivisionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-range-int-div").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a named range parameter divides as an integer`() {
        val lua =
            transpile(
                """
                private const val PER_SPAN = 4

                fun probe(): String = (0..8).map { step -> step / PER_SPAN }.joinToString(",")
                """,
            )

        assertEquals("0,0,0,0,1,1,1,1,2", probe(lua), "the range parameter divided as a float:\n$lua")
    }

    @Test
    fun `a range parameter indexes a list at a whole position`() {
        val lua =
            transpile(
                """
                private const val PER_SPAN = 4

                fun probe(): String {
                    val odds = listOf(10, 20, 30)
                    return (0..8).map { step -> odds[step / PER_SPAN] }.joinToString(",")
                }
                """,
            )

        assertEquals("10,10,10,10,20,20,20,20,30", probe(lua), "the index was fractional:\n$lua")
    }
}
