package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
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
        return transpiler.transpile(file, allSourceFiles = listOf(file))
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
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.sqrt(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `abs call routes to ktox_math dot abs`() {
        val lua = transpileSource(
            """
            import kotlin.math.abs
            fun test(x: Double): Double = abs(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.abs(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `wildcard import routes all math functions`() {
        val lua = transpileSource(
            """
            import kotlin.math.*
            fun test(x: Double): Double = sin(cos(x))
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.sin(ktox_math.cos(x))
            end
            """.trimIndent(),
        )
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
        assertContains(
            lua,
            """
            function test(a, b)
                return ktox_math.max(a, ktox_math.min(a, b))
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Constants
    // -------------------------------------------------------------------------

    @Test
    fun `PI is the double it is, as core writes it for every target`() {
        val lua = transpileSource(
            """
            import kotlin.math.PI
            fun test(): Double = PI
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return 3.141592653589793
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `E is the double it is, as core writes it for every target`() {
        val lua = transpileSource(
            """
            import kotlin.math.E
            fun test(): Double = E
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return 2.718281828459045
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Trigonometric functions
    // -------------------------------------------------------------------------

    @Test
    fun `sin call routes to ktox_math dot sin`() {
        val lua = transpileSource(
            """
            import kotlin.math.sin
            fun test(x: Double): Double = sin(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.sin(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `cos call routes to ktox_math dot cos`() {
        val lua = transpileSource(
            """
            import kotlin.math.cos
            fun test(x: Double): Double = cos(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.cos(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `tan call routes to ktox_math dot tan`() {
        val lua = transpileSource(
            """
            import kotlin.math.tan
            fun test(x: Double): Double = tan(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.tan(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `asin call routes to ktox_math dot asin`() {
        val lua = transpileSource(
            """
            import kotlin.math.asin
            fun test(x: Double): Double = asin(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.asin(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `acos call routes to ktox_math dot acos`() {
        val lua = transpileSource(
            """
            import kotlin.math.acos
            fun test(x: Double): Double = acos(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.acos(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `atan call routes to ktox_math dot atan`() {
        val lua = transpileSource(
            """
            import kotlin.math.atan
            fun test(x: Double): Double = atan(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.atan(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `atan2 call routes to ktox_math dot atan2`() {
        val lua = transpileSource(
            """
            import kotlin.math.atan2
            fun test(y: Double, x: Double): Double = atan2(y, x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(y, x)
                return ktox_math.atan2(y, x)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Hyperbolic functions
    // -------------------------------------------------------------------------

    @Test
    fun `sinh routes to ktox_math dot sinh`() {
        val lua = transpileSource(
            """
            import kotlin.math.sinh
            fun test(x: Double): Double = sinh(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.sinh(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `cosh routes to ktox_math dot cosh`() {
        val lua = transpileSource(
            """
            import kotlin.math.cosh
            fun test(x: Double): Double = cosh(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.cosh(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `tanh routes to ktox_math dot tanh`() {
        val lua = transpileSource(
            """
            import kotlin.math.tanh
            fun test(x: Double): Double = tanh(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.tanh(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `asinh routes to ktox_math dot asinh`() {
        val lua = transpileSource(
            """
            import kotlin.math.asinh
            fun test(x: Double): Double = asinh(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.asinh(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `acosh routes to ktox_math dot acosh`() {
        val lua = transpileSource(
            """
            import kotlin.math.acosh
            fun test(x: Double): Double = acosh(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.acosh(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `atanh routes to ktox_math dot atanh`() {
        val lua = transpileSource(
            """
            import kotlin.math.atanh
            fun test(x: Double): Double = atanh(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.atanh(x)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Exponential / logarithm functions
    // -------------------------------------------------------------------------

    @Test
    fun `exp routes to ktox_math dot exp`() {
        val lua = transpileSource(
            """
            import kotlin.math.exp
            fun test(x: Double): Double = exp(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.exp(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `expm1 routes to ktox_math dot expm1`() {
        val lua = transpileSource(
            """
            import kotlin.math.expm1
            fun test(x: Double): Double = expm1(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.expm1(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `ln routes to ktox_math dot ln`() {
        val lua = transpileSource(
            """
            import kotlin.math.ln
            fun test(x: Double): Double = ln(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.ln(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `ln1p routes to ktox_math dot ln1p`() {
        val lua = transpileSource(
            """
            import kotlin.math.ln1p
            fun test(x: Double): Double = ln1p(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.ln1p(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `log2 routes to ktox_math dot log2`() {
        val lua = transpileSource(
            """
            import kotlin.math.log2
            fun test(x: Double): Double = log2(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.log2(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `log10 routes to ktox_math dot log10`() {
        val lua = transpileSource(
            """
            import kotlin.math.log10
            fun test(x: Double): Double = log10(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.log10(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `log routes to ktox_math dot log`() {
        val lua = transpileSource(
            """
            import kotlin.math.log
            fun test(x: Double, b: Double): Double = log(x, b)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x, b)
                return ktox_math.log(x, b)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Other arithmetic / floating-point functions
    // -------------------------------------------------------------------------

    @Test
    fun `pow routes to ktox_math dot pow`() {
        val lua = transpileSource(
            """
            import kotlin.math.pow
            fun test(x: Double, n: Double): Double = pow(x, n)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x, n)
                return ktox_math.pow(x, n)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `hypot routes to ktox_math dot hypot`() {
        val lua = transpileSource(
            """
            import kotlin.math.hypot
            fun test(a: Double, b: Double): Double = hypot(a, b)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(a, b)
                return ktox_math.hypot(a, b)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `sign routes to ktox_math dot sign`() {
        val lua = transpileSource(
            """
            import kotlin.math.sign
            fun test(x: Double): Double = sign(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.sign(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `truncate routes to ktox_math dot truncate`() {
        val lua = transpileSource(
            """
            import kotlin.math.truncate
            fun test(x: Double): Double = truncate(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.truncate(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `round routes to ktox_math dot round`() {
        val lua = transpileSource(
            """
            import kotlin.math.round
            fun test(x: Double): Double = round(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.round(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `Int divided by Int lowers to truncating ktox_idiv`() {
        val lua = transpileSource(
            """
            fun test(a: Int, b: Int): Int = a / b
            """.trimIndent()
        )
        assertContains(lua, "return ktox_wrap32(ktox_idiv(a, b))")
    }

    @Test
    fun `Int literal divided by Int literal lowers to ktox_idiv`() {
        val lua = transpileSource(
            """
            fun test(): Int = 7 / 2
            """.trimIndent()
        )
        assertContains(lua, "return ktox_wrap32(ktox_idiv(7, 2))")
    }

    @Test
    fun `Double divided by Int stays floating-point division`() {
        val lua = transpileSource(
            """
            fun test(a: Double, b: Int): Double = a / b
            """.trimIndent()
        )
        assertContains(lua, "return a / b")
    }

    @Test
    fun `Int divided by Double stays floating-point division`() {
        val lua = transpileSource(
            """
            fun test(a: Int, b: Double): Double = a / b
            """.trimIndent()
        )
        assertContains(lua, "return a / b")
    }

    /** `roundToInt` is an EXTENSION on Double: `x.roundToInt()` is the call Kotlin resolves, `roundToInt(x)` is unresolved. */
    @Test
    fun `roundToInt routes to ktox_math dot roundToInt`() {
        val lua = transpileSource(
            """
            import kotlin.math.roundToInt
            fun test(x: Double): Int = x.roundToInt()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.roundToInt(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `receiver-style roundToInt routes to ktox_math`() {
        // kotlin.math declares roundToInt as an EXTENSION on Double/Float, so receiver style is
        // its normal usage — the bare-call mapping alone left `x.roundToInt()` as colon dispatch
        // on a NUMBER (runtime crash, found in pocket2's PocketBattleImplV2 output).
        val lua = transpileSource(
            """
            import kotlin.math.roundToInt
            fun test(x: Double): Int = x.roundToInt()
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.roundToInt(x)")
    }

    @Test
    fun `receiver-style pow routes to ktox_math`() {
        val lua = transpileSource(
            """
            import kotlin.math.pow
            fun test(a: Double, b: Double): Double = a.pow(b)
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.pow(a, b)")
    }

    @Test
    fun `ceil routes to ktox_math dot ceil`() {
        val lua = transpileSource(
            """
            import kotlin.math.ceil
            fun test(x: Double): Double = ceil(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.ceil(x)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `floor routes to ktox_math dot floor`() {
        val lua = transpileSource(
            """
            import kotlin.math.floor
            fun test(x: Double): Double = floor(x)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_math.floor(x)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Scalar minOf / maxOf (kotlin.comparisons — auto-imported, no import directive)
    // -------------------------------------------------------------------------

    @Test
    fun `scalar minOf maxOf map to ktox_math min max without an import and require it`() {
        val lua = transpileSource(
            """
            fun test(a: Int, b: Int, c: Int): Int = minOf(a, b) + maxOf(a, b, c)
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.min(a, b)")
        assertContains(lua, "ktox_math.max(a, b, c)")
        assertContains(lua, """ktox_require("ktox_math")""")
    }

    @Test
    fun `coerce extensions map to ktox_math min max clamp and require it`() {
        val lua = transpileSource(
            """
            fun f(x: Int): Int = x.coerceAtMost(10).coerceIn(0, 5)
            """.trimIndent()
        )
        assertContains(lua, "ktox_math.min(")
        assertContains(lua, "ktox_math.clamp(")
        assertContains(lua, """ktox_require("ktox_math")""")
    }
}
