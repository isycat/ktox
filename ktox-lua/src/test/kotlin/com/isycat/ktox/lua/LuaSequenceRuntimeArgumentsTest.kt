package com.isycat.ktox.lua

import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Loading the sequence runtime keeps every argument of indexOf and lastIndexOf, EXECUTED under LuaJ.
 *
 * A file that uses a sequence requires the runtime library. The hand-written sequence library it replaced rewrapped
 * ktox_indexOf and ktox_lastIndexOf in the shared globals so a sequence receiver dispatched to its own method, and the
 * wrappers passed on only the arguments they named: from then on, in every module, a String search lost ignoreCase (and
 * lastIndexOf its startIndex too), and a list's lastIndexOf lost the element comparer a metatable-less wire record needs.
 * The source below uses a sequence for exactly that reason: the transpiled file loads the runtime the way a real build
 * does.
 */
class LuaSequenceRuntimeArgumentsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-sequence-arguments").toFile()

    private fun loadGlobals(source: String): org.luaj.vm2.Globals {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(LuaTimeLimit())
        globals.load(lua, "@Test.lua").call()
        return globals
    }

    /** A metatable-less record table, the shape a wire snapshot arrives in. */
    private fun wireRecord(a: Int): LuaTable = LuaTable().apply { set("a", LuaValue.valueOf(a)) }

    private val source =
        """
        data class P(val a: Int)

        fun usesASequence(): Int = sequenceOf(1, 2).count()

        fun searches(): String {
            val abcb = "abcb"
            val mixed = "aXbX"
            return listOf(
                abcb.lastIndexOf("b", 2),
                mixed.indexOf("x", ignoreCase = true),
                mixed.lastIndexOf("x", 2, ignoreCase = true),
                abcb.indexOf("b", 2),
            ).joinToString("|")
        }

        fun wireLastIndexOf(ps: List<P>, p: P): String = ps.lastIndexOf(p).toString()

        fun wireIndexOf(ps: List<P>, p: P): String = ps.indexOf(p).toString()
        """

    @Test
    fun `a String search keeps startIndex and ignoreCase once the sequence runtime is loaded`() {
        val globals = loadGlobals(source)
        val abcb = "abcb"
        val mixed = "aXbX"
        val kotlin =
            listOf(
                abcb.lastIndexOf("b", 2),
                mixed.indexOf("x", ignoreCase = true),
                mixed.lastIndexOf("x", 2, ignoreCase = true),
                abcb.indexOf("b", 2),
            ).joinToString("|")
        assertEquals("2", globals.get("usesASequence").call().tojstring(), "the probe must load the sequence runtime")
        assertEquals(kotlin, globals.get("searches").call().tojstring())
    }

    @Test
    fun `a list search keeps its element comparer once the sequence runtime is loaded`() {
        val globals = loadGlobals(source)
        val wire =
            LuaTable().apply {
                set(1, wireRecord(1))
                set(2, wireRecord(2))
                set(3, wireRecord(1))
            }
        assertEquals("2", globals.get("wireLastIndexOf").call(wire, wireRecord(1)).tojstring())
        assertEquals("0", globals.get("wireIndexOf").call(wire, wireRecord(1)).tojstring())
    }
}
