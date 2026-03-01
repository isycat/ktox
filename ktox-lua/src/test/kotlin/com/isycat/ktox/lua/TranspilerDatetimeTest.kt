package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerDatetimeTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-datetime-test").toFile()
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
    fun `kotlinx datetime import emits ktox_datetime require`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.Clock
            fun test(): Any = Clock.System.now()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_datetime")""")
    }

    @Test
    fun `wildcard kotlinx datetime import emits ktox_datetime require`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.*
            fun test(): Any = Clock.System.now()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_datetime")""")
    }

    @Test
    fun `file without datetime import does not emit ktox_datetime require`() {
        val lua = transpileSource(
            """
            fun test(): Int = 42
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_datetime"), "ktox_datetime should not appear without kotlinx.datetime import")
    }

    // -------------------------------------------------------------------------
    // Clock.System.now()
    // -------------------------------------------------------------------------

    @Test
    fun `Clock System now routes to ktox_datetime dot Clock dot System dot now`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.Clock
            fun test(): Any = Clock.System.now()
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.Clock.System.now()")
    }

    // -------------------------------------------------------------------------
    // Instant
    // -------------------------------------------------------------------------

    @Test
    fun `Instant parse routes to ktox_datetime Instant dot parse`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.Instant
            fun test(): Any = Instant.parse("2024-01-01T00:00:00Z")
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.Instant.parse(")
    }

    @Test
    fun `Instant epochSeconds property routes to ktox_datetime`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.Instant
            fun test(inst: Any): Long {
                val i = inst as Instant
                return i.epochSeconds
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.Instant.epochSeconds(")
    }

    // -------------------------------------------------------------------------
    // LocalDate
    // -------------------------------------------------------------------------

    @Test
    fun `LocalDate constructor routes to ktox_datetime LocalDate new`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.LocalDate
            fun test(): Any = LocalDate(2024, 1, 15)
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.LocalDate.new(2024, 1, 15)")
    }

    @Test
    fun `LocalDate parse routes to ktox_datetime LocalDate dot parse`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.LocalDate
            fun test(): Any = LocalDate.parse("2024-01-15")
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.LocalDate.parse(")
    }

    @Test
    fun `LocalDate year property routes to ktox_datetime date_year`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.LocalDate
            fun test(d: Any): Int {
                val date = d as LocalDate
                return date.year
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.date_year(")
    }

    @Test
    fun `LocalDate dayOfMonth property routes to ktox_datetime`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.LocalDate
            fun test(d: Any): Int {
                val date = d as LocalDate
                return date.dayOfMonth
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.date_dayOfMonth(")
    }

    // -------------------------------------------------------------------------
    // LocalDateTime
    // -------------------------------------------------------------------------

    @Test
    fun `LocalDateTime constructor routes to ktox_datetime LocalDateTime new`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.LocalDateTime
            fun test(): Any = LocalDateTime(2024, 1, 15, 10, 30, 0)
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.LocalDateTime.new(2024, 1, 15, 10, 30, 0)")
    }

    @Test
    fun `LocalDateTime parse routes to ktox_datetime LocalDateTime dot parse`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.LocalDateTime
            fun test(): Any = LocalDateTime.parse("2024-01-15T10:30:00")
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.LocalDateTime.parse(")
    }

    @Test
    fun `LocalDateTime hour property routes to ktox_datetime`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.LocalDateTime
            fun test(dt: Any): Int {
                val ldt = dt as LocalDateTime
                return ldt.hour
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.datetime_hour(")
    }

    // -------------------------------------------------------------------------
    // TimeZone
    // -------------------------------------------------------------------------

    @Test
    fun `TimeZone UTC routes to ktox_datetime TimeZone dot UTC`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.TimeZone
            fun test(): Any = TimeZone.UTC
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.TimeZone.UTC")
    }

    @Test
    fun `TimeZone of routes to ktox_datetime TimeZone dot of`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.TimeZone
            fun test(): Any = TimeZone.of("UTC+5")
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.TimeZone.of(")
    }

    // -------------------------------------------------------------------------
    // DateTimeUnit
    // -------------------------------------------------------------------------

    @Test
    fun `DateTimeUnit DAY routes to ktox_datetime DateTimeUnit dot DAY`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.DateTimeUnit
            fun test(): Any = DateTimeUnit.DAY
            """.trimIndent()
        )
        assertContains(lua, "ktox_datetime.DateTimeUnit.DAY")
    }

    // -------------------------------------------------------------------------
    // No colon syntax for datetime receivers
    // -------------------------------------------------------------------------

    @Test
    fun `datetime receivers use dot syntax not colon`() {
        val lua = transpileSource(
            """
            import kotlinx.datetime.Clock
            fun test(): Any = Clock.System.now()
            """.trimIndent()
        )
        assertFalse(lua.contains(":now()"), "datetime receivers should use dot syntax")
    }
}
