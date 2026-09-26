package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * A `null` with no other type, and a map holding one, EXECUTED under LuaJ for parity with the C++ fix: `Nothing?`
 * values, a list and a map of them, and a map read that answers Kotlin's one null for an absent key and a stored
 * one. Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaNullTypedShapesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-null-typed").toFile()

    private fun probe(source: String): String =
        runCatching {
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
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    @Test
    fun `a map whose value type is only null`() {
        val expected = run {
            val m = mapOf(1 to null)
            m.toString() + "|" + m.size + "|" + (m[1] == null)
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val m = mapOf(1 to null)
                    return m.toString() + "|" + m.size + "|" + (m[1] == null)
                }
                """,
            ),
        )
    }

    @Test
    fun `a list of nulls only`() {
        val expected = run {
            val xs = listOf(null, null)
            xs.toString() + "|" + xs.size + "|" + (xs[0] == null)
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val xs = listOf(null, null)
                    return xs.toString() + "|" + xs.size + "|" + (xs[0] == null)
                }
                """,
            ),
        )
    }

    @Test
    fun `a null typed Nothing`() {
        val expected = run {
            val n: Nothing? = null
            val s: String? = n
            "" + (s == null) + "|" + n + "|" + (n == null)
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val n: Nothing? = null
                    val s: String? = n
                    return "" + (s == null) + "|" + n + "|" + (n == null)
                }
                """,
            ),
        )
    }

    @Test
    fun `a stored null reads as null`() {
        val expected = run {
            val m = mapOf("a" to null, "b" to "x")
            m.toString() + "|" + (m["a"] == null) + "|" + m["b"] + "|" + (m["a"] ?: "d") + "|" + (m["zz"] ?: "d") + "|" + m.containsKey("a")
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val m = mapOf("a" to null, "b" to "x")
                    return m.toString() + "|" + (m["a"] == null) + "|" + m["b"] + "|" + (m["a"] ?: "d") + "|" + (m["zz"] ?: "d") + "|" + m.containsKey("a")
                }
                """,
            ),
        )
    }
}
