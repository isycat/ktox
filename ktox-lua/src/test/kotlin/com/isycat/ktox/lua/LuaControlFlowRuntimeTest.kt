package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * Control flow EXECUTED under LuaJ: where a `try`, a loop or a jump hands control is only visible by
 * running it. Each probe's `probe()` answers a string built along the path the program took; a file
 * that fails to load answers `!!` and the loader's message.
 */
class LuaControlFlowRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-control-flow").toFile()

    /** Runs [source]'s `probe()` under LuaJ, asserts it answers [expected], and answers the emitted Lua. */
    private fun assertProbe(
        source: String,
        expected: String,
    ): String {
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
        return lua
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

    @Test
    fun `a jump out of an inlined lambda leaves what it names`() {
        // Kotlin inlines these lambdas, so the jump leaves the function, lambda or loop around them. A
        // bare return was refused, a labelled one to an outer lambda returned from the inner one alone,
        // and a break or continue did not load.
        assertProbe(NON_LOCAL_EXITS, NON_LOCAL_EXITS_ANSWER)
    }

    @Test
    fun `an increment that ends a lambda counts, and answers the value Kotlin gives it`() {
        // Ending a lambda, `n++` was return-wrapped as `return n = n + 1`, which lua does not load.
        assertProbe(
            """
            fun probe(): String {
                var n = 0
                listOf(1, 2, 3).forEach { n++ }
                var k = 10
                val olds = listOf(1, 2).map { k++ }
                var m = 0
                val news = listOf(1, 2).map { ++m }
                return "${'$'}n|" + olds.joinToString(",") + "|${'$'}k|" + news.joinToString(",")
            }
            """,
            "3|10,11|12|1,2",
        )
    }

    @Test
    fun `a jump inside an if, when or try used as a value leaves what it names`() {
        // The value was written as a function called in place: a return answered the value while the
        // function went on, and a break or continue did not load.
        assertProbe(VALUE_JUMPS, VALUE_JUMPS_ANSWER)
    }

    @Test
    fun `a throw standing where a value is expected throws from there`() {
        assertProbe(
            """
            fun fail(message: String): Nothing = throw IllegalStateException(message)

            fun never(): Int = throw IllegalArgumentException("never")

            class Gate(val ready: Boolean) {
                val broken: Int
                    get() = throw IllegalStateException("broken")
            }

            fun branchCode(k: Int): Int {
                return when (k) {
                    0 -> 1
                    else -> throw IllegalArgumentException("k")
                }
            }

            fun bodyCode(k: Int): Int = when (k) {
                0 -> 2
                else -> throw IllegalArgumentException("k")
            }

            fun checked(ok: Boolean): Int {
                val v = if (ok) 3 else throw IllegalStateException("no")
                return v
            }

            fun orThrow(n: Int?): Int {
                val w = n ?: throw IllegalStateException("null")
                return w
            }

            fun viaFail(): Int = fail("h")

            fun pickOrFail(k: Int): Int = when (k) {
                0 -> 5
                else -> fail("i")
            }

            fun probe(): String {
                var out = ""
                try { fail("a") } catch (e: IllegalStateException) { out += "a" }
                try { never() } catch (e: IllegalArgumentException) { out += "b" }
                try {
                    val v = Gate(true).broken
                    out += "${'$'}v"
                } catch (e: IllegalStateException) {
                    out += "c"
                }
                out += "${'$'}{branchCode(0)}"
                try { branchCode(1) } catch (e: IllegalArgumentException) { out += "d" }
                out += "${'$'}{bodyCode(0)}"
                try { bodyCode(1) } catch (e: IllegalArgumentException) { out += "e" }
                out += "${'$'}{checked(true)}"
                try { checked(false) } catch (e: IllegalStateException) { out += "f" }
                out += "${'$'}{orThrow(4)}"
                try { orThrow(null) } catch (e: IllegalStateException) { out += "g" }
                try { viaFail() } catch (e: IllegalStateException) { out += "h" }
                out += "${'$'}{pickOrFail(0)}"
                try { pickOrFail(1) } catch (e: IllegalStateException) { out += "i" }
                return out
            }
            """,
            "abc1d2e3f4gh5i",
        )
    }

    @Test
    fun `a try used as a value in an operand, argument or template yields its value`() {
        assertProbe(
            """
            class Trail {
                var text: String = ""
            }

            fun risky(k: Int): Int {
                if (k < 0) throw IllegalStateException("neg")
                return k
            }

            fun sum(a: Int, b: Int): Int =
                1 + try { risky(a) } catch (e: IllegalStateException) { 0 } + try { risky(b) } catch (e: IllegalStateException) { 10 }

            fun first(k: Int): Int = listOf(try { risky(k) } catch (e: IllegalStateException) { 0 }).first()

            fun traced(k: Int, trail: Trail): Int =
                maxOf(-5, try { risky(k) } catch (e: IllegalStateException) { -1 } finally { trail.text += "f" })

            fun label(k: Int): String = "v=" + try { risky(k).toString() } catch (e: IllegalStateException) { "x" }

            fun probe(): String {
                val trail = Trail()
                val a = "${'$'}{sum(1, -1)}${'$'}{sum(0, 0) + 1}"
                val b = "${'$'}{first(-3)}"
                val c = "${'$'}{traced(7, trail)}:${'$'}{traced(-7, trail)}"
                val d = trail.text
                val e = label(-1)
                return "${'$'}a|${'$'}b|${'$'}c|${'$'}d|${'$'}e"
            }
            """,
            "122|0|7:-1|ff|v=x",
        )
    }

    @Test
    fun `a break or return that Lua finds statements after still ends its block`() {
        // LuaJIT, like Lua 5.1, requires `break` and `return` to END their block. LuaJ lets a break stand anywhere,
        // so only the emitted text shows it: a break ahead of a continuing loop's label, or ahead of unreachable
        // statements, was written bare. A return ahead of unreachable statements did not load at all.
        val lua =
            assertProbe(
                """
                fun firstEven(xs: List<Int>): Int {
                    var found = -1
                    for (x in xs) {
                        if (x % 2 != 0) continue
                        found = x
                        break
                    }
                    return found
                }

                fun upTo(xs: List<Int>, stop: Int): Int {
                    var sum = 0
                    for (x in xs) {
                        if (x == stop) {
                            break
                            sum += 100
                        }
                        sum += x
                    }
                    return sum
                }

                fun early(): Int {
                    return 7
                    println("unreachable")
                }

                fun probe(): String = "${'$'}{firstEven(listOf(1, 3, 4, 6))}|${'$'}{upTo(listOf(1, 2, 3), 3)}|${'$'}{early()}"
                """,
                "4|3|7",
            )
        assertEquals(2, Regex("do break end").findAll(lua).count(), "each break ends a block of its own:\n$lua")
        assertContains(lua, "do return 7 end")
    }

    @Test
    fun `a jump elvis in an operand, an argument or an expression body leaves what it names`() {
        // In an expression body the elvis had no block to be hoisted into: `maxOf(a ?: return -1, …)` was refused.
        assertProbe(
            """
            fun describe(x: String?): String {
                return "v=" + (x ?: return "none")
            }

            fun odd(x: Int): Int? {
                if (x % 2 == 0) return null
                return x
            }

            fun total(xs: List<Int>): Int {
                var sum = 0
                for (x in xs) {
                    sum += odd(x) ?: continue
                }
                return sum
            }

            fun untilEven(xs: List<Int>): Int {
                var sum = 0
                for (x in xs) {
                    sum += odd(x) ?: break
                }
                return sum
            }

            fun pair(a: Int?, b: Int?): Int = maxOf(a ?: return -1, b ?: return -2)

            fun probe(): String {
                val a = "${'$'}{describe("3")},${'$'}{describe(null)}"
                val b = total(listOf(1, 2, 3))
                val c = untilEven(listOf(1, 3, 4, 5))
                val d = "${'$'}{pair(1, 2)},${'$'}{pair(null, 2)},${'$'}{pair(1, null)}"
                return "${'$'}a|${'$'}b|${'$'}c|${'$'}d"
            }
            """,
            "v=3,none|4|4|2,-1,-2",
        )
    }
}

