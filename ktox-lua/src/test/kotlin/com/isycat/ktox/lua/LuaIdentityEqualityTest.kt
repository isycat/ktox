package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's `===` is REFERENCE identity, which lua spells `rawequal`.
 *
 * EXECUTED, because the old rendering was not a wrong answer but an unparseable chunk: the operator
 * fell through and emitted `===(a, b)`, so the whole module failed to load and every symbol in it
 * went missing.
 */
class LuaIdentityEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-identity").toFile()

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
    fun `the same instance is identical to itself`() {
        assertEquals(
            "true",
            probe(
                """
                class Box(val n: Int)

                fun probe(): String {
                    val a = Box(1)
                    val b = a
                    return (a === b).toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `two equal instances are not identical`() {
        assertEquals(
            "false",
            probe(
                """
                data class Box(val n: Int)

                fun probe(): String = (Box(1) === Box(1)).toString()
                """,
            ),
        )
    }

    @Test
    fun `not-identical answers the other way`() {
        assertEquals(
            "true",
            probe(
                """
                data class Box(val n: Int)

                fun probe(): String = (Box(1) !== Box(1)).toString()
                """,
            ),
        )
    }

    @Test
    fun `a structurally equal data class is still equal by value`() {
        // The point of the pair: `==` is contents, `===` is the object. Both have to be right.
        assertEquals(
            "true",
            probe(
                """
                data class Box(val n: Int)

                fun probe(): String = (Box(1) == Box(1)).toString()
                """,
            ),
        )
    }
}
