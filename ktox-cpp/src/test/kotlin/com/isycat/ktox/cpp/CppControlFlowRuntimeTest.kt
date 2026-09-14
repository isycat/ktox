package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * Control flow EXECUTED: where a `try`, a loop or a jump hands control is only visible by running it.
 * Each probe's `probe()` answers a string built along the path the program took — the twin of
 * LuaControlFlowRuntimeTest and JsControlFlowRuntimeTest.
 */
class CppControlFlowRuntimeTest {
    @Test
    fun `a try with only a finally runs the finally on every exit`() {
        // The finally guard was declared as `__finally`, which MSVC reserves: no try-finally compiled.
        CppExecutionHarness.assertProbe(
            """
                var trail = ""

                fun work(fail: Boolean): Int {
                    try {
                        trail += "body;"
                        if (fail) return 1
                        trail += "after;"
                    } finally {
                        trail += "finally;"
                    }
                    return 2
                }

                fun risky(fail: Boolean): String {
                    var out = "start"
                    try {
                        try {
                            if (fail) throw IllegalStateException("boom")
                            out += ":ok"
                        } finally {
                            out += ":cleanup"
                        }
                    } catch (e: IllegalStateException) {
                        out += ":caught"
                    }
                    return out
                }

                fun probe(): String {
                    val a = work(false)
                    val b = work(true)
                    return "${'$'}a,${'$'}b,${'$'}trail|" + risky(false) + "|" + risky(true)
                }
            """,
            "2,1,body;after;finally;body;finally;|start:ok:cleanup|start:cleanup:caught",
        )
    }

    @Test
    fun `labelled break and continue leave the loop they name`() {
        // A labelled loop did not render at all, and a labelled jump rendered as the plain one, out
        // of the innermost loop. The last pair repeats its label: the inner loop is the one named.
        CppExecutionHarness.assertProbe(
            """
                fun probe(): String {
                    var a = 0
                    outer@ for (x in listOf(1, 2, 3)) {
                        for (y in listOf(1, 2, 3)) {
                            if (y == 2) continue@outer
                            if (x == 3) break@outer
                            a += 1
                        }
                        a += 100
                    }
                    var b = 0
                    rows@ while (b < 10) {
                        var i = 0
                        while (true) {
                            i++
                            if (i > 3) break@rows
                            b += 4
                        }
                    }
                    var c = 0
                    var k = 0
                    spin@ do {
                        k++
                        for (j in 0 until 5) {
                            if (j == 1) continue@spin
                            c += 10
                        }
                        c += 1000
                    } while (k < 3)
                    var d = 0
                    same@ for (p in listOf(1, 2)) {
                        same@ for (q in listOf(10, 20)) {
                            if (q == 20) continue@same
                            d += p * q
                        }
                        d += 1000
                    }
                    return "${'$'}a:${'$'}b:${'$'}c:${'$'}d"
                }
            """,
            "2:12:30:2030",
        )
    }
}
