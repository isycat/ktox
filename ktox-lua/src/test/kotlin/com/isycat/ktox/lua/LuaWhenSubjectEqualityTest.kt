package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `when (x) { y -> … }` IS `x == y` in Kotlin, and its equality is structural.
 *
 * EXECUTED, because identity answers the branch too — it simply takes the else, so a data class
 * subject matched only itself and a collection subject matched nothing at all, with nothing raised.
 */
class LuaWhenSubjectEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-when-subject").toFile()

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
    fun `a data class subject matches an equal value`() {
        assertEquals(
            "hit",
            probe(
                """
                data class Point(val x: Int, val y: Int)

                fun probe(): String =
                    when (Point(1, 2)) {
                        Point(9, 9) -> "wrong"
                        Point(1, 2) -> "hit"
                        else -> "miss"
                    }
                """,
            ),
        )
    }

    @Test
    fun `a list subject matches an equal list`() {
        assertEquals(
            "hit",
            probe(
                """
                fun probe(): String {
                    val xs: List<Int> = listOf(1, 2)
                    return when (xs) {
                        listOf(3) -> "wrong"
                        listOf(1, 2) -> "hit"
                        else -> "miss"
                    }
                }
                """,
            ),
        )
    }

    @Test
    fun `a scalar subject still matches`() {
        assertEquals(
            "two",
            probe(
                """
                fun probe(): String =
                    when (2) {
                        1 -> "one"
                        2 -> "two"
                        else -> "other"
                    }
                """,
            ),
        )
    }

    @Test
    fun `a string subject still matches`() {
        assertEquals(
            "hit",
            probe(
                """
                fun probe(): String {
                    val s = "ab"
                    return when (s) {
                        "zz" -> "wrong"
                        "ab" -> "hit"
                        else -> "miss"
                    }
                }
                """,
            ),
        )
    }

    @Test
    fun `a subject that matches nothing takes the else`() {
        assertEquals(
            "miss",
            probe(
                """
                fun probe(): String {
                    val xs: List<Int> = listOf(1, 2)
                    return when (xs) {
                        listOf(3) -> "wrong"
                        else -> "miss"
                    }
                }
                """,
            ),
        )
    }
}
