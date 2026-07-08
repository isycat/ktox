package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Regressions for STDLIB fixed-return-type inference (`s.split(…)` → List, `xs.filter { … }` → List):
 * locals initialized from these calls must get Lua's 0→1 list-index conversion — without it,
 * `parts[1]` reads the WRONG element (Kotlin 0-based index used verbatim against a 1-based table).
 */
class StdlibReturnTypeInferenceTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-stdlib-return-test").toFile()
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
    fun `indexing a split result gets the 0-to-1 conversion`() {
        val lua =
            transpile(
                """
                fun second(s: String): String {
                    val parts = s.split(" ")
                    return parts[1]
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("parts[(1) + 1]"), "split() local must be list-indexed:\n$lua")
    }

    @Test
    fun `indexing a filter result gets the 0-to-1 conversion`() {
        val lua =
            transpile(
                """
                fun firstEven(xs: List<Int>): Int {
                    val evens = xs.filter { it % 2 == 0 }
                    return evens[0]
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("evens[(0) + 1]"), "filter() local must be list-indexed:\n$lua")
    }

    @Test
    fun `a split result routes mutable-collection-ambiguous names to the helper`() {
        // `contains` on a split-typed local must stay the ktox helper, not degrade to a method call.
        val lua =
            transpile(
                """
                fun has(s: String, word: String): Boolean {
                    val parts = s.split(" ")
                    return parts.contains(word)
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("ktox_contains(parts, word)"), "split() local keeps helper routing:\n$lua")
    }
}
