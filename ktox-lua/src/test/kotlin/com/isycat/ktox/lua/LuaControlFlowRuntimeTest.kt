package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Control flow EXECUTED under LuaJ: where a `try`, a loop or a jump hands control is only visible by
 * running it. Each probe's `probe()` answers a string built along the path the program took; a file
 * that fails to load answers `!!` and the loader's message.
 */
class LuaControlFlowRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-control-flow").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        // The emitted file opens with `require("ktox-lib")`; the lib is already in these globals.
        globals.load("require = function() end", "stub.lua").call()
        val actual =
            runCatching {
                globals.load(lua, "Test.lua").call()
                globals.load("return tostring(probe())", "probe.lua").call().tojstring()
            }.getOrElse { "!! ${it.message}" }
        assertEquals(expected, actual, "probe() under LuaJ:\n$lua")
    }

    @Test
    fun `a try with only a finally runs the finally on every exit`() {
        assertProbe(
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
        assertProbe(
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
        // A try body runs inside a pcall closure, where a plain `break` or `goto continue` has no loop
        // to leave: the file did not load.
        assertProbe(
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
        // The statement form dropped the value, and a body ending in a bare value did not load.
        assertProbe(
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
        // A `run { … }` statement is written in place as a block, so its `return@run` returned from the
        // whole enclosing function.
        assertProbe(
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
        // The catch clauses ran after the try body's pcall and before finally, with nothing between:
        // a return, a break or continue, or an error leaving a catch skipped finally altogether.
        assertProbe(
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

    @Test
    fun `a try used as a value runs its finally`() {
        // The expression form returned straight out of its pcall and never emitted the finally.
        assertProbe(
            """
            var trail = ""

            fun parsed(s: String): Int {
                val n = try {
                    if (s.isEmpty()) throw IllegalArgumentException("empty")
                    s.length
                } catch (e: IllegalArgumentException) {
                    -1
                } finally {
                    trail += "f"
                }
                return n
            }

            fun escalated(): String {
                var out = "none"
                try {
                    val n = try {
                        throw IllegalStateException("inner")
                    } catch (e: IllegalStateException) {
                        throw IllegalArgumentException("outer")
                    } finally {
                        trail += "g"
                    }
                    out = "value ${'$'}n"
                } catch (e: IllegalArgumentException) {
                    out = "escalated"
                }
                return out
            }

            fun wrapped(): String = "<" + (try { "in" } finally { trail += "h" }) + ">"

            fun probe(): String {
                val a = parsed("abc")
                val b = parsed("")
                val c = escalated()
                val w = wrapped()
                val t = trail
                return "${'$'}a|${'$'}b|${'$'}c|${'$'}w|${'$'}t"
            }
            """,
            "3|-1|escalated|<in>|ffgh",
        )
    }
}
