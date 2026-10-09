package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A compound assignment reads its target BEFORE the elvis lifted out of its right side, EXECUTED under zig c++.
 *
 * Kotlin reads the target first: `total += side() ?: return` takes `total`, then runs `side()`, then stores the sum.
 * Core lifts the jump-elvis into a statement of its own above, because no target can return from inside an
 * expression - and the target was still being read after it, so a `side()` that changes `total` was counted twice.
 * Every value was a number and nothing threw; the answer was just wrong. Lua/JsCompoundElvisOrderTest run the same
 * shape.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppCompoundElvisOrderTest {
    private var total = 0

    private fun side(): Int? {
        total += 10
        return 3
    }

    private fun accumulate(): String {
        total = 0
        total += side() ?: return "jumped"
        return "$total"
    }

    @Test
    fun `a compound assignment reads its target before the lifted elvis`() {
        CppExecutionHarness.assertProbe(
            """
            var total = 0

            fun side(): Int? {
                total += 10
                return 3
            }

            fun accumulate(): String {
                total = 0
                total += side() ?: return "jumped"
                return "${'$'}total"
            }

            fun probe(): String = accumulate()
            """,
            accumulate(),
        )
    }
}
