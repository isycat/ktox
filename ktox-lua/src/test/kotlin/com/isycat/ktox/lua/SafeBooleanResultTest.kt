package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The `recv ~= nil and call or nil` idiom degrades a `false` result to `nil`. Safe calls whose result
 * type is KNOWN Boolean (classified at lowering: stdlib fixed-return table or classpath resolution)
 * route through the false-preserving `ktox_safe_result` helper; everything else keeps the cheap idiom.
 */
class SafeBooleanResultTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-safe-boolean-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `a safe Boolean-returning stdlib call preserves false`() {
        val lua =
            transpile(
                """
                fun has(xs: List<Int>?): Boolean? {
                    return xs?.contains(3)
                }
                """.trimIndent(),
            )
        assertTrue(
            lua.contains("ktox_safe_result(xs, function() return ktox_contains(xs, 3) end)"),
            "Boolean-returning safe call must use the false-preserving helper:\n$lua",
        )
    }

    @Test
    fun `a safe non-Boolean stdlib call keeps the cheap idiom`() {
        val lua =
            transpile(
                """
                fun firstWord(s: String?): List<String>? {
                    return s?.split(" ")
                }
                """.trimIndent(),
            )
        assertTrue(
            lua.contains("s ~= nil and ktox_split(s, \" \") or nil"),
            "non-Boolean safe call keeps the and/or idiom:\n$lua",
        )
    }

    @Test
    fun `a safe instance Boolean method keeps the precise and-form`() {
        // Instance receivers are never `false`, so `h and h:IsAlive()` is already false-preserving.
        val lua =
            transpile(
                """
                class Hero {
                    @NativeName("IsAlive")
                    fun isAlive(): Boolean = true
                }

                fun alive(h: Hero?): Boolean? {
                    return h?.isAlive()
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("h and h:IsAlive()"), "instance safe call keeps the and-form:\n$lua")
    }
}
