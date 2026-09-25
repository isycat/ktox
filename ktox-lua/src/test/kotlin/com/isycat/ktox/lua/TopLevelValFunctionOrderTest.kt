package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #21: top-level declarations emit and RUN in source order — a
 * `val X = buildX()` declared before `fun buildX()` called a nil global at require time
 * (silent until the file is loaded). Function definitions are side-effect-free, so Lua
 * emission hoists them above the vals/statements (Kotlin semantics: all top-level
 * functions are in scope for every property initializer).
 */
class TopLevelValFunctionOrderTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-val-fun-order-test").toFile()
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
    fun `top-level function defined after a val that calls it emits BEFORE the val`() {
        val lua =
            transpileSource(
                """
                val CONFIG = buildConfig()

                fun buildConfig(): Int {
                    return 42
                }
                """,
            )
        val funIdx = lua.indexOf("function buildConfig(")
        val valIdx = lua.indexOf("CONFIG = buildConfig()")
        assertTrue(funIdx >= 0, "function must be emitted:\n$lua")
        assertTrue(valIdx >= 0, "val must be emitted:\n$lua")
        assertTrue(funIdx < valIdx, "function definition must precede the val initializer:\n$lua")
    }

    @Test
    fun `val ordering among themselves is preserved`() {
        val lua =
            transpileSource(
                """
                val A = base()
                val B = A + 1

                fun base(): Int {
                    return 1
                }
                """,
            )
        val aIdx = lua.indexOf("A = base()")
        val bIdx = lua.indexOf("B = ktox_wrap32(A + 1)")
        val funIdx = lua.indexOf("function base(")
        assertTrue(funIdx in 0 until aIdx, "function first:\n$lua")
        assertTrue(aIdx in 0 until bIdx, "vals keep their relative source order:\n$lua")
    }
}
