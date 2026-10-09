package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `this` inside a value-position `when` or `if` in an EXTENSION function, EXECUTED under zig c++.
 *
 * The JS twin (JsExtensionThisValueTest) is where `when (this)` in a value position lost the receiver; this pins the
 * same shapes here, where a value `when` is a lambda capturing `self`. Two of them step around this backend's own
 * gaps, which have nothing to do with the receiver: the enum case types its local (`val k: String`), because a lambda
 * answering string literals yields a `const char*`, and the class case answers a constant for `is Box`, because a smart
 * cast does not narrow the reference here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppExtensionThisValueTest {
    private enum class Mode { A, B }

    private fun Mode.describe(): String {
        val k: String =
            when (this) {
                Mode.A -> "a"
                Mode.B -> "b"
            }
        return k + "!"
    }

    private open class Shape

    private class Box(
        val side: Int,
    ) : Shape()

    private fun Shape.area(): Int =
        when (this) {
            is Box -> 1
            else -> 0
        }

    private fun Mode.flag(): String {
        val f = if (this == Mode.A) "first" else "second"
        return f
    }

    private fun runProbe(source: String): String = source

    private fun assertEquals(
        expected: String,
        source: String,
    ) = CppExecutionHarness.assertProbe(source, expected)

    @Test
    fun `a when on this in an enum extension`() {
        assertEquals(
            Mode.A.describe() + "," + Mode.B.describe(),
            runProbe(
                """
                enum class Mode { A, B }

                fun Mode.describe(): String {
                    val k: String =
                        when (this) {
                            Mode.A -> "a"
                            Mode.B -> "b"
                        }
                    return k + "!"
                }

                fun probe(): String = Mode.A.describe() + "," + Mode.B.describe()
                """,
            ),
        )
    }

    @Test
    fun `a when on this in a class extension's expression body`() {
        assertEquals(
            "" + Box(3).area() + "," + Shape().area(),
            runProbe(
                """
                open class Shape

                class Box(val side: Int) : Shape()

                fun Shape.area(): Int =
                    when (this) {
                        is Box -> 1
                        else -> 0
                    }

                fun probe(): String = "" + Box(3).area() + "," + Shape().area()
                """,
            ),
        )
    }

    @Test
    fun `an if on this in an enum extension`() {
        assertEquals(
            Mode.A.flag() + "," + Mode.B.flag(),
            runProbe(
                """
                enum class Mode { A, B }

                fun Mode.flag(): String {
                    val f = if (this == Mode.A) "first" else "second"
                    return f
                }

                fun probe(): String = Mode.A.flag() + "," + Mode.B.flag()
                """,
            ),
        )
    }
}
