package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's integer division truncates, whatever SHAPE the operand arrives in.
 *
 * EXECUTED, because a float divide answers a number: the fraction then indexes a table, rounds a
 * position or measures a size, and every one of those is a wrong picture rather than an error. Each
 * case here was a separate silent defect before the gate asked the compiler for the type.
 */
class LuaIntegerDivisionShapesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-int-div-shapes").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a for-loop variable divides as an integer`() {
        assertEquals(
            "0,0,0,1,1",
            probe(
                """
                fun probe(): String {
                    val out = mutableListOf<Int>()
                    for (i in 0..4) out.add(i / 3)
                    return out.joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `it over a list of ints divides as an integer`() {
        assertEquals(
            "0,1,2",
            probe(
                """
                fun probe(): String = listOf(1, 3, 5).map { it / 2 }.joinToString(",")
                """,
            ),
        )
    }

    @Test
    fun `an indexed read divides as an integer`() {
        assertEquals(
            "3",
            probe(
                """
                fun probe(): String {
                    val xs = listOf(7, 9)
                    return (xs[0] / 2).toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `a not-null assertion keeps its integer-ness`() {
        assertEquals(
            "3",
            probe(
                """
                fun probe(): String {
                    val x: Int? = 7
                    return (x!! / 2).toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `this in a numeric extension divides as an integer`() {
        assertEquals(
            "3",
            probe(
                """
                fun Int.halved(): Int = this / 2

                fun probe(): String = 7.halved().toString()
                """,
            ),
        )
    }

    @Test
    fun `a destructured component divides as an integer`() {
        assertEquals(
            "3",
            probe(
                """
                fun probe(): String {
                    val pair = 7 to 2
                    val (a, b) = pair
                    return (a / b).toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `a scope-function receiver divides as an integer`() {
        assertEquals(
            "3",
            probe(
                """
                fun probe(): String = 7.let { it / 2 }.toString()
                """,
            ),
        )
    }

    @Test
    fun `a fold's two parameters divide as integers`() {
        assertEquals(
            "5",
            probe(
                """
                fun probe(): String = listOf(4, 6).fold(0) { acc, x -> acc + x / 2 }.toString()
                """,
            ),
        )
    }

    @Test
    fun `a float still divides as a float`() {
        assertEquals(
            "3.5",
            probe(
                """
                fun probe(): String {
                    val x = 7.0f
                    return (x / 2).toString()
                }
                """,
            ),
        )
    }
}
