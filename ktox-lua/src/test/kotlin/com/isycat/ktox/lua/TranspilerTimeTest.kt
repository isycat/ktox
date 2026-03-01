package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerTimeTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-time-test").toFile()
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
    fun `kotlin time Duration import emits ktox_time require`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.seconds(5).inWholeMilliseconds
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_time")""")
    }

    @Test
    fun `wildcard kotlin time import emits ktox_time require`() {
        val lua = transpileSource(
            """
            import kotlin.time.*
            fun test(): Long = Duration.seconds(5).inWholeMilliseconds
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_time")""")
    }

    @Test
    fun `file without time import does not emit ktox_time require`() {
        val lua = transpileSource(
            """
            fun test(): Int = 42
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_time"), "ktox_time should not appear without kotlin.time import")
    }

    // -------------------------------------------------------------------------
    // Method routing
    // -------------------------------------------------------------------------

    @Test
    fun `Duration seconds routes to ktox_time Duration dot seconds`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.seconds(5).inWholeMilliseconds
            """.trimIndent()
        )
        assertContains(lua, "ktox_time.Duration.seconds(5)")
    }

    @Test
    fun `Duration milliseconds routes to ktox_time Duration dot milliseconds`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.milliseconds(500).inWholeMilliseconds
            """.trimIndent()
        )
        assertContains(lua, "ktox_time.Duration.milliseconds(500)")
    }

    @Test
    fun `TimeSource Monotonic routes to ktox_time TimeSource dot Monotonic`() {
        val lua = transpileSource(
            """
            import kotlin.time.TimeSource
            fun test(): Any = TimeSource.Monotonic.markNow()
            """.trimIndent()
        )
        assertContains(lua, "ktox_time.TimeSource.Monotonic.markNow()")
    }

    @Test
    fun `Duration does not emit colon call`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.seconds(1).inWholeMilliseconds
            """.trimIndent()
        )
        assertFalse(lua.contains("Duration:seconds"), "Duration should use dot syntax, not colon syntax")
    }

    @Test
    fun `Duration inWholeMilliseconds property routes to ktox_time Duration function`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long {
                val d = Duration.seconds(5)
                return d.inWholeMilliseconds
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_time.Duration.inWholeMilliseconds(d)")
    }

    @Test
    fun `Duration inWholeSeconds property routes to ktox_time Duration function`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long {
                val d = Duration.minutes(1)
                return d.inWholeSeconds
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_time.Duration.inWholeSeconds(d)")
    }
}
