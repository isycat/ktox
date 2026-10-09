package com.isycat.ktox.cpp

import com.isycat.ktox.annotations.NativeName
import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * What a NATIVE enum's value knows about itself, EXECUTED under zig c++.
 *
 * A `@NativeName` enum's entries are the HOST's values — the numbers it defines under its own names — so nothing the
 * Kotlin enum answers from its declaration survives into the emitted code by itself: `.name` and `.ordinal` are not
 * members of a number, and a string conversion printed the number. Core lowers each of them from the declaration on
 * the classpath, as the `when` a person would write (the dynamic twins are LuaNativeEnumMembersTest and
 * JsNativeEnumMembersTest).
 *
 * Each expected value is what the same Kotlin answers in this JVM, where the fixture is an ordinary Kotlin enum.
 */
@RunWith(CppProbeBatch::class)
class CppNativeEnumMembersTest {
    /** What the host declares: the enum's own type name and a constant per entry. */
    private val hostEnum =
        """
        #include <cstdint>
        using EngineOrder_t = int32_t;
        constexpr int32_t ENGINE_ORDER_NONE = 0;
        constexpr int32_t ENGINE_ORDER_MOVE = 1;
        constexpr int32_t ENGINE_ORDER_STOP = 2;
        """

    @Test
    fun `a value's name, ordinal and string conversion are the entry's, not the host's number`() {
        CppExecutionHarness.assertProbe(
            """
            import com.isycat.ktox.cpp.EngineOrder

            fun probe(): String {
                val order = EngineOrder.MOVE
                return order.name + "," + order.ordinal + "," + order.toString() + "," + order
            }
            """,
            EngineOrder.MOVE.let { it.name + "," + it.ordinal + "," + it.toString() + "," + it },
            prelude = hostEnum,
        )
    }

    @Test
    fun `entries and valueOf are the declaration's, and compareTo answers by the entries' order`() {
        CppExecutionHarness.assertProbe(
            """
            import com.isycat.ktox.cpp.EngineOrder

            fun probe(): String =
                "" + EngineOrder.entries.size + "," + EngineOrder.valueOf("STOP").name + "," +
                    EngineOrder.STOP.compareTo(EngineOrder.NONE) + "," + (EngineOrder.NONE < EngineOrder.STOP)
            """,
            "" + EngineOrder.entries.size + "," + EngineOrder.valueOf("STOP").name + "," +
                EngineOrder.STOP.compareTo(EngineOrder.NONE) + "," + (EngineOrder.NONE < EngineOrder.STOP),
            prelude = hostEnum,
        )
    }

    @Test
    fun `a data class holding a value prints the entry's name, as Kotlin does`() {
        CppExecutionHarness.assertProbe(
            """
            import com.isycat.ktox.cpp.EngineOrder

            data class Step(val order: EngineOrder, val at: Int)

            fun probe(): String = "" + Step(EngineOrder.STOP, 3)
            """,
            "" + Step(EngineOrder.STOP, 3),
            prelude = hostEnum,
        )
    }

    private data class Step(
        val order: EngineOrder,
        val at: Int,
    )
}

/** A native enum: the type names the host's own enum and each entry the constant the host defines for it. */
@NativeName("EngineOrder_t")
enum class EngineOrder(
    val value: Int,
) {
    @NativeName("ENGINE_ORDER_NONE")
    NONE(0),

    @NativeName("ENGINE_ORDER_MOVE")
    MOVE(1),

    @NativeName("ENGINE_ORDER_STOP")
    STOP(2),
}
