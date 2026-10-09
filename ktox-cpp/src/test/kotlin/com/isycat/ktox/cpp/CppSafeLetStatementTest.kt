package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A statement `x?.let { … }` whose lambda answers nothing, EXECUTED. The safe call wrapped the lambda's
 * result in `std::optional<void>`, which does not exist, so no such statement compiled.
 */
@RunWith(CppProbeBatch::class)
class CppSafeLetStatementTest {
    @Test
    fun `a safe let whose lambda answers nothing runs only for a value`() {
        CppExecutionHarness.assertProbe(
            """
                var seen = 0

                fun touch(v: Int?) {
                    v?.let { seen += it }
                }

                fun probe(): String {
                    touch(3)
                    touch(null)
                    touch(4)
                    return "${'$'}seen"
                }
            """,
            "7",
        )
    }
}
