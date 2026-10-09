package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * String concatenation with a NULLABLE operand, and with an operand whose rendering binds looser than `+`, EXECUTED
 * under zig c++.
 *
 * Kotlin's `"" + h` prints `null` for a null `h`, and so does a template. The lua twin (LuaNullableConcatTest) is where
 * these shapes failed; this pins the same shapes here, where a nullable is a `std::optional` or a `shared_ptr` and
 * reading an empty one is undefined behaviour.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppNullableConcatTest {
    private class V(val v: Int)

    private class H(val h: Int?)

    private fun pick(b: Boolean): V? = if (b) V(5) else null

    private fun none(): Int? = null

    private fun noText(): String? = null

    private fun flag(b: Boolean): Boolean = b

    private fun text(s: String): String? = s

    // A shared helper prelude; each case adds only its own probe body.
    private val helpers =
        """
        class V(val v: Int)

        fun pick(b: Boolean): V? = if (b) V(5) else null

        fun none(): Int? = null

        fun noText(): String? = null

        fun flag(b: Boolean): Boolean = b

        fun text(s: String): String? = s
        """.trimIndent()

    private fun assertBody(
        body: String,
        expected: String,
    ) = CppExecutionHarness.assertProbe(helpers + "\n\nfun probe(): String {\n" + body + "\n}\n", expected)

    @Test
    fun `a null operand prints null`() {
        val h = none()
        assertBody("val h = none()\nreturn \"\" + h", "" + h)
    }

    @Test
    fun `a null operand between two strings prints null`() {
        val h = none()
        assertBody("val h = none()\nreturn \"a\" + h + \"b\"", "a" + h + "b")
    }

    @Test
    fun `a safe-call operand prints its value or null`() {
        assertBody(
            "return \"x\" + pick(true)?.v + \"|\" + \"x\" + pick(false)?.v",
            "x" + pick(true)?.v + "|" + "x" + pick(false)?.v,
        )
    }

    @Test
    fun `a safe-call on a local prints its value or null`() {
        val m = pick(false)
        val n = pick(true)
        assertBody(
            "val m = pick(false)\nval n = pick(true)\nreturn \"x\" + m?.v + \"|\" + n?.v + \"y\"",
            "x" + m?.v + "|" + n?.v + "y",
        )
    }

    @Test
    fun `a safe-call on a String local keeps the text before it`() {
        val s = text("ab")
        assertBody("val s = text(\"ab\")\nreturn \"x\" + s?.length + \"y\"", "x" + s?.length + "y")
    }

    @Test
    fun `a safe-call on a local in a template prints its value or null`() {
        val m = pick(false)
        assertBody("val m = pick(false)\nreturn \"[\${m?.v}]\"", "[${m?.v}]")
    }

    @Test
    fun `a null property prints null`() {
        CppExecutionHarness.assertProbe(
            """
            class H(val h: Int?)

            fun probe(): String = "x" + H(null).h + "|" + H(4).h
            """,
            "x" + H(null).h + "|" + H(4).h,
        )
    }

    @Test
    fun `a null String on the left prints null`() {
        val s = noText()
        assertBody("val s = noText()\nreturn s + \"x\"", s + "x")
    }

    @Test
    fun `a null in a template prints null`() {
        val h = none()
        assertBody("val h = none()\nreturn \"[\$h]\"", "[$h]")
    }

    @Test
    fun `a null safe-call in a template prints null`() {
        assertBody("return \"[\${pick(false)?.v}]\"", "[${pick(false)?.v}]")
    }

    @Test
    fun `toString of a null prints null`() {
        val h = none()
        assertBody("val h = none()\nreturn h.toString() + \"!\"", h.toString() + "!")
    }

    @Test
    fun `an elvis operand is concatenated whole`() {
        val h = none()
        assertBody("val h = none()\nreturn \"x\" + (h ?: 3) + \"y\"", "x" + (h ?: 3) + "y")
    }

    @Test
    fun `an elvis in a template is concatenated whole`() {
        val s = noText()
        assertBody("val s = noText()\nreturn \"[\${s ?: \"d\"}]\"", "[${s ?: "d"}]")
    }

    @Test
    fun `an if operand is concatenated whole`() {
        assertBody(
            "return \"x\" + (if (flag(false)) 1 else 2) + \"y\"",
            "x" + (if (flag(false)) 1 else 2) + "y",
        )
    }

    @Test
    fun `a String if in a template is concatenated whole`() {
        assertBody(
            "return \"[\${if (flag(false)) \"a\" else \"b\"}]\"",
            "[${if (flag(false)) "a" else "b"}]",
        )
    }

    @Test
    fun `a comparison operand prints its Boolean`() {
        assertBody("return \"x\" + (1 < 2) + \"y\"", "x" + (1 < 2) + "y")
    }
}
