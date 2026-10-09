package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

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
@RunWith(CppProbeBatch::class)
class CppNestedClassTest {
    private class Outer {
        class Nested(val n: Int)

        enum class Kind { FIRST, SECOND }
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
    fun `a nested enum's entry is the enum's, not a member of a value`() {
        // The registries that answer "is this name an enum" read the file's TOP-LEVEL declarations, so a nested one
        // was not an enum to them and `Outer.Kind.SECOND` - which core flattens to `Kind.SECOND` - went out as a
        // member read on a value rather than `Kind::SECOND`. They read what the file EMITS now, hoisting included.
        CppExecutionHarness.assertProbe(
            """
            class Outer {
                enum class Kind { FIRST, SECOND }
            }

            fun probe(): String = "${'$'}{Outer.Kind.SECOND}"
            """,
            Outer.Kind.SECOND.toString(),
        )
    }

    @Test
    fun `a nested enum's entry initializes a field`() {
        CppExecutionHarness.assertProbe(
            """
            class Outer {
                enum class Kind { FIRST, SECOND }
            }

            class Owner {
                val kind: Outer.Kind = Outer.Kind.SECOND
            }

            fun probe(): String = "${'$'}{Owner().kind}"
            """,
            Outer.Kind.SECOND.toString(),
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
