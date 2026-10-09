package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A lambda with an implicit `it`, passed to a program function whose parameter is a function type,
 * EXECUTED. `it` was declared `auto& it`, which cannot bind the temporary a `std::function` hands its
 * target, so the call did not compile.
 */
@RunWith(CppProbeBatch::class)
class CppImplicitItParameterTest {
    @Test
    fun `an implicit it lambda is accepted by a function-typed parameter`() {
        CppExecutionHarness.assertProbe(
            """
                fun twice(block: (Int) -> Int): Int = block(1) + block(2)

                inline fun each(xs: List<Int>, block: (Int) -> Unit) {
                    for (x in xs) block(x)
                }

                fun probe(): String {
                    var seen = 0
                    each(listOf(4, 5)) { seen += it }
                    val doubled = twice { it * 10 }
                    return "${'$'}seen|${'$'}doubled"
                }
            """,
            "9|30",
        )
    }
}
