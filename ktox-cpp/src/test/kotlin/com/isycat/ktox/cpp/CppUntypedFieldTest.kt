package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A class property with no DECLARED type takes the type of what it is initialized with, EXECUTED under zig c++. The
 * field was emitted as `auto items;`, which C++ does not allow for a non-static member, so an ordinary Kotlin class
 * holding a list, a set, a map or a counter did not compile at all. Each expected value is what the same Kotlin
 * answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppUntypedFieldTest {
    @Test
    fun `an untyped property takes the type of its initializer`() {
        CppExecutionHarness.assertProbe(
            """
            class Bag {
                val items = mutableListOf<Int>()
                val seen = mutableSetOf<String>()
                val counts = mutableMapOf<String, Int>()
                var total = 0
                val name = "bag"

                fun add(item: Int) {
                    items.add(item)
                    seen.add("" + item)
                    counts[name] = items.size
                    total = total + item
                }
            }

            fun probe(): String {
                val bag = Bag()
                bag.add(2)
                bag.add(3)
                bag.add(2)
                return "" + bag.items.size + "|" + bag.seen.size + "|" + bag.counts["bag"] + "|" + bag.total + "|" +
                    bag.name
            }
            """,
            "3|2|3|7|bag",
        )
    }
}