internal const val VALUE_JUMPS_ANSWER = "2,-5|11,22,31|10|4|7,-5|1|100,-100,4|-1,4|2,0,6|1,-7,4|10,21"

internal val VALUE_JUMPS =
    """
    fun pick(ok: Boolean): Int {
        val x: Int = if (ok) 1 else { val t = 5; return -t }
        return x + 1
    }

    fun code(k: Int): Int {
        val s = when (k) {
            0 -> 10
            1 -> { val q = 2; return 20 + q }
            else -> 30
        }
        return s + 1
    }

    fun firstTens(): Int {
        var n = 0
        for (x in listOf(1, 2, 3)) {
            val d = when (x) {
                2 -> break
                else -> x * 10
            }
            n += d
        }
        return n
    }

    fun skipTwo(): Int {
        var n = 0
        for (x in listOf(1, 2, 3)) {
            val d = if (x == 2) { val z = 1; continue } else x
            n += d
        }
        return n
    }

    fun parsed(k: Int): Int {
        val v = try {
            if (k < 0) return -5
            k * 2
        } catch (e: IllegalStateException) {
            0
        }
        return v + 1
    }

    fun upToTwo(): Int {
        var n = 0
        for (x in listOf(1, 2, 3)) {
            val d = try { if (x == 2) break; x } catch (e: IllegalStateException) { 0 }
            n += d
        }
        return n
    }

    fun chosen(k: Int): Int {
        return when (k) {
            0 -> 100
            else -> { if (k < 0) return -100; k }
        }
    }

    fun sign(v: Int): Int = if (v < 0) return -1 else v

    fun doubledOrZero(xs: List<Int>): String = xs.map { if (it < 0) return@map 0 else it * 2 }.joinToString(",")

    fun viaRun(k: Int): Int {
        var seen = 0
        run {
            when (k) {
                0 -> 5
                else -> { if (k < 0) return -7; seen = k; k }
            }
        }
        return seen + 1
    }

    fun fail(message: String): Nothing {
        throw IllegalStateException(message)
    }

    fun strict(k: Int): Int {
        val s = when (k) {
            0 -> 10
            1 -> return 21
            else -> fail("bad")
        }
        return s
    }

    fun probe(): String {
        val a = "${'$'}{pick(true)},${'$'}{pick(false)}"
        val b = "${'$'}{code(0)},${'$'}{code(1)},${'$'}{code(7)}"
        val c = firstTens()
        val d = skipTwo()
        val e = "${'$'}{parsed(3)},${'$'}{parsed(-1)}"
        val f = upToTwo()
        val g = "${'$'}{chosen(0)},${'$'}{chosen(-3)},${'$'}{chosen(4)}"
        val h = "${'$'}{sign(-4)},${'$'}{sign(4)}"
        val i = doubledOrZero(listOf(1, -2, 3))
        val j = "${'$'}{viaRun(0)},${'$'}{viaRun(-2)},${'$'}{viaRun(3)}"
        val k = "${'$'}{strict(0)},${'$'}{strict(1)}"
        return "${'$'}a|${'$'}b|${'$'}c|${'$'}d|${'$'}e|${'$'}f|${'$'}g|${'$'}h|${'$'}i|${'$'}j|${'$'}k"
    }
    """

