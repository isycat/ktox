package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerRandomTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-random-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file)
    }

    // -------------------------------------------------------------------------
    // Require emission
    // -------------------------------------------------------------------------

    @Test
    fun `kotlin random import emits ktox_random require`() {
        val lua = transpileSource(
            """
            import kotlin.random.Random
            fun test(): Int = Random.nextInt(100)
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_random")""")
    }

    @Test
    fun `file without random import does not emit ktox_random require`() {
        val lua = transpileSource(
            """
            fun test(): Int = 42
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_random"), "ktox_random should not appear without kotlin.random import")
    }

    // -------------------------------------------------------------------------
    // Method routing
    // -------------------------------------------------------------------------

    @Test
    fun `Random nextInt routes to ktox_random dot nextInt`() {
        val lua = transpileSource(
            """
            import kotlin.random.Random
            fun test(): Int = Random.nextInt(100)
            """.trimIndent()
        )
        assertContains(lua, "ktox_random.nextInt(100)")
    }

    @Test
    fun `Random nextDouble routes to ktox_random dot nextDouble`() {
        val lua = transpileSource(
            """
            import kotlin.random.Random
            fun test(): Double = Random.nextDouble()
            """.trimIndent()
        )
        assertContains(lua, "ktox_random.nextDouble()")
    }

    @Test
    fun `Random nextBoolean routes to ktox_random dot nextBoolean`() {
        val lua = transpileSource(
            """
            import kotlin.random.Random
            fun test(): Boolean = Random.nextBoolean()
            """.trimIndent()
        )
        assertContains(lua, "ktox_random.nextBoolean()")
    }

    @Test
    fun `Random does not emit colon call`() {
        val lua = transpileSource(
            """
            import kotlin.random.Random
            fun test(): Int = Random.nextInt(10)
            """.trimIndent()
        )
        assertFalse(lua.contains("Random:nextInt"), "Random should use dot syntax, not colon syntax")
    }
}
