package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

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
    fun `bodied member overloads are rejected loudly`() {
        assertFailsWith<KtoxUnsupportedException> {
            transpileSource(
                """
                object Timers {
                    fun createTimer(delay: Float): Int {
                        return 1
                    }

                    fun createTimer(delay: Float, repeats: Int): Int {
                        return 2
                    }
                }
                """,
            )
        }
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
