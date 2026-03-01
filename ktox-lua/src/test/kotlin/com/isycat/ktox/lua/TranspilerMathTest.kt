package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerMathTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-math-test").toFile()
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
    fun `wildcard kotlin math import emits ktox_math require`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(x: Double) = sqrt(x)
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_math")""")
    }

    @Test
    fun `specific kotlin math import emits ktox_math require`() {
        val lua = transpileSource(
            """
            import kotlin.math.sqrt
            fun test(x: Double) = sqrt(x)
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_math")""")
    }

    @Test
    fun `file without kotlin math import does not emit ktox_math require`() {
        val lua = transpileSource(
            """
            fun test(x: Double) = x + 1
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_math"), "ktox_math should not appear without kotlin.math import")
    }

    // -------------------------------------------------------------------------
    // Function routing
    // -------------------------------------------------------------------------

    @Test
    fun `sqrt call routes to ktox_math dot sqrt`() {
        val lua = transpileSource(
            """
            import kotlin.math.sqrt
            fun test(x: Double): Double = sqrt(x)
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.sqrt(x)")
    }

    @Test
    fun `abs call routes to ktox_math dot abs`() {
        val lua = transpileSource(
            """
            import kotlin.math.abs
            fun test(x: Double): Double = abs(x)
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.abs(x)")
    }

    @Test
    fun `wildcard import routes all math functions`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(x: Double): Double = sin(cos(x))
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.sin(")
        assertContains(lua, "ktox_math.cos(")
    }

    @Test
    fun `max and min route to ktox_math`() {
        val lua = transpileSource(
            """
            import kotlin.math.max
            import kotlin.math.min
            fun test(a: Int, b: Int): Int = max(a, min(a, b))
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.max(")
        assertContains(lua, "ktox_math.min(")
    }

    // -------------------------------------------------------------------------
    // Constants
    // -------------------------------------------------------------------------

    @Test
    fun `PI constant routes to ktox_math dot PI`() {
        val lua = transpileSource(
            """
            import kotlin.math.PI
            fun test(): Double = PI
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.PI")
    }

    @Test
    fun `E constant routes to ktox_math dot E`() {
        val lua = transpileSource(
            """
            import kotlin.math.E
            fun test(): Double = E
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.E")
    }
}
