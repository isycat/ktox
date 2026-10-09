package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A class with `operator fun invoke`, called as `instance(args)`, EXECUTED under zig c++. The operator is emitted as
 * a member `operator()` on the class, but a user class IS a std::shared_ptr here, and a shared_ptr has no call
 * operator — `triple(5)` did not compile. The call has to go through the reference. Each expected value is what the
 * same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppInvokeOperatorTest {
    @Test
    fun `invoke through a reference calls the operator on the object`() {
        CppExecutionHarness.assertProbe(
            """
            class Multiplier(
                val factor: Int,
            ) {
                operator fun invoke(x: Int): Int = x * factor
            }

            class Greeter {
                operator fun invoke(): String = "hi"
            }

            fun apply(f: Multiplier, x: Int): Int = f(x)

            fun probe(): String {
                val triple = Multiplier(3)
                val greet = Greeter()
                return "" + triple(5) + "|" + apply(triple, 7) + "|" + greet()
            }
            """,
            "15|21|hi",
        )
    }
}
