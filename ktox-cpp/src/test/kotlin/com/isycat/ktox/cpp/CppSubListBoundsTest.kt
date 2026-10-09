package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's `subList` BOUNDS, EXECUTED under zig c++. Kotlin throws IndexOutOfBoundsException for a range the list
 * does not hold; the C++ helper CLAMPED instead (`max(0, from)`, `min(size, to)`), so `xs.subList(0, 9)` on a
 * three-element list answered the whole list and `xs.subList(-1, 2)` answered from the front — output that compiles,
 * runs, and answers a slice where Kotlin reports the bad bound. The lua runtime already throws here, and its comment
 * records the same clamping bug being fixed there.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 *
 * Only the BOUNDS are pinned here. Kotlin's subList is also a write-through VIEW of the backing list, and every ktox
 * backend answers a COPY; that deviation is shared by lua and js, so it is not this backend's to decide alone.
 */
@RunWith(CppProbeBatch::class)
class CppSubListBoundsTest {
    @Test
    fun `a range the list holds answers that slice`() {
        val xs = listOf(1, 2, 3, 4)
        val sub = xs.subList(1, 3)
        var out = ""
        for (x in sub) out = out + x + ","
        val kotlin = "" + out + "|" + sub.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3, 4)
                val sub = xs.subList(1, 3)
                var out = ""
                for (x in sub) out = out + x + ","
                return "" + out + "|" + sub.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `an end past the size reports the bad bound instead of answering a slice`() {
        val xs = listOf(1, 2, 3)
        val kotlin =
            try {
                "" + xs.subList(0, 9).size
            } catch (e: IndexOutOfBoundsException) {
                "threw"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3)
                return try {
                    "" + xs.subList(0, 9).size
                } catch (e: IndexOutOfBoundsException) {
                    "threw"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a start past the end of the range is the other exception Kotlin throws`() {
        // Kotlin's two faces differ: an endpoint outside the list is an IndexOutOfBoundsException, but
        // `from > to` is an IllegalArgumentException. The lua runtime checks only the first of those.
        val xs = listOf(1, 2, 3)
        val kotlin =
            try {
                "" + xs.subList(3, 1).size
            } catch (e: IllegalArgumentException) {
                "illegal"
            } catch (e: IndexOutOfBoundsException) {
                "outOfBounds"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3)
                return try {
                    "" + xs.subList(3, 1).size
                } catch (e: IllegalArgumentException) {
                    "illegal"
                } catch (e: IndexOutOfBoundsException) {
                    "outOfBounds"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a start before the beginning reports the bad bound too`() {
        val xs = listOf(1, 2, 3)
        val kotlin =
            try {
                "" + xs.subList(-1, 2).size
            } catch (e: IndexOutOfBoundsException) {
                "threw"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3)
                return try {
                    "" + xs.subList(-1, 2).size
                } catch (e: IndexOutOfBoundsException) {
                    "threw"
                }
            }
            """,
            kotlin,
        )
    }
}
