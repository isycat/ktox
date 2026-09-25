package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #262: inside an EXTENSION body, bare access to the RECEIVER's members must
 * qualify with `self` exactly as it does inside a class body. It did for some shapes and emitted a
 * bare nil global for others — `getItemInSlot(0)` as a nil call, `abilityCount` nil in a range
 * bound, `${'$'}{entityIndex.value}` concatenating nil — each found one crash at a time during the
 * UnitUtil dissolution. This is the shape MATRIX, against a compiled engine-like receiver
 * ([game.CompiledUnit]), so a classifier fix cannot regress the shapes that already resolve.
 */
class LuaExtensionReceiverTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-ext-receiver-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `a bare member CALL in an extension body dispatches on self`() {
        val lua =
            transpileSource(
                """
                import game.CompiledUnit

                fun CompiledUnit.heldItem(): String? = itemAt(0)
                """,
            )
        assertTrue("self:GetItemAt(0)" in lua, "the receiver's member call emitted a bare global:\n$lua")
    }

    @Test
    fun `a bare member call in TAIL position dispatches on self`() {
        val lua =
            transpileSource(
                """
                import game.CompiledUnit

                fun CompiledUnit.firstItem(): String? {
                    return itemAt(0)
                }
                """,
            )
        assertTrue("self:GetItemAt(0)" in lua, "the tail-position member call emitted a bare global:\n$lua")
    }

    @Test
    fun `a bare property read in a RANGE bound reads through self`() {
        val lua =
            transpileSource(
                """
                import game.CompiledUnit

                fun CompiledUnit.slots(): Int {
                    var n = 0
                    for (i in 0 until slotCount) {
                        n += 1
                    }
                    return n
                }
                """,
            )
        assertTrue("self:GetSlotCount()" in lua, "the range-bound property read emitted a bare global:\n$lua")
    }

    @Test
    fun `a bare property read in STRING CONCATENATION reads through self`() {
        val lua =
            transpileSource(
                """
                import game.CompiledUnit

                fun CompiledUnit.tag(): String = "u:" + engineName
                """,
            )
        assertTrue("self:GetEngineName()" in lua, "the concatenated property read emitted a bare global:\n$lua")
    }

    @Test
    fun `a bare property read in a TEMPLATE reads through self`() {
        val lua =
            transpileSource(
                """
                import game.CompiledUnit

                fun CompiledUnit.label(): String = "unit ${'$'}engineName"
                """,
            )
        assertTrue("self:GetEngineName()" in lua, "the template property read emitted a bare global:\n$lua")
    }

    @Test
    fun `a bare VALUE-CLASS chain in a template reads through self and erases value`() {
        val lua =
            transpileSource(
                """
                import game.CompiledUnit

                fun CompiledUnit.slot(): String = "at ${'$'}{index.value}"
                """,
            )
        assertTrue("self:GetIndex()" in lua, "the value-class chain emitted a bare global:\n$lua")
        assertTrue(".value" !in lua, "the value-class wrapper must erase:\n$lua")
    }

    @Test
    fun `a bare member call under a SAFE CHAIN in an argument dispatches on self`() {
        val lua =
            transpileSource(
                """
                import game.CompiledUnit

                private fun shout(s: String?): String = (s ?: "") + "!"

                fun CompiledUnit.holler(): String = shout(itemAt(0)?.uppercase())
                """,
            )
        assertTrue("self:GetItemAt(0)" in lua, "the safe-chained member call emitted a bare global:\n$lua")
    }

    @Test
    fun `a bare member call on a SOURCE-SUBTYPE receiver reaches the compiled root through self`() {
        val lua =
            transpileSource(
                """
                import game.CompiledCreature

                interface ScriptedUnit : CompiledCreature

                val ScriptedUnit.held: String?
                    get() = gearAt(0)?.uppercase()
                """,
            )
        assertTrue("self:GetGearAt(0)" in lua, "the compiled-root member call emitted a bare global:\n$lua")
    }

    @Test
    fun `a bare COMPILED extension property on a SOURCE-SUBTYPE receiver reads through self`() {
        val lua =
            transpileSource(
                """
                import game.CompiledCreature
                import game.tagLine

                interface ScriptedUnit : CompiledCreature

                fun ScriptedUnit.describe(): String = tagLine
                """,
            )
        assertTrue(
            "CompiledCreature_tagLine(self)" in lua,
            "the compiled extension property read emitted a bare global:\n$lua",
        )
    }

    @Test
    fun `a bare member WRITE in an extension body assigns through self`() {
        // The WRITE twin of the bare-read rule: `count = …` inside an extension body assigns the
        // RECEIVER's property under Kotlin's implicit-this. Bare, it wrote a GLOBAL — silently in
        // lua (the read side already qualified, so `count = self.count + 1` corrupted a global
        // while the object never changed), an undeclared identifier in C++.
        val lua =
            transpileSource(
                """
                class Tally(var count: Int)

                fun Tally.bump() {
                    count = count + 1
                }
                """,
            )
        assertTrue("self.count = ktox_wrap32(self.count + 1)" in lua, "the bare member write escaped to a global:\n$lua")
    }

    @Test
    fun `an extension PROPERTY getter resolves bare receiver members the same way`() {
        val lua =
            transpileSource(
                """
                import game.CompiledUnit

                val CompiledUnit.heldName: String?
                    get() = itemAt(0)
                """,
            )
        assertTrue("self:GetItemAt(0)" in lua, "the extension-property getter's member call emitted a bare global:\n$lua")
    }
}
