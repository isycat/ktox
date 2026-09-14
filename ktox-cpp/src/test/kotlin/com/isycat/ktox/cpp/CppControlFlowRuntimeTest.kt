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

    @Test
    fun `break and continue inside a try body reach their loop`() {
        CppExecutionHarness.assertProbe(
            """
                var trail = ""

                fun scan(xs: List<Int>): Int {
                    var n = 0
                    for (x in xs) {
                        try {
                            if (x < 0) break
                            if (x == 0) continue
                            n += x
                        } finally {
                            trail += "f${'$'}x;"
                        }
                    }
                    return n
                }

                fun nested(): String {
                    var out = ""
                    outer@ for (a in listOf(1, 2, 3)) {
                        for (b in listOf(1, 2, 3)) {
                            try {
                                try {
                                    if (b == 2) continue@outer
                                    if (a == 3) break@outer
                                    out += "${'$'}a${'$'}b,"
                                } catch (e: IllegalStateException) {
                                    out += "never"
                                }
                            } finally {
                                out += "."
                            }
                        }
                    }
                    return out
                }

                fun early(xs: List<Int>): Int {
                    for (x in xs) {
                        try {
                            if (x > 1) return x * 10
                        } catch (e: Exception) {
                            return -1
                        }
                    }
                    return 0
                }

                fun probe(): String {
                    val s = scan(listOf(1, 0, 2, -1, 5))
                    val t = trail
                    val n = nested()
                    val e = early(listOf(1, 2))
                    return "${'$'}s|${'$'}t|${'$'}n|${'$'}e"
                }
            """,
            "3|f1;f0;f2;f-1;|11,..21,...|20",
        )
    }

    @Test
    fun `a try that ends a lambda is the lambda's value`() {
        // The statement form dropped the value: the lambda deduced `void` and did not compile.
        CppExecutionHarness.assertProbe(
            """
                var trail = ""

                fun doubled(n: Int): Int = listOf(n).map { x ->
                    try {
                        if (x < 0) throw IllegalStateException("negative")
                        x * 2
                    } catch (e: IllegalStateException) {
                        0
                    }
                }.first()

                fun guarded(s: String): String = run {
                    try {
                        if (s.isEmpty()) throw IllegalArgumentException("empty")
                        "ok:${'$'}s"
                    } catch (e: IllegalArgumentException) {
                        "caught:${'$'}s"
                    } finally {
                        trail += "f"
                    }
                }

                fun probe(): String {
                    val a = doubled(3)
                    val b = doubled(-1)
                    val c = guarded("x")
                    val d = guarded("")
                    val t = trail
                    return "${'$'}a:${'$'}b:${'$'}c:${'$'}d:${'$'}t"
                }
            """,
            "6:0:ok:x:caught::ff",
        )
    }

    @Test
    fun `a labelled return leaves only the run block it names`() {
        CppExecutionHarness.assertProbe(
            """
                fun probe(): String {
                    var s = "a"
                    run {
                        if (s == "a") return@run
                        s = "never"
                    }
                    s += "b"
                    var picked = ""
                    for (i in 0..4) {
                        run {
                            if (i % 2 == 1) return@run
                            picked += "${'$'}i"
                        }
                    }
                    run named@{
                        if (picked.isNotEmpty()) return@named
                        s = "never"
                    }
                    val labelled = run block@{
                        if (s == "ab") return@block "early"
                        "late"
                    }
                    return "${'$'}s|${'$'}picked|${'$'}labelled"
                }
            """,
            "ab|024|early",
        )
    }

    @Test
    fun `finally runs before a catch returns, jumps or throws`() {
        CppExecutionHarness.assertProbe(
            """
                var trail = ""

                fun caught(): String {
                    try {
                        throw IllegalStateException("boom")
                    } catch (e: IllegalStateException) {
                        return "caught"
                    } finally {
                        trail += "a"
                    }
                }

                fun rethrown(): String {
                    var out = "none"
                    try {
                        try {
                            throw IllegalStateException("inner")
                        } catch (e: IllegalStateException) {
                            throw IllegalArgumentException("wrapped")
                        } finally {
                            trail += "b"
                        }
                    } catch (e: IllegalArgumentException) {
                        out = "outer"
                    }
                    return out
                }

                fun jumps(): String {
                    var out = ""
                    for (x in listOf(1, 2, 3)) {
                        try {
                            if (x == 2) throw IllegalStateException("skip")
                            if (x == 3) throw IllegalArgumentException("stop")
                            out += "${'$'}x"
                        } catch (e: IllegalStateException) {
                            continue
                        } catch (e: IllegalArgumentException) {
                            break
                        } finally {
                            trail += "c${'$'}x"
                        }
                    }
                    return out
                }

                fun probe(): String {
                    val a = caught()
                    val b = rethrown()
                    val c = jumps()
                    val t = trail
                    return "${'$'}a|${'$'}b|${'$'}c|${'$'}t"
                }
            """,
            "caught|outer|1|abc1c2c3",
        )
    }
}
