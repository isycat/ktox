package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A plain member keeps being a field when another class in the file gives the same name a setter, EXECUTED under
 * zig c++.
 *
 * C++ routes a write of a name some class in the file gave a setter body through that class's `setName()`, by the
 * name alone - so `h.hp += 10` on an `H(var hp: Int)` beside a `Tank` whose `hp` has a setter body called a method H
 * has not got, and the file did not compile. Core says which accesses reach a PLAIN property of the receiver's own
 * class (PLAIN_MEMBER_ACCESS), and those are fields whatever the file's other classes declare. Lua and JS decide the
 * same access from core's resolution alone and were never wrong here.
 */
@RunWith(CppProbeBatch::class)
class CppPlainMemberBesideAccessorTest {
    private class H(var hp: Int)

    private class Tank {
        var stored: Int = 0
        var hp: Int
            get() = stored
            set(value) {
                stored = value
            }
    }

    @Test
    fun `a field of one class is not routed through another class's setter of the same name`() {
        val h = H(5)
        h.hp += 10
        h.hp++
        val read = h.hp
        val t = Tank()
        t.hp = 3
        t.hp += 4
        val via = h.let { r -> r.hp -= 1; r.hp }
        CppExecutionHarness.assertProbe(
            """
            class H(var hp: Int)

            class Tank {
                var stored: Int = 0
                var hp: Int
                    get() = stored
                    set(value) {
                        stored = value
                    }
            }

            fun probe(): String {
                val h = H(5)
                h.hp += 10
                h.hp++
                val read = h.hp
                val t = Tank()
                t.hp = 3
                t.hp += 4
                val via = h.let { r -> r.hp -= 1; r.hp }
                return "${'$'}read|${'$'}{t.hp}|${'$'}{t.stored}|${'$'}via"
            }
            """,
            "$read|${t.hp}|${t.stored}|$via",
        )
    }
}
