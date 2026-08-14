package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's `==` between two COLLECTIONS compares CONTENTS.
 *
 * EXECUTED, because identity answers a boolean too: two separately-built lists holding the same
 * values compared false with nothing raised anywhere, and a guard written against that comparison
 * simply never fired.
 */
class LuaCollectionEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-collection-eq").toFile()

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
    fun `two lists built apart are equal by contents`() {
        assertEquals("true", probe("fun probe(): String = (listOf(1, 2, 3) == listOf(1, 2, 3)).toString()"))
    }

    @Test
    fun `lists that differ are not equal`() {
        assertEquals("false", probe("fun probe(): String = (listOf(1, 2) == listOf(1, 3)).toString()"))
        assertEquals("false", probe("fun probe(): String = (listOf(1, 2) == listOf(1, 2, 3)).toString()"))
    }

    @Test
    fun `not-equals answers the other way`() {
        assertEquals("false", probe("fun probe(): String = (listOf(1, 2) != listOf(1, 2)).toString()"))
    }

    @Test
    fun `empty lists are equal`() {
        assertEquals("true", probe("fun probe(): String = (listOf<Int>() == listOf<Int>()).toString()"))
    }

    @Test
    fun `nested lists compare by contents`() {
        assertEquals(
            "true",
            probe("fun probe(): String = (listOf(listOf(1), listOf(2)) == listOf(listOf(1), listOf(2))).toString()"),
        )
    }

    @Test
    fun `maps compare by key and value`() {
        assertEquals(
            "true",
            probe("""fun probe(): String = (mapOf("a" to 1) == mapOf("a" to 1)).toString()"""),
        )
        assertEquals(
            "false",
            probe("""fun probe(): String = (mapOf("a" to 1) == mapOf("a" to 2)).toString()"""),
        )
    }

    @Test
    fun `sets compare by membership`() {
        assertEquals("true", probe("fun probe(): String = (setOf(1, 2) == setOf(2, 1)).toString()"))
    }

    @Test
    fun `a list held in a variable still compares by contents`() {
        assertEquals(
            "true",
            probe(
                """
                fun probe(): String {
                    val a: List<Int> = listOf(4, 5)
                    val b: List<Int> = listOf(4, 5)
                    return (a == b).toString()
                }
                """,
            ),
        )
    }
}
