package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A SCOPE FUNCTION on a nullable receiver inside a temp chain — `x?.apply { … } ?: return`.
 *
 * The direct path and the statement path both rebind the lambda's receiver; the temp-chain path
 * (which any elvis/assignment context routes through) had no branch for them at all, so it fell
 * through to the generic method call and emitted `__t0:apply(function() … end)`: a nil METHOD on
 * the value, and the body's `self` bound to whatever enclosed it. In pocket2 that was a live
 * "attempt to call method 'apply' (a nil value)" the moment a player equipped an empty move slot
 * (#215).
 */
class SafeScopeFunctionChainTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-safe-scope-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `apply and run on a nullable receiver rebind the receiver inside a temp chain`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Slot {
                        var index: Int = 0
                        fun reset() {}
                        fun label(): String = "slot"
                    }

                    fun find(n: Int): Slot? = if (n > 0) Slot() else null

                    fun equip(n: Int): Int {
                        find(n)?.apply {
                            index = n
                            reset()
                        } ?: return -1
                        return 0
                    }

                    fun name(n: Int): String = find(n)?.run { label() } ?: "none"

                    fun tagged(n: Int): String = find(n)?.let { it.label() } ?: "none"
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertFalse(lua.contains(":apply("), "apply must never be a method call on the value:\n$lua")
        assertFalse(lua.contains(":run("), "run must never be a method call on the value:\n$lua")
        assertTrue(lua.contains("ktox_apply(__t0, function(self)"), "apply rebinds self:\n$lua")
        assertTrue(
            Regex("""\(function\(self\)[\s\S]*?end\)\(__t0\)""").containsMatchIn(lua),
            "run calls the body with the receiver:\n$lua",
        )
        // let keeps its existing argument-scoped lowering — this fix claims only apply/run.
        assertTrue(lua.contains("ktox_let("), "let still routes through the lib helper:\n$lua")
    }
}