internal const val NON_LOCAL_EXITS_ANSWER = "3|neg:-2|42|13|-1|2|found|f|3|5|5"

internal val NON_LOCAL_EXITS =
    """
    var trail = ""

    inline fun each(xs: List<Int>, block: (Int) -> Unit) {
        for (x in xs) block(x)
    }

    fun firstOver(xs: List<Int>, limit: Int): Int {
        each(xs) { x -> if (x > limit) return x }
        return -1
    }

    fun firstNegative(xs: List<Int>): String {
        xs.forEach { if (it < 0) return "neg:${'$'}it" }
        return "none"
    }

    fun viaLet(v: Int?): Int {
        v?.let { if (it > 0) return it * 2; it }
        return 0
    }

    fun sum(rows: List<List<Int>>): Int {
        var total = 0
        rows.forEach row@{ row ->
            row.forEach { v ->
                if (v < 0) return -1
                if (v == 0) return@row
                total += v
            }
            total += 10
        }
        return total
    }

    fun loops(): Int {
        var n = 0
        for (x in listOf(1, 2, 3)) {
            listOf(5, 6, 7).forEach { y ->
                if (y == 6) continue
                if (x == 3) break
                n += 1
            }
            n += 100
        }
        return n
    }

    fun guarded(xs: List<Int>): String {
        try {
            xs.forEach {
                try {
                    if (it == 7) return "found"
                } catch (e: Exception) {
                    return "swallowed"
                } finally {
                    trail += "f"
                }
            }
        } catch (e: Exception) {
            return "caught"
        }
        return "missing"
    }

    fun depth(n: Int): Int {
        listOf(n).forEach { if (it <= 0) return 0 }
        listOf(n).forEach { return 1 + depth(it - 1) }
        return -100
    }

    class Shelf(val xs: List<Int>) {
        val firstBig: Int
            get() {
                xs.forEach { if (it > 4) return it }
                return -1
            }
    }

    fun pick(xs: List<Int>): Int = run outer@{
        xs.forEach { if (it > 4) return@outer it }
        0
    }

    fun probe(): String {
        val a = firstOver(listOf(1, 3, 5), 2)
        val b = firstNegative(listOf(4, -2))
        val c = viaLet(21)
        val d = sum(listOf(listOf(1, 0, 5), listOf(2)))
        val e = sum(listOf(listOf(1), listOf(-3)))
        val f = loops()
        val g = guarded(listOf(7))
        val t = trail
        val h = depth(3)
        val i = Shelf(listOf(1, 5, 9)).firstBig
        val j = pick(listOf(1, 5, 9))
        return "${'$'}a|${'$'}b|${'$'}c|${'$'}d|${'$'}e|${'$'}f|${'$'}g|${'$'}t|${'$'}h|${'$'}i|${'$'}j"
    }
    """
