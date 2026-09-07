package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * pocket2 KTOX-ISSUES #9: two bodied Kotlin overloads in one scope emitted two definitions of
 * the SAME lua name — the second silently overwrote the first (a delegating overload became a
 * self-recursive call). Colliding overload definitions are now rejected at transpile time.
 */
class OverloadCollisionTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-overload-collision-test").toFile()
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
    fun `bodied top-level overloads are rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    fun createTimer(delay: Float): Int {
                        return 1
                    }

                    fun createTimer(delay: Float, repeats: Int): Int {
                        return createTimer(delay) + repeats
                    }
                    """,
                )
            }
        assertContains(ex.message ?: "", "createTimer")
    }

    @Test
    fun `bodied member overloads emit one definition per parameter list`() {
        val lua =
            transpileSource(
                """
                object Timers {
                    fun createTimer(delay: Float): Int {
                        return 1
                    }

                    fun createTimer(delay: Float, repeats: Int): Int {
                        return 2
                    }

                    fun both(): Int = createTimer(1f) + createTimer(1f, 2)
                }
                """,
            )
        assertContains(lua, "function Timers.createTimer_Float(", message = "the one-parameter overload owes its own slot:\n$lua")
        assertContains(lua, "function Timers.createTimer_Float_Int(", message = "…and so does the two-parameter one:\n$lua")
        assertContains(lua, "createTimer_Float(1", message = "the one-argument call reaches its overload:\n$lua")
        assertContains(lua, "createTimer_Float_Int(1", message = "the two-argument call reaches its overload:\n$lua")
        assertFalse(
            lua.contains("function Timers.createTimer("),
            "no unsuffixed definition may exist beside the overloads — it would answer for whichever loaded last:\n$lua",
        )
    }

    @Test
    fun `operator overloads that would take a suffix are rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    class V(val n: Int) {
                        operator fun plus(o: V): V = V(n + o.n)

                        operator fun plus(d: Int): V = V(n + d)
                    }

                    fun use(): Int = (V(1) + V(2) + 3).n
                    """,
                )
            }
        assertContains(ex.message ?: "", "operator 'plus'")
    }

    @Test
    fun `a binding among bodied overloads is rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    import com.isycat.ktox.annotations.externalSource

                    class Engine {
                        fun go(x: Int): Int = externalSource()

                        fun go(s: String): Int = 1
                    }

                    fun use(): Int = Engine().go(1) + Engine().go("s")
                    """,
                )
            }
        assertContains(ex.message ?: "", "binds an engine member")
    }

    @Test
    fun `two inherited roots sharing one emitted name are rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    interface Left {
                        fun f(x: Int): String = "left"
                    }

                    interface Right {
                        fun f(s: String): String = "right"
                    }

                    class Both : Left, Right

                    fun use(): String = Both().f(1) + Both().f("s")
                    """,
                )
            }
        assertContains(ex.message ?: "", "two different members under one name")
        assertContains(ex.message ?: "", "'f'")
    }

    @Test
    fun `delegating an overloaded member by is rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    interface I {
                        fun f(x: Int): String

                        fun f(s: String): String
                    }

                    class W(d: I) : I by d
                    """,
                )
            }
        assertContains(ex.message ?: "", "is overloaded")
    }

    @Test
    fun `extern overloads with distinct NativeNames stay supported`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                @NativeName("AddByName") external fun addThing(name: String)
                @NativeName("AddByCount") external fun addThing(count: Int)

                fun use() {
                    addThing("x")
                    addThing(5)
                }
                """,
            )
        assertContains(lua, "AddByName(\"x\")")
        assertContains(lua, "AddByCount(5)")
    }

    @Test
    fun `same name in different scopes does not collide`() {
        val lua =
            transpileSource(
                """
                fun reset() {
                }

                class Round {
                    fun reset() {
                    }
                }
                """,
            )
        assertContains(lua, "function reset()")
        assertContains(lua, "function Round:reset()")
    }

    @Test
    fun `local function shadowing a top-level name does not collide`() {
        val lua =
            transpileSource(
                """
                fun helper(): Int {
                    return 1
                }

                fun outer(): Int {
                    fun helper(): Int {
                        return 2
                    }
                    return helper()
                }
                """,
            )
        assertContains(lua, "function outer()")
    }
}
