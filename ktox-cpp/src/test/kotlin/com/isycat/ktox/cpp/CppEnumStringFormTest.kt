package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A PROGRAM's own enum becomes the ENTRY's name in a string, and knows its name and position, EXECUTED under zig c++.
 *
 * A C++ enumerator knows neither its name nor its position, so `.name` and `.ordinal` did not compile at all and a
 * string form printed the underlying number. The enum's emission now carries both, and core rewrites a string
 * conversion of an enum into the `.name` a person would write (the twins are LuaEnumStringFormTest and
 * JsEnumStringFormTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppEnumStringFormTest {
    @Test
    fun `an enum knows its name and its position`() {
        CppExecutionHarness.assertProbe(
            """
            enum class Slot { FIRST, SECOND, THIRD }

            fun probe(): String {
                val slot = Slot.SECOND
                return slot.name + "," + slot.ordinal + "," + Slot.THIRD.name + "," + Slot.FIRST.ordinal
            }
            """,
            Slot.SECOND.name + "," + Slot.SECOND.ordinal + "," + Slot.THIRD.name + "," + Slot.FIRST.ordinal,
        )
    }

    @Test
    fun `a string conversion prints the entry's name, alone and in a list`() {
        CppExecutionHarness.assertProbe(
            """
            enum class Slot { FIRST, SECOND, THIRD }

            fun probe(): String {
                val slot = Slot.THIRD
                return "" + slot + "," + listOf(Slot.FIRST, Slot.SECOND)
            }
            """,
            "" + Slot.THIRD + "," + listOf(Slot.FIRST, Slot.SECOND),
        )
    }

    private enum class Slot { FIRST, SECOND, THIRD }
}
