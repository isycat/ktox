package com.isycat.ktox.lua

import org.luaj.vm2.LuaTable
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What a null element LOOKS LIKE from outside the emitted program, EXECUTED under LuaJ.
 *
 * A lua table cannot hold a nil, so a null element is ktox's own sentinel value
 * (docs/known-limitations.md, "The target's own limit"). Inside transpiled Kotlin that is invisible and complete -
 * LuaNullElementTest is what says so. This one pins the other half, the half the documentation makes a promise
 * about: the length is RIGHT because the slot is occupied, and what occupies it is a TABLE, which is exactly why a
 * collection with a null in it must not be handed to the engine, the wire or hand-written lua.
 *
 * If the representation ever changes, this test is what stops the documentation from silently going stale.
 */
class LuaNullSentinelBoundaryTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-null-boundary").toFile()

    private fun runProbe(source: String): Pair<org.luaj.vm2.Globals, org.luaj.vm2.LuaValue> {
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
        val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
        globals.load(chunk, "Test.lua").call()
        return globals to globals.get("probe").call()
    }

    @Test
    fun `a null element occupies its slot, and what occupies it is the sentinel`() {
        val (globals, answer) = runProbe(
            """
            fun probe(): List<String?> = listOf("a", null, "b")
            """,
        )
        val list = answer as LuaTable
        // The length is Kotlin's, which is the whole point of occupying the slot: a real nil there would make
        // `#` undefined.
        assertEquals(3, list.length())
        assertEquals("a", list.get(1).tojstring())
        assertEquals("b", list.get(3).tojstring())

        // And the slot holds a TABLE - ktox_null, the one sentinel - not a nil. Anything that is not the emitted
        // program (the engine, the wire, a hand-written script) sees that table and has no idea what it means.
        val slot = list.get(2)
        assertTrue(slot.istable(), "a null slot holds a table, not $slot")
        assertSame(globals.get("ktox_null"), slot, "every null element is the ONE shared sentinel")
        assertTrue(!slot.isnil(), "a null slot is occupied")
    }

    @Test
    fun `the sentinel prints as Kotlin prints a null`() {
        val (_, answer) = runProbe(
            """
            fun probe(): String {
                val xs = listOf("a", null, "b")
                return "${'$'}{xs[1]}|${'$'}xs"
            }
            """,
        )
        // tostring of the sentinel is "null", so a value that does leak still READS correctly wherever it is
        // printed - which is also why a test that only prints cannot see a leak.
        assertEquals("null|[a, null, b]", answer.tojstring())
    }
}
