package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regressions for STDLIB_ELIGIBLE classification (IR step 5b): the languages' NAME-BASED stdlib
 * property lowerings (`size` → `#recv`, Pair indices, …) may only fire when the lowering classified
 * the access as claimed by NO user symbol. A user member that merely shares a stdlib-ish name must
 * emit as a plain member access.
 */
class LoweringStdlibEligibleTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-stdlib-eligible-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `a user member named size is NOT hijacked into a length lowering`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Backpack(val size: Int)

                    fun report(b: Backpack): Int {
                        return b.size
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("b.size"), "user member `size` must stay a plain field access:\n$lua")
        assertFalse(lua.contains("#(b)"), "user member `size` must not become a # length lowering:\n$lua")
    }

    @Test
    fun `a user member named first is NOT hijacked into a Pair index`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Queue(val first: String)

                    fun peek(q: Queue): String {
                        return q.first
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("q.first"), "user member `first` must stay a plain field access:\n$lua")
        assertFalse(lua.contains("q[1]"), "user member `first` must not become a Pair index:\n$lua")
    }

    @Test
    fun `a real list size still lowers to the length operator`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    fun count(items: List<Int>): Int {
                        return items.size
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("#(items)"), "stdlib list `.size` must still lower to #:\n$lua")
    }
}
