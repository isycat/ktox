package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `by lazy` computes once, whatever the value turns out to be — the executed matrix ported from
 * JsLazyCachingTest / LuaLazyCachingTest.
 *
 * EXECUTED and COUNTING, because the wrong answer looks right twice over: a multi-statement body
 * ran as discarded statements and never assigned the memo, so `return *__x_lazy;` dereferenced an
 * empty `std::optional` (UB — this machine's release CRT quietly answered 0) and the body re-ran
 * on every read; and a NULLABLE lazy assigned `std::nullopt` to its `optional<optional<T>>` memo,
 * which DISENGAGES the outer optional instead of storing an engaged empty inner — computed-null
 * spelled identically to never-computed, the body re-running forever. Both exit 0.
 *
 * Every probe binds its reads to locals BEFORE building the answer string: emitted C++ `+`
 * concatenation evaluates its operands in unspecified order, so a template reading `runs` next
 * to the calls that bump it would race the very count it asserts.
 */
@RunWith(CppProbeBatch::class)
class CppLazyCachingTest {
    @Test
    fun `a lazy with a real value still caches`() {
        CppExecutionHarness.assertProbe(
            """
                var runs = 0

                val cached: Int by lazy {
                    runs += 1
                    7
                }

                fun probe(): String {
                    val first = cached
                    val second = cached
                    return "${'$'}{first}/${'$'}{second}/${'$'}{runs}"
                }
            """,
            "7/7/1",
        )
    }

    @Test
    fun `a lazy null computes once`() {
        CppExecutionHarness.assertProbe(
            """
                var runs = 0

                val cached: String? by lazy {
                    runs += 1
                    null
                }

                fun probe(): String {
                    val first = cached
                    val second = cached
                    return "${'$'}{first}/${'$'}{second}/${'$'}{runs}"
                }
            """,
            "null/null/1",
        )
    }

    @Test
    fun `a single-statement lazy null memoizes`() {
        // Single-statement body: isolates the nullopt-disengages-the-memo half from the
        // multi-statement-body half, which the counting tests above trip first.
        CppExecutionHarness.assertProbe(
            """
                var runs = 0

                fun compute(): Int? {
                    runs += 1
                    return null
                }

                val absent: Int? by lazy { compute() }

                fun probe(): String {
                    val first = absent == null
                    val second = absent == null
                    return "${'$'}{first}/${'$'}{second}/${'$'}{runs}"
                }
            """,
            "true/true/1",
        )
    }

    @Test
    fun `a lazy false computes once`() {
        CppExecutionHarness.assertProbe(
            """
                var runs = 0

                val cached: Boolean by lazy {
                    runs += 1
                    false
                }

                fun probe(): String {
                    val first = cached
                    val second = cached
                    return "${'$'}{first}/${'$'}{second}/${'$'}{runs}"
                }
            """,
            "false/false/1",
        )
    }

    @Test
    fun `a member lazy null computes once`() {
        CppExecutionHarness.assertProbe(
            """
                var runs = 0

                class Holder {
                    val cached: String? by lazy {
                        runs += 1
                        null
                    }
                }

                fun probe(): String {
                    val h = Holder()
                    val first = h.cached
                    val second = h.cached
                    return "${'$'}{first}/${'$'}{second}/${'$'}{runs}"
                }
            """,
            "null/null/1",
        )
    }

    @Test
    fun `two instances each compute their own`() {
        CppExecutionHarness.assertProbe(
            """
                var runs = 0

                class Holder(val n: Int) {
                    val cached: Int by lazy {
                        runs += 1
                        n
                    }
                }

                fun probe(): String {
                    val first = Holder(1).cached
                    val second = Holder(2).cached
                    return "${'$'}{first}/${'$'}{second}/${'$'}{runs}"
                }
            """,
            "1/2/2",
        )
    }

    @Test
    fun `a companion lazy computes once`() {
        CppExecutionHarness.assertProbe(
            """
                var runs = 0

                class Registry {
                    companion object {
                        val slots: Int by lazy {
                            runs += 1
                            42
                        }
                    }
                }

                fun probe(): String {
                    val first = Registry.slots
                    val second = Registry.slots
                    return "${'$'}{first}/${'$'}{second}/${'$'}{runs}"
                }
            """,
            "42/42/1",
        )
    }
}
