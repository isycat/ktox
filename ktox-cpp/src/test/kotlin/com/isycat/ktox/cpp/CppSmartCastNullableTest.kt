package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A nullable reference Kotlin SMART-CASTS to non-null, read where the non-null value is wanted, EXECUTED under
 * zig c++: the else branch of an `if` expression, a `return` after a null check, a member read after one, the
 * operand of a String concatenation, and a class reference (a pointer, read as it is). Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppSmartCastNullableTest {
    private fun label(x: String?): String = if (x == null) "-" else x

    private fun ifExpressionProbe(): String = label(null) + "|" + label("v")

    private fun orDash(x: String?): String {
        if (x == null) return "-"
        return x
    }

    private fun returnProbe(): String = orDash(null) + "|" + orDash("v")

    private fun sizeOf(x: String?): Int = if (x != null) x.length else -1

    private fun memberProbe(): String = "" + sizeOf(null) + "|" + sizeOf("abc")

    private fun tagged(x: Int?): String = if (x != null) "n" + x else "none"

    private fun concatProbe(): String = tagged(null) + "|" + tagged(4)

    private class Box(val v: Int)

    private fun read(b: Box?): Int = if (b != null) b.v else -1

    private fun pointerProbe(): String = "" + read(null) + "|" + read(Box(3))

    @Test
    fun `the else branch of an if expression reads the narrowed value`() {
        CppExecutionHarness.assertProbe(
            """
            fun label(x: String?): String = if (x == null) "-" else x

            fun probe(): String = label(null) + "|" + label("v")
            """,
            ifExpressionProbe(),
        )
    }

    @Test
    fun `a return after a null check reads the narrowed value`() {
        CppExecutionHarness.assertProbe(
            """
            fun orDash(x: String?): String {
                if (x == null) return "-"
                return x
            }

            fun probe(): String = orDash(null) + "|" + orDash("v")
            """,
            returnProbe(),
        )
    }

    @Test
    fun `a member read after a null check reads the narrowed value`() {
        CppExecutionHarness.assertProbe(
            """
            fun sizeOf(x: String?): Int = if (x != null) x.length else -1

            fun probe(): String = "" + sizeOf(null) + "|" + sizeOf("abc")
            """,
            memberProbe(),
        )
    }

    @Test
    fun `a concatenation after a null check reads the narrowed value`() {
        CppExecutionHarness.assertProbe(
            """
            fun tagged(x: Int?): String = if (x != null) "n" + x else "none"

            fun probe(): String = tagged(null) + "|" + tagged(4)
            """,
            concatProbe(),
        )
    }

    @Test
    fun `a narrowed class reference is read as it is`() {
        CppExecutionHarness.assertProbe(
            """
            class Box(val v: Int)

            fun read(b: Box?): Int = if (b != null) b.v else -1

            fun probe(): String = "" + read(null) + "|" + read(Box(3))
            """,
            pointerProbe(),
        )
    }
}
