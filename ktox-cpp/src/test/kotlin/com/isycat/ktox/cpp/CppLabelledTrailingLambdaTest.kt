package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A LABELLED trailing lambda (`calls tag@{ … }`) is one argument, EXECUTED — the twin of
 * LuaLabelledTrailingLambdaTest, where the argument list passed it twice.
 */
@RunWith(CppProbeBatch::class)
class CppLabelledTrailingLambdaTest {
    @Test
    fun `a labelled trailing lambda is passed once`() {
        CppExecutionHarness.assertProbe(
            """
                fun calls(extra: String = "none", block: () -> Int): String = "${'$'}extra:${'$'}{block()}"

                fun probe(): String {
                    val plain = calls { 1 }
                    val labelled = calls tag@{ return@tag 2 }
                    return "${'$'}plain|${'$'}labelled"
                }
            """,
            "none:1|none:2",
        )
    }
}
