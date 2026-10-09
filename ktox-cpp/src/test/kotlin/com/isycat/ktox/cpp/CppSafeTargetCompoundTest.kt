package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A compound assignment or a `++`/`--` through a SAFE call, EXECUTED under zig c++.
 *
 * The twin of LuaSafeTargetCompoundTest: C++ bound the safe read's temporary to the step helper's reference, which
 * does not compile. Core lowers the statement into `?.let`, the shape every target renders.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppSafeTargetCompoundTest {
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
    fun `a safe compound assignment and a safe step act once, skip a null, and answer as Kotlin does`() {
        var picks = 0
        val shared = H(10)
        fun pick(): H? {
            picks += 1
            return shared
        }
        val h: H? = H(5)
        val none: H? = null
        h?.hp++
        none?.hp++
        h?.hp += 10
        none?.hp += 10
        val old = h?.hp++
        val missing = none?.hp++
        pick()?.hp++
        pick()?.hp += 2
        val edge: H? = H(Int.MAX_VALUE)
        edge?.hp++
        val t: Tank? = Tank()
        t?.hp += 5
        val tOld = t?.hp++
        val tNone: Tank? = null
        tNone?.hp += 5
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

            var picks = 0
            val shared = H(10)

            fun pick(): H? {
                picks += 1
                return shared
            }

            fun probe(): String {
                val h: H? = H(5)
                val none: H? = null
                h?.hp++
                none?.hp++
                h?.hp += 10
                none?.hp += 10
                val old = h?.hp++
                val missing = none?.hp++
                pick()?.hp++
                pick()?.hp += 2
                val edge: H? = H(Int.MAX_VALUE)
                edge?.hp++
                val t: Tank? = Tank()
                t?.hp += 5
                val tOld = t?.hp++
                val tNone: Tank? = null
                tNone?.hp += 5
                return "${'$'}{h?.hp}|${'$'}{none?.hp}|${'$'}old|${'$'}missing|${'$'}{shared.hp}|${'$'}picks|${'$'}{edge?.hp}|${'$'}{t?.hp}|${'$'}tOld|${'$'}{tNone?.hp}"
            }
            """,
            "${h?.hp}|${none?.hp}|$old|$missing|${shared.hp}|$picks|${edge?.hp}|${t?.hp}|$tOld|${tNone?.hp}",
        )
    }
}
