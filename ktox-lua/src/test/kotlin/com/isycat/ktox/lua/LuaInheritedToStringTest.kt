package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A subclass answers the toString its base declares.
 *
 * EXECUTED, because the wrong answer was a plausible one: every non-data class was given a fallback
 * toString returning its own qualified name, and a lua method shadows the base's through the
 * __index chain — so the override the author wrote on the base was unreachable from every subclass
 * of it, and the subclass printed its own name instead.
 */
class LuaInheritedToStringTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-inherited-tostring").toFile()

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
    fun `a subclass inherits its base's toString`() {
        assertEquals(
            "base!",
            probe(
                """
                open class Base {
                    override fun toString(): String = "base!"
                }

                class Derived : Base()

                fun probe(): String = Derived().toString()
                """,
            ),
        )
    }

    @Test
    fun `a subclass's own override still wins`() {
        assertEquals(
            "derived!",
            probe(
                """
                open class Base {
                    override fun toString(): String = "base!"
                }

                class Derived : Base() {
                    override fun toString(): String = "derived!"
                }

                fun probe(): String = Derived().toString()
                """,
            ),
        )
    }

    @Test
    fun `a class with no toString anywhere keeps the qualified name`() {
        assertEquals(
            "Derived",
            probe(
                """
                open class Base

                class Derived : Base()

                fun probe(): String = Derived().toString()
                """,
            ),
        )
    }

    @Test
    fun `the inherited toString reaches a string template`() {
        assertEquals(
            "v=base!",
            probe(
                """
                open class Base {
                    override fun toString(): String = "base!"
                }

                class Derived : Base()

                fun probe(): String = "v=${'$'}{Derived()}"
                """,
            ),
        )
    }
}
