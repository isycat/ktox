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
    fun `a user member function named add is NOT hijacked into the collection helper`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Tracker {
                        fun add(x: Int) {}
                    }

                    fun track(t: Tracker) {
                        t.add(5)
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("t:add(5)"), "user member `add` must stay a method call:\n$lua")
        assertFalse(lua.contains("ktox_add(t"), "user member `add` must not route to the helper:\n$lua")
    }

    @Test
    fun `a user member function named filter is NOT hijacked into the collection helper`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Sieve {
                        fun filter(x: Int): Int = x
                    }

                    fun run(s: Sieve): Int {
                        return s.filter(3)
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("s:filter(3)"), "user member `filter` must stay a method call:\n$lua")
        assertFalse(lua.contains("ktox_filter(s"), "user member `filter` must not route to the helper:\n$lua")
    }

    @Test
    fun `a real list add still routes to the collection helper`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    fun push(items: MutableList<Int>) {
                        items.add(7)
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("ktox_add(items, 7)"), "stdlib list `.add` must still route to the helper:\n$lua")
    }

    @Test
    fun `a top-level non-extension function does not shadow-suppress a stdlib lowering`() {
        // A top-level `fun count()` can never be the target of `xs.count()` (Kotlin resolves a
        // qualified call only to a member or extension) — the stdlib lowering must survive.
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    fun count(): Int = 0

                    fun tally(items: List<Int>): Int {
                        return items.count()
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("ktox_count(items)"), "top-level `fun count` must not suppress the lowering:\n$lua")
    }

    @Test
    fun `a user top-level function named listOf is NOT hijacked into a table literal`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    fun listOf(x: Int): Int = x

                    fun make(): Int {
                        return listOf(3)
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("listOf(3)"), "user `fun listOf` must stay a function call:\n$lua")
        assertFalse(lua.contains("return {3}"), "user `fun listOf` must not become a table literal:\n$lua")
    }

    @Test
    fun `a real listOf still lowers to a table literal`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    fun make(): List<Int> {
                        return listOf(1, 2)
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("{1, 2}"), "stdlib listOf must still lower to a table literal:\n$lua")
    }

    @Test
    fun `a user top-level function named minOf is NOT hijacked into ktox_math`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    fun minOf(a: Int, b: Int): Int = if (a < b) a else b

                    fun pick(a: Int, b: Int): Int {
                        return minOf(a, b)
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("minOf(a, b)"), "user `fun minOf` must stay a function call:\n$lua")
        assertFalse(lua.contains("ktox_math.min(a, b)"), "user `fun minOf` must not route to ktox_math:\n$lua")
    }

    @Test
    fun `a named infix call resolves the member's @NativeName`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Vec(val x: Int) {
                        @NativeName("AddVec")
                        infix fun plusVec(o: Vec): Vec = Vec(x + o.x)
                    }

                    fun combine(a: Vec, b: Vec): Vec {
                        return a plusVec b
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("a:AddVec(b)"), "named infix must resolve @NativeName:\n$lua")
        assertFalse(lua.contains("plusVec("), "the source name must not survive to emission:\n$lua")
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
