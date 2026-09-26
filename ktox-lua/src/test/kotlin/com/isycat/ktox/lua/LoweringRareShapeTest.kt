package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The four accessor shapes the emission hooks used to get WRONG (dot-called safe getter, assignment
 * to a call, skipped setter, nil from a setter's return): the lowering now synthesizes correct trees.
 */
class LoweringRareShapeTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-rare-shape-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `safe and mixed compound writes and expression inc-dec emit correct accessor calls`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Holder {
                        @get:NativeName("GetHp")
                        @set:NativeName("SetHp")
                        var hp: Int = 0

                        @get:NativeName("GetMana")
                        @NativeName("mana_field")
                        var mixedA: Int = 0

                        @set:NativeName("SetGold")
                        @NativeName("gold_field")
                        var mixedB: Int = 0
                    }

                    fun exercise(h: Holder, hn: Holder?): Int {
                        hn?.hp += 5
                        h.mixedA += 3
                        h.mixedB += 2
                        val old = h.hp++
                        val fresh = ++h.hp
                        return old + fresh
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            lua.contains("ktox_safe_call(hn, function(__ktox_r)") &&
                lua.contains("__ktox_r:SetHp(ktox_wrap32(__ktox_r:GetHp() + 5))") &&
                !lua.contains("return __ktox_r:SetHp"),
            "safe compound is the statement inside the safe let, evaluated once and skipped on null:\n$lua",
        )
        assertTrue(
            lua.contains("h.mana_field = ktox_wrap32(h:GetMana() + 3)"),
            "call-getter + field-setter must read the getter and write the field:\n$lua",
        )
        assertTrue(
            lua.contains("h:SetGold(ktox_wrap32(h.gold_field + 2))"),
            "field-getter + call-setter must read the field and call the setter:\n$lua",
        )
        assertTrue(
            lua.contains("local old = ktox_let(h:GetHp(), function(__ktox_old)") &&
                lua.contains("h:SetHp(ktox_wrap32(__ktox_old + 1))") &&
                lua.contains("return __ktox_old"),
            "postfix ++ in value position must yield the OLD value:\n$lua",
        )
        assertTrue(
            lua.contains("local fresh = ktox_let((ktox_wrap32(h:GetHp() + 1)), function(__ktox_new)") &&
                lua.contains("h:SetHp(__ktox_new)") &&
                lua.contains("return __ktox_new"),
            "prefix ++ in value position must yield the NEW value:\n$lua",
        )
    }

    @Test
    fun `mixed properties handle plain writes and inc-dec through the same matrix`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Holder {
                        @get:NativeName("GetMana")
                        @NativeName("mana_field")
                        var mixedA: Int = 0

                        @set:NativeName("SetGold")
                        @NativeName("gold_field")
                        var mixedB: Int = 0
                    }

                    fun exercise(h: Holder): Int {
                        h.mixedA = 9
                        h.let { it.mixedA = 11 }
                        h.mixedA++
                        h.mixedB--
                        val old = h.mixedA++
                        return old
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            lua.contains("h.mana_field = 9"),
            "plain = write of a call-getter/field-setter property must rename the FIELD:\n$lua",
        )
        assertTrue(
            lua.contains("it.mana_field = 11"),
            "the same write through a scope-function `it` must rename too:\n$lua",
        )
        assertTrue(
            lua.contains("h.mana_field = ktox_wrap32(h:GetMana() + 1)"),
            "statement ++ on call-getter/field-setter must read the getter, write the field:\n$lua",
        )
        assertTrue(
            lua.contains("h:SetGold(ktox_wrap32(h.gold_field - 1))"),
            "statement -- on field-getter/call-setter must read the field, call the setter:\n$lua",
        )
        assertTrue(
            lua.contains("local old = ktox_let(h:GetMana(), function(__ktox_old)") &&
                lua.contains("h.mana_field = ktox_wrap32(__ktox_old + 1)"),
            "value-position ++ on a mixed property must run the let-shape with a field write:\n$lua",
        )
    }
}
