package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Safe-call WRITE + STATEMENT shapes. The lowering rewrites `h?.hp = 5` into the safe setter call
 * `h?.SetHp(5)`; lua's statement path guards plain safe method calls with `if recv ~= nil then … end`
 * — the expression form `h and h:Reset()` is NOT a valid Lua statement (this was a latent
 * invalid-output bug for any bare `h?.method()` statement).
 */
class SafeWriteStatementTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-safe-write-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `safe writes and safe call statements emit if-guarded statements`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Holder {
                        @get:NativeName("GetHp")
                        @set:NativeName("SetHp")
                        var hp: Int = 0

                        @NativeName("raw_hp")
                        var rawHp: Int = 0

                        @NativeName("Reset")
                        fun reset() {}
                    }

                    fun poke(h: Holder?) {
                        h?.hp = 5
                        h?.rawHp = 7
                        h?.reset()
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("if h ~= nil then h:SetHp(5) end"), "safe accessor write:\n$lua")
        assertTrue(lua.contains("if h ~= nil then h.raw_hp = 7 end"), "safe renamed-field write:\n$lua")
        assertTrue(lua.contains("if h ~= nil then h:Reset() end"), "safe call statement must be if-guarded:\n$lua")
        assertFalse(lua.contains("h and h:Reset()"), "the invalid and-statement form must be gone:\n$lua")
    }

    @Test
    fun `a safe write on a COMPLEX receiver desugars to a single-eval null-safe block`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Holder {
                        @get:NativeName("GetHp")
                        @set:NativeName("SetHp")
                        var hp: Int = 0
                    }

                    fun find(id: Int): Holder? = null

                    fun poke() {
                        find(3)?.hp = 5
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("local __t0 = find(3)"), "receiver evaluates ONCE into a temp:\n$lua")
        assertFalse(lua.contains("find(3) and find(3)"), "no double-eval and-form:\n$lua")
    }
}
