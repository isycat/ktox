package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A `null` with no other type, and a map holding one, EXECUTED under zig c++. `Nothing?` was std::optional<void>, no
 * type at all, so `val n: Nothing? = null`, `listOf(null, null)` and `mapOf(1 to null)` did not compile; and a map of
 * nullable values answered a nested optional for a read, so `m["a"] == null` was FALSE for the null the map held.
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppNullTypedShapesTest {
    @Test
    fun `a map whose value type is only null`() {
        val expected = run {
            val m = mapOf(1 to null)
            m.toString() + "|" + m.size + "|" + (m[1] == null)
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mapOf(1 to null)
                return m.toString() + "|" + m.size + "|" + (m[1] == null)
            }
            """,
            expected,
        )
    }

    @Test
    fun `a list of nulls only`() {
        val expected = run {
            val xs = listOf(null, null)
            xs.toString() + "|" + xs.size + "|" + (xs[0] == null)
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(null, null)
                return xs.toString() + "|" + xs.size + "|" + (xs[0] == null)
            }
            """,
            expected,
        )
    }

    @Test
    fun `a null typed Nothing`() {
        val expected = run {
            val n: Nothing? = null
            val s: String? = n
            "" + (s == null) + "|" + n + "|" + (n == null)
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val n: Nothing? = null
                val s: String? = n
                return "" + (s == null) + "|" + n + "|" + (n == null)
            }
            """,
            expected,
        )
    }

    @Test
    fun `a stored null reads as null`() {
        val expected = run {
            val m = mapOf("a" to null, "b" to "x")
            m.toString() + "|" + (m["a"] == null) + "|" + m["b"] + "|" + (m["a"] ?: "d") + "|" + (m["zz"] ?: "d") + "|" + m.containsKey("a")
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mapOf("a" to null, "b" to "x")
                return m.toString() + "|" + (m["a"] == null) + "|" + m["b"] + "|" + (m["a"] ?: "d") + "|" + (m["zz"] ?: "d") + "|" + m.containsKey("a")
            }
            """,
            expected,
        )
    }
}
