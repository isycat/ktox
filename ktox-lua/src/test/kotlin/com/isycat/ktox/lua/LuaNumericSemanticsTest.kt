package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * Numeric semantics where a double-only target silently differed from Kotlin, EXECUTED under LuaJ.
 *
 * `3000000000L.toInt()` is -1294967296 in Kotlin (a Long's conversion keeps the low 32 bits) and was 2147483647 here
 * (the runtime saturated it as it rightly saturates a Double's); `a.rem(b)`, `a.mod(b)`, `a.floorDiv(b)` and `a.inv()`
 * had no lowering at all (core rewrites the named forms to the operators, and `mod`/`floorDiv` to rules written once as
 * Kotlin); the Int bit operations go through LuaJIT's `bit`, which ktox-lib now provides in arithmetic where the host
 * has none. Js/CppNumericSemanticsTest run the same shapes. Every expected value is what the same Kotlin answers in
 * this JVM.
 */
class LuaNumericSemanticsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-numeric-semantics").toFile()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToLuaTranspiler()
            val lua =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val globals = JsePlatform.standardGlobals()
            globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    @Test
    fun `remainder and division operators on negatives`() {
        val a = -7
        val b = 3
        val c = 7
        val d = -3
        val x = -7.5
        val y = 7.5
        assertEquals(
            "${a % b}|${c % d}|${a / b}|${c / d}|${x % 2}|${y % -2}|${a % -3}|${-8 / 3}",
            probe(
                """
                fun probe(): String {
                    val a = -7
                    val b = 3
                    val c = 7
                    val d = -3
                    val x = -7.5
                    val y = 7.5
                    return "${'$'}{a % b}|${'$'}{c % d}|${'$'}{a / b}|${'$'}{c / d}|${'$'}{x % 2}|${'$'}{y % -2}|${'$'}{a % -3}|${'$'}{-8 / 3}"
                }
                """,
            ),
        )
    }

    @Test
    fun `named remainder functions`() {
        val a = -7
        val b = 3
        assertEquals(
            "${a.rem(b)}|${a.mod(b)}|${a.floorDiv(b)}|${(-7.5).mod(2.0)}",
            probe(
                """
                fun probe(): String {
                    val a = -7
                    val b = 3
                    return "${'$'}{a.rem(b)}|${'$'}{a.mod(b)}|${'$'}{a.floorDiv(b)}|${'$'}{(-7.5).mod(2.0)}"
                }
                """,
            ),
        )
    }

    @Test
    fun `conversions`() {
        val n = -3.7
        val p = 3.7
        val big = 3000000000L
        val huge = 1e10
        val neg = -1e10
        assertEquals(
            "${n.toInt()}|${p.toInt()}|${big.toInt()}|${huge.toInt()}|${neg.toInt()}|${n.toLong()}|${(65).toChar()}|${'A'.code}|${(-3000000000L).toInt()}|${4294967297L.toInt()}|${big.toShort()}|${big.toByte()}|${70000.toShort()}|${300.toByte()}",
            probe(
                """
                fun probe(): String {
                    val n = -3.7
                    val p = 3.7
                    val big = 3000000000L
                    val huge = 1e10
                    val neg = -1e10
                    return "${'$'}{n.toInt()}|${'$'}{p.toInt()}|${'$'}{big.toInt()}|${'$'}{huge.toInt()}|${'$'}{neg.toInt()}|${'$'}{n.toLong()}|${'$'}{(65).toChar()}|${'$'}{'A'.code}|${'$'}{(-3000000000L).toInt()}|${'$'}{4294967297L.toInt()}|${'$'}{big.toShort()}|${'$'}{big.toByte()}|${'$'}{70000.toShort()}|${'$'}{300.toByte()}"
                }
                """,
            ),
        )
    }

    @Test
    fun `rounding`() {
        assertEquals(
            "${round(2.5)}|${round(3.5)}|${round(-2.5)}|${2.5.roundToInt()}|${(-2.5).roundToInt()}|${3.5.roundToInt()}|${2.5.roundToLong()}|${0.5.roundToInt()}|${(-0.5).roundToInt()}",
            probe(
                """
                import kotlin.math.round
                import kotlin.math.roundToInt
                import kotlin.math.roundToLong

                fun probe(): String {
                    return "${'$'}{round(2.5)}|${'$'}{round(3.5)}|${'$'}{round(-2.5)}|${'$'}{2.5.roundToInt()}|${'$'}{(-2.5).roundToInt()}|${'$'}{3.5.roundToInt()}|${'$'}{2.5.roundToLong()}|${'$'}{0.5.roundToInt()}|${'$'}{(-0.5).roundToInt()}"
                }
                """,
            ),
        )
    }

    @Test
    fun `bit operators on Int`() {
        val a = 0b1100
        val b = 0b1010
        val m = -1
        assertEquals(
            "${a and b}|${a or b}|${a xor b}|${a shl 3}|${a shr 2}|${m ushr 28}|${m shr 1}|${1 shl 31}|${m shl 33}|${a shr 33}",
            probe(
                """
                fun probe(): String {
                    val a = 0b1100
                    val b = 0b1010
                    val m = -1
                    return "${'$'}{a and b}|${'$'}{a or b}|${'$'}{a xor b}|${'$'}{a shl 3}|${'$'}{a shr 2}|${'$'}{m ushr 28}|${'$'}{m shr 1}|${'$'}{1 shl 31}|${'$'}{m shl 33}|${'$'}{a shr 33}"
                }
                """,
            ),
        )
    }

    @Test
    fun `bit inversion`() {
        val a = 0b1100
        assertEquals(
            "${a.inv()}|${(-1).inv()}",
            probe(
                """
                fun probe(): String {
                    val a = 0b1100
                    return "${'$'}{a.inv()}|${'$'}{(-1).inv()}"
                }
                """,
            ),
        )
    }

    @Test
    fun `rounding and Long edges`() {
        val h = 1e10
        val n = -1e10
        val nan = Double.NaN
        val x = 2.0
        val caught = try { nan.roundToInt(); "no" } catch (e: IllegalArgumentException) { "iae" }
        assertEquals(
            "${h.roundToInt()}|${n.roundToInt()}|${h.roundToLong()}|${caught}|${x.pow(10)}|${2.5.pow(2.0)}|${h.toLong()}|${(-3.7).toLong()}|${nan.toLong()}|${"3000000000".toLong()}|${"3000000000".toLongOrNull()}|${"x".toLongOrNull()}",
            probe(
                """
                import kotlin.math.pow
                import kotlin.math.roundToInt
                import kotlin.math.roundToLong

                fun probe(): String {
                    val h = 1e10
                    val n = -1e10
                    val nan = Double.NaN
                    val x = 2.0
                    val caught = try { nan.roundToInt(); "no" } catch (e: IllegalArgumentException) { "iae" }
                    return "${'$'}{h.roundToInt()}|${'$'}{n.roundToInt()}|${'$'}{h.roundToLong()}|${'$'}{caught}|${'$'}{x.pow(10)}|${'$'}{2.5.pow(2.0)}|${'$'}{h.toLong()}|${'$'}{(-3.7).toLong()}|${'$'}{nan.toLong()}|${'$'}{"3000000000".toLong()}|${'$'}{"3000000000".toLongOrNull()}|${'$'}{"x".toLongOrNull()}"
                }
                """,
            ),
        )
    }

    @Test
    fun `division by zero throws, the overflowing quotient wraps, a Double prints at its thresholds`() {
        val expected = run {
            val zero = 0
            val zeroL = 0L
            val min = Int.MIN_VALUE
            var acc = 9
            var accL = 9L
            val div = try { (7 / zero).toString() } catch (e: ArithmeticException) { "arith" }
            val rem = try { (7 % zero).toString() } catch (e: ArithmeticException) { "arith" }
            val divL = try { (7L / zeroL).toString() } catch (e: ArithmeticException) { "arith" }
            val remL = try { (7L % zeroL).toString() } catch (e: ArithmeticException) { "arith" }
            val divAssign = try { acc /= zero; "no" } catch (e: ArithmeticException) { "arith" }
            val remAssign = try { accL %= zeroL; "no" } catch (e: ArithmeticException) { "arith" }
            val over = min / -1
            val overRem = min % -1
            val quotient = -7L / 2L
            val remainder = -7L % 3L
            val big = 1e21
            val small = 0.00001
            val hundredM = 100000000.0
            val plus = "+5".toInt()
            val spaced = " 5".toIntOrNull()
            "${div}|${rem}|${divL}|${remL}|${divAssign}|${remAssign}|${acc}|${accL}|${over}|${overRem}|${quotient}|${remainder}|${big}|${small}|${hundredM}|${123456789.0}|${plus}|${spaced}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val zero = 0
                    val zeroL = 0L
                    val min = Int.MIN_VALUE
                    var acc = 9
                    var accL = 9L
                    val div = try { (7 / zero).toString() } catch (e: ArithmeticException) { "arith" }
                    val rem = try { (7 % zero).toString() } catch (e: ArithmeticException) { "arith" }
                    val divL = try { (7L / zeroL).toString() } catch (e: ArithmeticException) { "arith" }
                    val remL = try { (7L % zeroL).toString() } catch (e: ArithmeticException) { "arith" }
                    val divAssign = try { acc /= zero; "no" } catch (e: ArithmeticException) { "arith" }
                    val remAssign = try { accL %= zeroL; "no" } catch (e: ArithmeticException) { "arith" }
                    val over = min / -1
                    val overRem = min % -1
                    val quotient = -7L / 2L
                    val remainder = -7L % 3L
                    val big = 1e21
                    val small = 0.00001
                    val hundredM = 100000000.0
                    val plus = "+5".toInt()
                    val spaced = " 5".toIntOrNull()
                    return "${'$'}{div}|${'$'}{rem}|${'$'}{divL}|${'$'}{remL}|${'$'}{divAssign}|${'$'}{remAssign}|${'$'}{acc}|${'$'}{accL}|${'$'}{over}|${'$'}{overRem}|${'$'}{quotient}|${'$'}{remainder}|${'$'}{big}|${'$'}{small}|${'$'}{hundredM}|${'$'}{123456789.0}|${'$'}{plus}|${'$'}{spaced}"
                }
                """,
            ),
        )
    }
}
