package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An indexed read converts from 0-based whenever the receiver IS a list or array, declared or not.
 *
 * EXECUTED, because the conversion is invisible in the source: the PSI walk that decides it only
 * sees a DECLARED type, so `val xs = intArrayOf(7, 8)` indexed one place short — off nothing at all
 * for [0], and off the end for the last element.
 */
class LuaInferredReceiverIndexTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-inferred-index").toFile()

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
    fun `an inferred IntArray indexes from zero`() {
        assertEquals(
            "7,8",
            probe(
                """
                fun probe(): String {
                    val xs = intArrayOf(7, 8)
                    return xs[0].toString() + "," + xs[1].toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `a declared IntArray still indexes from zero`() {
        assertEquals(
            "7",
            probe(
                """
                fun probe(): String {
                    val xs: IntArray = intArrayOf(7, 8)
                    return xs[0].toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `an inferred List indexes from zero`() {
        assertEquals(
            "ab",
            probe(
                """
                fun probe(): String {
                    val xs = listOf("a", "b")
                    return xs[0] + xs[1]
                }
                """,
            ),
        )
    }

    @Test
    fun `an inferred Map keeps its keys verbatim`() {
        assertEquals(
            "v",
            probe(
                """
                fun probe(): String {
                    val m = mapOf("k" to "v")
                    return m["k"] ?: "none"
                }
                """,
            ),
        )
    }

    @Test
    fun `a list from a USER function call indexes from zero, modulo included`() {
        // pocket2's -toasttest: `val players = activePlayers()` resolves through no declared type,
        // and `players[(tier - 1) % players.size]` silently skipped the 0-based conversion —
        // players[0] is nil in every lobby, whoever is seated. The frontend knows the type; the
        // emission must ask it.
        assertEquals(
            "a,b,a",
            probe(
                """
                fun roster(): List<String> = listOf("a", "b")

                fun probe(): String {
                    val players = roster()
                    var out = ""
                    for (tier in 1..3) {
                        if (tier > 1) out += ","
                        out += players[(tier - 1) % players.size]
                    }
                    return out
                }
                """,
            ),
        )
    }
}
