package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's SIZED collection factories — `IntArray(n)`, `IntArray(n) { … }`, `Array(n) { … }`, `List(n) { … }`,
 * `MutableList(n) { … }` and `arrayOfNulls<T>(n)` — EXECUTED under zig c++.
 *
 * They look like constructors and are not, and this backend had no rendering for any of them. `IntArray(3)` went out
 * as a call to a C++ name nothing declares, and `IntArray(3) { it }` went out WITHOUT its size, as
 * `IntArray([&](auto&& it) { … })`. Core registers the family (KotlinMetadata.SIZED_COLLECTION_FACTORIES) and lua and
 * js render it; this backend never read the registry.
 *
 * A negative size is not one failure but two: an ARRAY of negative size is a NegativeArraySizeException, while
 * `List(n) { … }` builds an ArrayList, whose capacity check is an IllegalArgumentException.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case, so one that does not
 * build cannot hide what the others answer.
 */
@RunWith(CppProbeBatch::class)
class CppSizedFactoryTest {
    @Test
    fun `a sized primitive array is filled with its element default`() {
        val ints = IntArray(3)
        val flags = BooleanArray(2)
        val doubles = DoubleArray(1)
        val kotlin = "" + ints[2] + ints.size + "," + flags[1] + flags.size + "," + (doubles[0] == 0.0)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val ints = IntArray(3)
                val flags = BooleanArray(2)
                val doubles = DoubleArray(1)
                return "" + ints[2] + ints.size + "," + flags[1] + flags.size + "," + (doubles[0] == 0.0)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `an initializer receives each index`() {
        val squares = IntArray(3) { it * it }
        val names = Array(2) { "x$it" }
        val kotlin = "" + squares[0] + squares[1] + squares[2] + squares.size + "," + names[0] + names[1] + names.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val squares = IntArray(3) { it * it }
                val names = Array(2) { "x${'$'}it" }
                return "" + squares[0] + squares[1] + squares[2] + squares.size + "," + names[0] + names[1] + names.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `List and MutableList build from an initializer`() {
        val xs = List(3) { it + 1 }
        val ys = MutableList(2) { it * 10 }
        ys.add(99)
        val kotlin = "" + xs[0] + xs[2] + xs.size + "," + ys[1] + ys[2] + ys.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = List(3) { it + 1 }
                val ys = MutableList(2) { it * 10 }
                ys.add(99)
                return "" + xs[0] + xs[2] + xs.size + "," + ys[1] + ys[2] + ys.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `arrayOfNulls holds nulls`() {
        val slots = arrayOfNulls<String>(2)
        slots[1] = "b"
        val kotlin = "" + (slots[0] == null) + "," + slots[1] + "," + slots.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val slots = arrayOfNulls<String>(2)
                slots[1] = "b"
                return "" + (slots[0] == null) + "," + slots[1] + "," + slots.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a negative size is the exception Kotlin throws for that factory`() {
        val kotlin =
            sizeFace { IntArray(-1).size } + "/" + sizeFace { IntArray(-1) { it }.size } + "/" +
                sizeFace { Array(-1) { "" }.size } + "/" + sizeFace { arrayOfNulls<String>(-1).size } + "/" +
                sizeFace { List(-1) { it }.size } + "/" + sizeFace { MutableList(-1) { it }.size }
        CppExecutionHarness.assertProbe(
            """
            fun sizeFace(block: () -> Int): String =
                try {
                    "" + block()
                } catch (e: NegativeArraySizeException) {
                    "NegativeArraySizeException"
                } catch (e: IllegalArgumentException) {
                    "IllegalArgumentException"
                }

            fun probe(): String =
                sizeFace { IntArray(-1).size } + "/" + sizeFace { IntArray(-1) { it }.size } + "/" +
                    sizeFace { Array(-1) { "" }.size } + "/" + sizeFace { arrayOfNulls<String>(-1).size } + "/" +
                    sizeFace { List(-1) { it }.size } + "/" + sizeFace { MutableList(-1) { it }.size }
            """,
            kotlin,
        )
    }

    /** The probe's `sizeFace` chain, answered by this JVM's Kotlin. */
    private fun sizeFace(block: () -> Int): String =
        try {
            "" + block()
        } catch (e: NegativeArraySizeException) {
            "NegativeArraySizeException"
        } catch (e: IllegalArgumentException) {
            "IllegalArgumentException"
        }
}
