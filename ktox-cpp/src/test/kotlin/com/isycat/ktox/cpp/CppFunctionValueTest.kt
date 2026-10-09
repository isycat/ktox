package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A FUNCTION VALUE is a function in C++ too, EXECUTED under zig c++.
 *
 * A nullable function type did not build, for two reasons at once. Its TYPE was read by the first `)` in the text,
 * so `(() -> Boolean)?` - a function type in redundant parentheses - came out as
 * `std::optional<std::function<Boolean)(()>>`. And `f?.invoke()`, which Kotlin means as the call itself, reached the
 * emitter as a member named `invoke`, which a std::function does not have. Core already says which receivers are
 * function values ([com.isycat.ktox.core.KtoxLoweringPass.FUNCTION_VALUE_INVOKE]) - lua and JS were reading that
 * stamp and C++ was not - so a class of the program's own that declares `operator fun invoke` still gets its method.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppFunctionValueTest {
    private fun nullableFunctionType(): String {
        val yes: (() -> Boolean)? = { true }
        val no: (() -> Boolean)? = null
        return "${yes?.invoke()},${no?.invoke()}"
    }

    private fun safeChainThroughAProperty(): String {
        val h = Holder(Flags(true))
        val empty = Holder(null)
        return "${h.flags?.on},${empty.flags?.on}"
    }

    private class Flags(val on: Boolean)

    private class Holder(val flags: Flags?)

    @Test
    fun `a nullable function type is called, not asked for a member`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val yes: (() -> Boolean)? = { true }
                val no: (() -> Boolean)? = null
                return "${'$'}{yes?.invoke()},${'$'}{no?.invoke()}"
            }
            """,
            nullableFunctionType(),
        )
    }

    @Test
    fun `a safe chain through a class property`() {
        CppExecutionHarness.assertProbe(
            """
            class Flags(val on: Boolean)

            class Holder(val flags: Flags?)

            fun probe(): String {
                val h = Holder(Flags(true))
                val empty = Holder(null)
                return "${'$'}{h.flags?.on},${'$'}{empty.flags?.on}"
            }
            """,
            safeChainThroughAProperty(),
        )
    }

    @Test
    fun `a function type nested in another type keeps its own parentheses`() {
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val steps: List<(Int) -> Int> = listOf({ n: Int -> n + 1 }, { n: Int -> n * 2 })
                var value = 3
                for (step in steps) value = step(value)
                return "${'$'}value"
            }
            """,
            listOf<(Int) -> Int>({ n -> n + 1 }, { n -> n * 2 }).fold(3) { v, step -> step(v) }.toString(),
        )
    }
}
