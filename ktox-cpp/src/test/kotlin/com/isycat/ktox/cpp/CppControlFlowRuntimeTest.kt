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
}
