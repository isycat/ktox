package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #32: the 0→1 list-index conversion (`xs[i]` → `xs[(i) + 1]`) fired only
 * when the receiver's List type was DIRECTLY resolvable. Property chains (`cfg.types[0]`) and
 * Elvis-typed locals (`val fx = x ?: listOf()`) emitted RAW `[0]` — nil / wrong element at
 * runtime.
 */
class IndexConversionReceiverTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-index-receiver-test").toFile()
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
    fun `property-chain list receiver gets the index conversion`() {
        val lua =
            transpileSource(
                """
                class Config {
                    val types: List<String> = listOf("a", "b")
                }

                fun first(cfg: Config): String {
                    return cfg.types[0]
                }
                """,
            )
        assertTrue(
            lua.contains("cfg.types[(0) + 1]"),
            "property-chain list index must convert 0-based to 1-based:\n$lua",
        )
    }

    @Test
    fun `elvis-typed local list receiver gets the index conversion`() {
        val lua =
            transpileSource(
                """
                fun first(xs: List<String>?): String {
                    val fx = xs ?: listOf()
                    return fx[0]
                }
                """,
            )
        assertTrue(
            lua.contains("fx[(0) + 1]"),
            "elvis-initialised list local must convert the index:\n$lua",
        )
    }
}
