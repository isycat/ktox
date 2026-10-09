package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Subtrees core MOVES while it rewrites keep the frontend's types, EXECUTED under zig c++.
 *
 * Four rewrites move a piece of the source into a declaration they build and then put that declaration into the tree:
 * a destructuring declaration's initializer (into a temp), a delegated property's initializer (`by lazy { … }`, into a
 * holder), a class delegation's delegate (`: Named by Impl(…)`, into a stored field), and a nested-class reference
 * (`Outer.Nested(…)`, flattened to its selector). Each used a PSI call that inserts a COPY, so the moved piece in the
 * tree was a node the frontend never analyzed. This backend decides a string concatenation from its operands' types,
 * so `"x" + n` inside any of them went out as `const char*` arithmetic — the destructured case printed part of the
 * binary's string table.
 *
 * Two of the four rewrites are pinned only in the lua and JS twins (LuaMovedSubtreeTest, JsMovedSubtreeTest): this
 * backend does not build either shape at all yet, for reasons of its own that no copy caused. A flattened
 * `Outer.Nested(…)` loses the `Outer::` qualifier C++ needs, and a class delegation stores its delegate in a field
 * initializer, where the constructor parameters it reads are not in scope.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each rewrite is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppMovedSubtreeTest {
    private object Jvm {
        data class P(
            val s: String,
            val k: Int,
        )

        data class Q(
            val v: Int,
        )

        fun q(n: Int): Q = Q(n)

        class Lazy(
            val n: Int,
        ) {
            val v: String by lazy { "z" + n + "/" + (q(n) == q(n)) }
        }

        fun destructured(n: Int): String {
            val (s, k) = P("x" + n, if (q(n) == q(n)) 1 else 0)
            return s + "/" + k
        }

        fun lazily(n: Int): String = Lazy(n).v
    }

    private val common =
        """
        data class Q(val v: Int)

        fun q(n: Int): Q = Q(n)
        """.trimIndent()

    // Each case carries only its own declarations, so a shape one backend cannot build fails only its own case.
    private val cases =
        mapOf(
            "destructured" to
                """
                data class P(val s: String, val k: Int)

                fun destructured(n: Int): String {
                    val (s, k) = P("x" + n, if (q(n) == q(n)) 1 else 0)
                    return s + "/" + k
                }
                """,
            "lazily" to
                """
                class Lazy(val n: Int) {
                    val v: String by lazy { "z" + n + "/" + (q(n) == q(n)) }
                }

                fun lazily(n: Int): String = Lazy(n).v
                """,
        )

    private fun sourceFor(call: String): String =
        common + "\n\n" + cases.getValue(call).trimIndent() + "\n\nfun probe(): String = $call(1) + \"|\" + $call(2)\n"

    @Test
    fun `a destructured initializer keeps its types`() {
        CppExecutionHarness.assertProbe(sourceFor("destructured"), Jvm.destructured(1) + "|" + Jvm.destructured(2))
    }

    @Test
    fun `a lazy delegate's initializer keeps its types`() {
        CppExecutionHarness.assertProbe(sourceFor("lazily"), Jvm.lazily(1) + "|" + Jvm.lazily(2))
    }
}
