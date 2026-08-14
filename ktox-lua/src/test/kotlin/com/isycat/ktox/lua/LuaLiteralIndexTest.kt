package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Indexing a collection LITERAL is ordinary Kotlin, and its lua has to parse.
 *
 * EXECUTED, because the failure was not a wrong answer: `{1, 2}[1]` is a syntax error, so the whole
 * module failed to load and every symbol declared in it went missing.
 */
class LuaLiteralIndexTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-literal-index").toFile()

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
    fun `a list literal indexed directly`() {
        assertEquals("b", probe("""fun probe(): String = listOf("a", "b")[1]"""))
    }

    @Test
    fun `a map literal indexed directly`() {
        assertEquals("5", probe("""fun probe(): String = mapOf("a" to 5)["a"].toString()"""))
    }

    @Test
    fun `a list held in a variable still indexes`() {
        assertEquals(
            "b",
            probe(
                """
                fun probe(): String {
                    val xs = listOf("a", "b")
                    return xs[1]
                }
                """,
            ),
        )
    }
}
