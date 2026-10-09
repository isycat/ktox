package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A compound assignment's TARGET runs its effect once, EXECUTED under zig c++.
 *
 * The twin of LuaCompoundTargetOnceTest. C++'s Int-wrapping helpers already take the lvalue by reference, so the
 * effect ran once here before the core lift existed - which is a claim until something executes it, and the lift now
 * runs for every target alike.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppCompoundTargetOnceTest {
    private class Counter(var n: Int)

    @Test
    fun `an effectful receiver of a compound assignment runs once`() {
        var picks = 0
        val counter = Counter(5)
        fun pick(): Counter {
            picks += 1
            return counter
        }
        pick().n += 2
        pick().n -= 1
        pick().n *= 3
        CppExecutionHarness.assertProbe(
            """
                class Counter(var n: Int)

                var picks = 0
                val counter = Counter(5)

                fun pick(): Counter {
                    picks += 1
                    return counter
                }

                fun probe(): String {
                    pick().n += 2
                    pick().n -= 1
                    pick().n *= 3
                    return "${'$'}{counter.n}|${'$'}picks"
                }
            """,
            "${counter.n}|$picks",
        )
    }

    @Test
    fun `an effectful index and array of an indexed target run once each`() {
        var slotReads = 0
        var arrayReads = 0
        val slots = intArrayOf(10, 20, 30)
        fun which(): Int {
            slotReads += 1
            return 1
        }
        fun arr(): IntArray {
            arrayReads += 1
            return slots
        }
        arr()[which()] += 5
        slots[which()] *= 2
        CppExecutionHarness.assertProbe(
            """
                var slotReads = 0
                var arrayReads = 0
                val slots = intArrayOf(10, 20, 30)

                fun which(): Int {
                    slotReads += 1
                    return 1
                }

                fun arr(): IntArray {
                    arrayReads += 1
                    return slots
                }

                fun probe(): String {
                    arr()[which()] += 5
                    slots[which()] *= 2
                    return "${'$'}{slots.joinToString()}|${'$'}slotReads|${'$'}arrayReads"
                }
            """,
            "${slots.joinToString()}|$slotReads|$arrayReads",
        )
    }

    @Test
    fun `an effectful receiver of a step runs once`() {
        var picks = 0
        val counter = Counter(0)
        fun pick(): Counter {
            picks += 1
            return counter
        }
        pick().n++
        pick().n--
        ++pick().n
        CppExecutionHarness.assertProbe(
            """
                class Counter(var n: Int)

                var picks = 0
                val counter = Counter(0)

                fun pick(): Counter {
                    picks += 1
                    return counter
                }

                fun probe(): String {
                    pick().n++
                    pick().n--
                    ++pick().n
                    return "${'$'}{counter.n}|${'$'}picks"
                }
            """,
            "${counter.n}|$picks",
        )
    }
}
