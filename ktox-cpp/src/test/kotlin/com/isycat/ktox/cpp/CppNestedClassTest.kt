package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * A NESTED class is a class, EXECUTED under zig c++.
 *
 * Nested scoping is erased at emission: core rewrites `Outer.Nested` to `Nested` for every target, because a nested
 * class emits as a flat global. C++ emitted the OWNER and nothing else, so the class simply was not there and the
 * reference named an undeclared type. It is hoisted to the top level now, before its owner, since a C++ translation
 * unit is read in order and the owner may be typed by one of them.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class CppNestedClassTest {
    private class Outer {
        class Nested(val n: Int)
    }

    private class Owner {
        val seat: Outer.Nested = Outer.Nested(5)
    }

    @Test
    fun `a nested class is constructed and read`() {
        CppExecutionHarness.assertProbe(
            """
            class Outer {
                class Nested(val n: Int)
            }

            fun probe(): String = "${'$'}{Outer.Nested(3).n}"
            """,
            Outer.Nested(3).n.toString(),
        )
    }

    @Test
    fun `a nested class types a member of its own owner`() {
        CppExecutionHarness.assertProbe(
            """
            class Outer {
                class Nested(val n: Int)
            }

            class Owner {
                val seat: Outer.Nested = Outer.Nested(5)
            }

            fun probe(): String = "${'$'}{Owner().seat.n}"
            """,
            Owner().seat.n.toString(),
        )
    }
}
