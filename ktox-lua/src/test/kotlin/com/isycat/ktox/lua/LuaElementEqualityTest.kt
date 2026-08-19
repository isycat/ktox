package com.isycat.ktox.lua

import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A collection compares its ELEMENTS and a map its KEYS the way Kotlin does — the lua half of the
 * core comparer gates ([com.isycat.ktox.core.resolveElementComparerClass] and friends).
 *
 * EXECUTED, because every wrong answer here is a plausible one: a lua table KEY is raw identity and
 * never consults `__eq`, so a map keyed on records read nil for a key it holds, `distinctBy` kept
 * every copy, and set algebra deduped nothing. The wire face is tested separately below with
 * metatable-less tables — pocket2's snapshots — where even `==` cannot fire.
 */
class LuaElementEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-element-equality").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(source: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(transpile(source), "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    // ------------------------------------------------------------------
    // Set semantics that are wrong even for SCALARS — comparer-independent.
    // ------------------------------------------------------------------

    @Test
    fun `mutable set addAll never double-inserts scalars`() {
        assertEquals(
            "2",
            probe(
                """
                fun probe(): String {
                    val s = mutableSetOf<Int>()
                    s.add(1)
                    s.addAll(listOf(1, 2))
                    return s.size.toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `mutable set plus-assign of a collection never double-inserts scalars`() {
        assertEquals(
            "2",
            probe(
                """
                fun probe(): String {
                    val s = mutableSetOf(1)
                    s += listOf(1, 2)
                    return s.size.toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `set plus keeps set semantics for scalars`() {
        assertEquals(
            "1/2",
            probe(
                """
                fun probe(): String {
                    val plusElement = (setOf(1) + 1).size
                    val plusAll = (setOf(1) + listOf(1, 2)).size
                    return "${'$'}plusElement/${'$'}plusAll"
                }
                """,
            ),
        )
    }
}
