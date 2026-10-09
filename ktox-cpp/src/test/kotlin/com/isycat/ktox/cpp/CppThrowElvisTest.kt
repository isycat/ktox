package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * An elvis whose right side throws — `m[k] ?: throw …`, or a call to a function that returns `Nothing` — in a VALUE
 * position, EXECUTED under zig c++.
 *
 * A throw is an expression in Kotlin, and the elvis is one wherever it is written: a function's expression body, an
 * argument, a template part, the right of `&&`. This backend rendered every elvis as `value_or(right)`, and a throw is
 * no value to pass, so each of these failed to compile.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case, and every case asks for
 * a key that is present and one that is not.
 */
@RunWith(CppProbeBatch::class)
class CppThrowElvisTest {
    private object Jvm {
        fun body(
            m: Map<String, Int>,
            k: String,
        ): Int = m[k] ?: throw IllegalStateException("missing $k")

        fun twice(v: Int): Int = v * 2

        fun argument(
            m: Map<String, Int>,
            k: String,
        ): Int = twice(m[k] ?: throw IllegalArgumentException("no $k"))

        fun templated(
            m: Map<String, Int>,
            k: String,
        ): String = "v=${m[k] ?: throw IllegalStateException("gone $k")}"

        fun guarded(
            m: Map<String, Int>,
            k: String,
            on: Boolean,
        ): Boolean = on && (m[k] ?: throw IllegalStateException("absent $k")) > 3

        fun fail(message: String): Nothing = throw IllegalStateException("failed: $message")

        fun nothing(
            m: Map<String, Int>,
            k: String,
        ): Int = m[k] ?: fail(k)

        fun <T> check(block: () -> T): String =
            try {
                "" + block()
            } catch (e: IllegalStateException) {
                "ISE " + e.message
            } catch (e: IllegalArgumentException) {
                "IAE " + e.message
            }
    }

    private val m = mapOf("x" to 7)

    // A plain `check` per case rather than a generic `check { … }`: this backend cannot yet deduce a template's type
    // from a lambda, and every case would fail on that alone.
    private fun checkOf(call: String): String =
        """
        fun check(m: Map<String, Int>, k: String): String {
            try {
                return "" + $call
            } catch (e: IllegalStateException) {
                return "ISE " + e.message
            } catch (e: IllegalArgumentException) {
                return "IAE " + e.message
            }
        }
        """.trimIndent()

    private fun sourceFor(
        declarations: String,
        call: String,
        probe: String = "check(m, \"x\") + \"|\" + check(m, \"y\")",
    ): String =
        listOf(
            declarations.trimIndent(),
            checkOf(call),
            "fun probe(): String {",
            "    val m = mapOf(\"x\" to 7)",
            "    return $probe",
            "}",
            "",
        ).joinToString(System.lineSeparator())

    @Test
    fun `a throwing elvis as a function body`() {
        CppExecutionHarness.assertProbe(
            sourceFor(
                """
                fun body(m: Map<String, Int>, k: String): Int = m[k] ?: throw IllegalStateException("missing ${'$'}k")
                """,
                "body(m, k)",
            ),
            Jvm.check { Jvm.body(m, "x") } + "|" + Jvm.check { Jvm.body(m, "y") },
        )
    }

    @Test
    fun `a throwing elvis as an argument`() {
        CppExecutionHarness.assertProbe(
            sourceFor(
                """
                fun twice(v: Int): Int = v * 2

                fun argument(m: Map<String, Int>, k: String): Int = twice(m[k] ?: throw IllegalArgumentException("no ${'$'}k"))
                """,
                "argument(m, k)",
            ),
            Jvm.check { Jvm.argument(m, "x") } + "|" + Jvm.check { Jvm.argument(m, "y") },
        )
    }

    @Test
    fun `a throwing elvis in a template`() {
        CppExecutionHarness.assertProbe(
            sourceFor(
                """
                fun templated(m: Map<String, Int>, k: String): String = "v=${'$'}{m[k] ?: throw IllegalStateException("gone ${'$'}k")}"
                """,
                "templated(m, k)",
            ),
            Jvm.check { Jvm.templated(m, "x") } + "|" + Jvm.check { Jvm.templated(m, "y") },
        )
    }

    @Test
    fun `a throwing elvis on the right of and`() {
        CppExecutionHarness.assertProbe(
            sourceFor(
                """
                fun guarded(m: Map<String, Int>, k: String, on: Boolean): Boolean =
                    on && (m[k] ?: throw IllegalStateException("absent ${'$'}k")) > 3
                """,
                "guarded(m, k, k != \"z\")",
                "check(m, \"x\") + \"|\" + check(m, \"y\") + \"|\" + guarded(m, \"y\", false)",
            ),
            Jvm.check { Jvm.guarded(m, "x", true) } + "|" + Jvm.check { Jvm.guarded(m, "y", true) } + "|" +
                Jvm.guarded(m, "y", false),
        )
    }

    @Test
    fun `an elvis whose right side returns Nothing`() {
        CppExecutionHarness.assertProbe(
            sourceFor(
                """
                fun fail(message: String): Nothing = throw IllegalStateException("failed: ${'$'}message")

                fun nothing(m: Map<String, Int>, k: String): Int = m[k] ?: fail(k)
                """,
                "nothing(m, k)",
            ),
            Jvm.check { Jvm.nothing(m, "x") } + "|" + Jvm.check { Jvm.nothing(m, "y") },
        )
    }
}
