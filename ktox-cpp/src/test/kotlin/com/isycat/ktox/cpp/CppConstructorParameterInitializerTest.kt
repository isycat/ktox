package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A property initializer may read a CONSTRUCTOR PARAMETER, EXECUTED under zig c++.
 *
 * Kotlin lets one: the parameter is in scope for every initializer. C++ gives a field its value with a default member
 * initializer, which runs where no parameter is in scope, so `class Wrap(n: Int) { val label = "w" + n }` named an
 * undeclared `n` and did not compile — and neither did any `by` delegate built out of a parameter, which is a
 * property core writes for exactly this shape.
 *
 * Core stamps which initializers those are
 * ([com.isycat.ktox.core.KtoxLoweringPass.INITIALIZER_READS_CONSTRUCTOR_PARAMETER], after every lowering that WRITES
 * a property) and C++ assigns them in the constructor, first, before any init block that reads them.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppConstructorParameterInitializerTest {
    private class Wrap(n: Int) {
        val label: String = "w" + n
    }

    private interface Named {
        fun name(): String
    }

    private class Impl(private val n: String) : Named {
        override fun name(): String = n
    }

    private class Delegating(n: Int) : Named by Impl("w" + n)

    private class Ordered(n: Int) {
        val label: String = "w" + n
        var seen: String = ""

        init {
            seen = "saw " + label
        }
    }

    @Test
    fun `an ordinary property reads a constructor parameter`() {
        CppExecutionHarness.assertProbe(
            """
            class Wrap(n: Int) {
                val label: String = "w" + n
            }

            fun probe(): String = Wrap(2).label
            """,
            Wrap(2).label,
        )
    }

    @Test
    fun `a delegate built from a constructor parameter`() {
        CppExecutionHarness.assertProbe(
            """
            interface Named {
                fun name(): String
            }

            class Impl(private val n: String) : Named {
                override fun name(): String = n
            }

            class Delegating(n: Int) : Named by Impl("w" + n)

            fun probe(): String = Delegating(2).name()
            """,
            Delegating(2).name(),
        )
    }

    @Test
    fun `an init block reads a property the constructor assigned`() {
        CppExecutionHarness.assertProbe(
            """
            class Ordered(n: Int) {
                val label: String = "w" + n
                var seen: String = ""

                init {
                    seen = "saw " + label
                }
            }

            fun probe(): String = Ordered(3).seen
            """,
            Ordered(3).seen,
        )
    }
}
