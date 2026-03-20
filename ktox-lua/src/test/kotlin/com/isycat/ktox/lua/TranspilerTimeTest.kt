package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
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
        return transpiler.transpile(file, allSourceFiles = listOf(file))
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
        assertContains(
            lua,
            """
            function test()
                return ktox_time.Duration.inWholeMilliseconds(ktox_time.Duration.seconds(5))
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration milliseconds routes to ktox_time Duration dot milliseconds`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.milliseconds(500).inWholeMilliseconds
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_time.Duration.inWholeMilliseconds(ktox_time.Duration.milliseconds(500))
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `TimeSource Monotonic routes to ktox_time TimeSource dot Monotonic`() {
        val lua = transpileSource(
            """
            import kotlin.time.TimeSource
            fun test(): Any = TimeSource.Monotonic.markNow()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_time.TimeSource.Monotonic.markNow()
            end
            """.trimIndent(),
        )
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
        assertContains(
            lua,
            """
            function test()
                local d = ktox_time.Duration.seconds(5)
                return ktox_time.Duration.inWholeMilliseconds(d)
            end
            """.trimIndent(),
        )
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
        assertContains(
            lua,
            """
            function test()
                local d = ktox_time.Duration.minutes(1)
                return ktox_time.Duration.inWholeSeconds(d)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // All Duration factory functions
    // -------------------------------------------------------------------------

    @Test
    fun `Duration nanoseconds routes to ktox_time Duration dot nanoseconds`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.nanoseconds(1000).inWholeNanoseconds
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_time.Duration.inWholeNanoseconds(ktox_time.Duration.nanoseconds(1000))
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration microseconds routes to ktox_time Duration dot microseconds`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.microseconds(100).inWholeNanoseconds
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_time.Duration.inWholeNanoseconds(ktox_time.Duration.microseconds(100))
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration minutes routes to ktox_time Duration dot minutes`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.minutes(2).inWholeSeconds
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_time.Duration.inWholeSeconds(ktox_time.Duration.minutes(2))
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration hours routes to ktox_time Duration dot hours`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.hours(1).inWholeMinutes
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_time.Duration.inWholeMinutes(ktox_time.Duration.hours(1))
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration days routes to ktox_time Duration dot days`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long = Duration.days(7).inWholeHours
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_time.Duration.inWholeHours(ktox_time.Duration.days(7))
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // All Duration inWhole* properties
    // -------------------------------------------------------------------------

    @Test
    fun `Duration inWholeNanoseconds property routes to ktox_time Duration function`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long {
                val d = Duration.seconds(1)
                return d.inWholeNanoseconds
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local d = ktox_time.Duration.seconds(1)
                return ktox_time.Duration.inWholeNanoseconds(d)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration inWholeMicroseconds property routes to ktox_time Duration function`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long {
                val d = Duration.seconds(1)
                return d.inWholeMicroseconds
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local d = ktox_time.Duration.seconds(1)
                return ktox_time.Duration.inWholeMicroseconds(d)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration inWholeMinutes property routes to ktox_time Duration function`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long {
                val d = Duration.hours(2)
                return d.inWholeMinutes
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local d = ktox_time.Duration.hours(2)
                return ktox_time.Duration.inWholeMinutes(d)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration inWholeHours property routes to ktox_time Duration function`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long {
                val d = Duration.days(1)
                return d.inWholeHours
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local d = ktox_time.Duration.days(1)
                return ktox_time.Duration.inWholeHours(d)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration inWholeDays property routes to ktox_time Duration function`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Long {
                val d = Duration.hours(48)
                return d.inWholeDays
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local d = ktox_time.Duration.hours(48)
                return ktox_time.Duration.inWholeDays(d)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Duration inSeconds property routes to ktox_time Duration function`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            fun test(): Double {
                val d = Duration.milliseconds(1500)
                return d.inSeconds
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local d = ktox_time.Duration.milliseconds(1500)
                return ktox_time.Duration.inSeconds(d)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // TimeMark
    // -------------------------------------------------------------------------

    @Test
    fun `TimeMark elapsedNow property routes to ktox_time timeMark_elapsedNow`() {
        val lua = transpileSource(
            """
            import kotlin.time.TimeSource
            fun test(): Long {
                val mark = TimeSource.Monotonic.markNow()
                return mark.elapsedNow
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local mark = ktox_time.TimeSource.Monotonic.markNow()
                return ktox_time.timeMark_elapsedNow(mark)
            end
            """.trimIndent(),
        )
    }
}
