package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An override inside an object expression returns its expression body.
 *
 * EXECUTED, because the failure was not a wrong answer but a dead file: an `= …` override emitted a
 * bare expression between `function(self)` and `end`, which lua does not parse, so nothing in the
 * file loaded at all.
 */
class LuaObjectLiteralBodyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-object-literal").toFile()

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
    fun `an expression-bodied override returns its value`() {
        assertEquals(
            "x",
            probe(
                """
                interface Greeter {
                    fun name(): String
                }

                fun probe(): String {
                    val g = object : Greeter {
                        override fun name(): String = "x"
                    }
                    return g.name()
                }
                """,
            ),
        )
    }

    @Test
    fun `a block-bodied override still works`() {
        assertEquals(
            "y",
            probe(
                """
                interface Greeter {
                    fun name(): String
                }

                fun probe(): String {
                    val g = object : Greeter {
                        override fun name(): String {
                            return "y"
                        }
                    }
                    return g.name()
                }
                """,
            ),
        )
    }

    @Test
    fun `an override taking parameters returns its value`() {
        assertEquals(
            "5",
            probe(
                """
                interface Adder {
                    fun add(a: Int, b: Int): Int
                }

                fun probe(): String {
                    val g = object : Adder {
                        override fun add(a: Int, b: Int): Int = a + b
                    }
                    return g.add(2, 3).toString()
                }
                """,
            ),
        )
    }
}
