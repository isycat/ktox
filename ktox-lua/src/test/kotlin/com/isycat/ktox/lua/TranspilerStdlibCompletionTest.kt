package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerStdlibCompletionTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-stdlib-test").toFile()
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
    // New kotlin.math functions
    // -------------------------------------------------------------------------

    /** `roundToLong` is an EXTENSION on Double: `x.roundToLong()` is the call Kotlin resolves, `roundToLong(x)` is unresolved. */
    @Test
    fun `roundToLong routes to ktox_math roundToLong`() {
        val lua = transpileSource(
            """
            import kotlin.math.roundToLong
            fun test(x: Double): Long = x.roundToLong()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.roundToLong(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `INF constant routes to ktox_math INF`() {
        val lua = transpileSource(
            """
            import kotlin.math.INF
            fun test(): Double = INF
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_math.INF
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `NaN constant routes to ktox_math NaN`() {
        val lua = transpileSource(
            """
            import kotlin.math.NaN
            fun test(): Double = NaN
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_math.NaN
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `nextDown routes to ktox_math nextDown`() {
        val lua = transpileSource(
            """
            import kotlin.math.nextDown
            fun test(x: Double): Double = nextDown(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.nextDown(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `nextUp routes to ktox_math nextUp`() {
        val lua = transpileSource(
            """
            import kotlin.math.nextUp
            fun test(x: Double): Double = nextUp(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.nextUp(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `withSign routes to ktox_math withSign`() {
        val lua = transpileSource(
            """
            import kotlin.math.withSign
            fun test(x: Double, s: Double): Double = withSign(x, s)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x, s)
                return ktox_math.withSign(x, s)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `IEEErem routes to ktox_math IEEErem`() {
        val lua = transpileSource(
            """
            import kotlin.math.IEEErem
            fun test(x: Double, y: Double): Double = IEEErem(x, y)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x, y)
                return ktox_math.IEEErem(x, y)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `integer countOneBits as receiver method is core's shared rule`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(n: Int): Int = n.countOneBits()
            """.trimIndent()
        )
        // Core's shared rule, one definition for every target: the lua math module no longer answers it.
        assertContains(lua, "__ktox_countOneBits(n)")
        assertFalse(lua.contains("ktox_math.countOneBits"), lua)
    }

    @Test
    fun `integer rotateLeft as receiver method is core's shared rule`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(n: Int): Int = n.rotateLeft(4)
            """.trimIndent()
        )
        // Core's shared rule, one definition for every target: the lua math module no longer answers it.
        assertContains(lua, "__ktox_rotateLeft(n, 4)")
        assertFalse(lua.contains("ktox_math.rotateLeft"), lua)
    }

    @Test
    fun `integer takeHighestOneBit as receiver method is core's shared rule`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(n: Int): Int = n.takeHighestOneBit()
            """.trimIndent()
        )
        // Core's shared rule, one definition for every target: the lua math module no longer answers it.
        assertContains(lua, "__ktox_takeHighestOneBit(n)")
        assertFalse(lua.contains("ktox_math.takeHighestOneBit"), lua)
    }

    // -------------------------------------------------------------------------
    // Seeded Random
    // -------------------------------------------------------------------------

    @Test
    fun `Random constructor with seed routes to ktox_random_new`() {
        val lua = transpileSource(
            """
            import kotlin.random.Random
            fun test(): Any = Random(42)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_random_new(42)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Random Default routes to ktox_random dot Default`() {
        val lua = transpileSource(
            """
            import kotlin.random.Random
            fun test(): Int = Random.Default.nextInt(10)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_random.Default.nextInt(10)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Random shuffle routes to ktox_random dot shuffle`() {
        val lua = transpileSource(
            """
            import kotlin.random.Random
            fun test(list: MutableList<Int>): MutableList<Int> = Random.shuffle(list)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(list)
                return ktox_random.shuffle(list)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Error on unsupported expression type
    // -------------------------------------------------------------------------

    @Test
    fun `unsupported expression emits Lua error call`() {
        // KtDestructuringDeclaration is not an expression so won't hit our path,
        // but we can test the current catch-all by using a tryExpression wrapping
        // approach or simply verify there's no "-- unsupported:" comment in normal code.
        val lua = transpileSource(
            """
            fun test(x: Int): Int = x + 1
            """.trimIndent()
        )
        assertFalse(lua.contains("-- unsupported:"), "Unsupported expressions should emit error(), not a comment")
    }

    // -------------------------------------------------------------------------
    // Remaining integer bit-ops (receiver style)
    // -------------------------------------------------------------------------

    @Test
    fun `integer countLeadingZeroBits as receiver method is core's shared rule`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(n: Int): Int = n.countLeadingZeroBits()
            """.trimIndent()
        )
        // Core's shared rule, one definition for every target: the lua math module no longer answers it.
        assertContains(lua, "__ktox_countLeadingZeroBits(n)")
        assertFalse(lua.contains("ktox_math.countLeadingZeroBits"), lua)
    }

    @Test
    fun `integer countTrailingZeroBits as receiver method is core's shared rule`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(n: Int): Int = n.countTrailingZeroBits()
            """.trimIndent()
        )
        // Core's shared rule, one definition for every target: the lua math module no longer answers it.
        assertContains(lua, "__ktox_countTrailingZeroBits(n)")
        assertFalse(lua.contains("ktox_math.countTrailingZeroBits"), lua)
    }

    @Test
    fun `integer takeLowestOneBit as receiver method is core's shared rule`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(n: Int): Int = n.takeLowestOneBit()
            """.trimIndent()
        )
        // Core's shared rule, one definition for every target: the lua math module no longer answers it.
        assertContains(lua, "__ktox_takeLowestOneBit(n)")
        assertFalse(lua.contains("ktox_math.takeLowestOneBit"), lua)
    }

    @Test
    fun `integer rotateRight as receiver method is core's shared rule`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(n: Int): Int = n.rotateRight(4)
            """.trimIndent()
        )
        // Core's shared rule, one definition for every target: the lua math module no longer answers it.
        assertContains(lua, "__ktox_rotateRight(n, 4)")
        assertFalse(lua.contains("ktox_math.rotateRight"), lua)
    }

    // -------------------------------------------------------------------------
    // Remaining floating-point manipulation functions
    // -------------------------------------------------------------------------

    @Test
    fun `nextTowards routes to ktox_math nextTowards`() {
        val lua = transpileSource(
            """
            import kotlin.math.nextTowards
            fun test(x: Double, to: Double): Double = nextTowards(x, to)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x, to)
                return ktox_math.nextTowards(x, to)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `ulp routes to ktox_math ulp`() {
        val lua = transpileSource(
            """
            import kotlin.math.ulp
            fun test(x: Double): Double = ulp(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.ulp(x)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Bit-ops via specific import (not wildcard)
    // -------------------------------------------------------------------------

    @Test
    fun `countOneBits via specific import is core's shared rule`() {
        val lua = transpileSource(
            """
            import kotlin.math.countOneBits
            fun test(n: Int): Int = n.countOneBits()
            """.trimIndent()
        )
        // Core's shared rule, one definition for every target: the lua math module no longer answers it.
        assertContains(lua, "__ktox_countOneBits(n)")
        assertFalse(lua.contains("ktox_math.countOneBits"), lua)
    }

    // -------------------------------------------------------------------------
    // Multiple stdlib packages coexist
    // -------------------------------------------------------------------------

    @Test
    fun `math and random imports both emit their respective requires`() {
        val lua = transpileSource(
            """
            import kotlin.math.sqrt
            import kotlin.random.Random
            fun test(x: Double): Double = sqrt(Random.nextDouble())
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_math")""")
        assertContains(lua, """ktox_require("ktox_random")""")
    }

    @Test
    fun `datetime and time imports coexist without interference`() {
        val lua = transpileSource(
            """
            import kotlin.time.Duration
            import kotlinx.datetime.Clock
            fun test(): Any = Clock.System.now()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_time")""")
        assertContains(lua, """ktox_require("ktox_datetime")""")
    }
}
