package com.isycat.ktox.lua

import org.luaj.vm2.Globals
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `a.compareTo(b)` on NUMBERS, EXECUTED under LuaJ.
 *
 * The languages route a standard-library call by NAME, and Kotlin registers `compareTo` as a String member, so a
 * numeric receiver took the STRING comparer: lua raised on the first call, JS silently answered NaN, and C++ called a
 * method an `int32_t` has not got. Core stamps which receiver is a number and the languages render the numeric
 * comparison. Core writes the rule ONCE as Kotlin (KtoxSharedRules.COMPARE_NUMBERS) and synthesizes it into
 * the file, so every target renders the same comparison and no runtime library holds a copy of it (the twins
 * are JsNumericCompareToTest and CppNumericCompareToTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM — Kotlin's number comparison is a TOTAL order, so
 * the answers are exactly -1, 0 and 1, a NaN is greater than every number and equal to itself, and -0.0 is less
 * than 0.0, none of which a bare `<` answers.
 */
class LuaNumericCompareToTest {
    private fun run(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-compare-to").toFile()
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
                dir.deleteRecursively()
            }
        val globals: Globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
        // The emission rides along in every failure: a wrong answer with no lua in sight is undiagnosable.
        return try {
            globals.load(body, "Test.lua").call()
            globals.get("probe").call().tojstring()
        } catch (e: Exception) {
            throw AssertionError("probe failed: ${e.message}\n--- Test.lua ---\n$body", e)
        }
    }

    @Test
    fun `comparing numbers answers Kotlin's own -1, 0 and 1, through a safe call too`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val small = 1
                    val big = 3
                    val absent: Int? = null
                    val present: Int? = 4
                    return "" + small.compareTo(big) + "," + big.compareTo(small) + "," + small.compareTo(1) +
                        "," + 2.5.compareTo(2.5) + "," + 2.5.compareTo(1.5) + "," + 7L.compareTo(9L) +
                        "," + small.compareTo(1.5) + "," + absent?.compareTo(big) + "," + present?.compareTo(big)
                }
                """,
            )
        val small = 1
        val big = 3
        val absent: Int? = null
        val present: Int? = 4
        val expected =
            "" + small.compareTo(big) + "," + big.compareTo(small) + "," + small.compareTo(1) +
                "," + 2.5.compareTo(2.5) + "," + 2.5.compareTo(1.5) + "," + 7L.compareTo(9L) +
                "," + small.compareTo(1.5) + "," + absent?.compareTo(big) + "," + present?.compareTo(big)
        assertEquals(expected, actual)
    }

    @Test
    fun `a NaN compares as Kotlin's total order, not as a bare less-than`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val nan = 0.0 / 0.0
                    return "" + nan.compareTo(1.0) + "," + 1.0.compareTo(nan) + "," + nan.compareTo(nan) +
                        "," + 0.0.compareTo(0.0)
                }
                """,
            )
        val nan = 0.0 / 0.0
        val expected = "" + nan.compareTo(1.0) + "," + 1.0.compareTo(nan) + "," + nan.compareTo(nan) + "," + 0.0.compareTo(0.0)
        assertEquals(expected, actual)
    }

    /**
     * Why the case above compares no NEGATIVE zero, while the JS and C++ twins do: this suite's VM cannot hold one.
     * LuaJ hands every double whose value is a whole number back as an integer, and -0.0 equals 0, so the sign is
     * gone before any emitted code sees it. The game's LuaJIT keeps it, and the rule core writes answers it there; this
     * test states the limit so its absence reads as the harness's, not as a shape ktox does not handle.
     */
    @Test
    fun `this suite's VM does not hold a negative zero`() {
        val globals = JsePlatform.standardGlobals()
        globals.load("function probe() return tostring(1 / -0.0 < 0) end", "negzero.lua").call()
        assertEquals("false", globals.get("probe").call().tojstring())
    }

    @Test
    fun `a comparator written as a compareTo lambda sorts`() {
        val actual =
            run(
                """
                fun probe(): String = listOf(5, 1, 4).sortedWith { a, b -> a.compareTo(b) }.joinToString(",")
                """,
            )
        assertEquals(listOf(5, 1, 4).sortedWith { a, b -> a.compareTo(b) }.joinToString(","), actual)
    }
}
