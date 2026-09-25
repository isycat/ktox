package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Kotlin evaluates a compound-write / inc-dec RECEIVER exactly once. Complex receivers hoist into a
 * synthesized local (`local __ktox_recvN = ...`) before the get+set pair; the hoisted subtree itself
 * still lowers (renames apply). Simple name/this receivers skip the hoist.
 */
class LoweringReceiverHoistTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-hoist-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `complex receivers of compound writes and inc-dec evaluate exactly once`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Holder {
                        @get:NativeName("GetHp")
                        @set:NativeName("SetHp")
                        var hp: Int = 0
                    }

                    object Registry {
                        @NativeName("Find")
                        fun find(): Holder = Holder()
                    }

                    fun exercise() {
                        Registry.find().hp += 5
                        Registry.find().hp++
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            lua.contains("local __ktox_recv0 = Registry.Find()") &&
                lua.contains("__ktox_recv0:SetHp(ktox_wrap32(__ktox_recv0:GetHp() + 5))"),
            "compound write must hoist the complex receiver:\n$lua",
        )
        assertTrue(
            lua.contains("local __ktox_recv1 = Registry.Find()") &&
                lua.contains("__ktox_recv1:SetHp(ktox_wrap32(__ktox_recv1:GetHp() + 1))"),
            "statement ++ must hoist the complex receiver:\n$lua",
        )
        // Count CALLS only — the bodied @NativeName member also (correctly) emits its
        // definition line `function Registry.Find()`, which must not count as an evaluation.
        assertEquals(2, lua.split("= Registry.Find()").size - 1, "each receiver evaluates ONCE:\n$lua")
    }
}
