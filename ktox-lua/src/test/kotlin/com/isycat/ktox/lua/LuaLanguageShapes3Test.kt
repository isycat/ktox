package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * The lua face of CppLanguageShapes3Test: a third set of everyday Kotlin shapes (named arguments, secondary constructors, require/check/error, two collection batches, repeat and labelled loops, own equals/hashCode inside collections, String.format, a nullable batch, a sealed tree, generics, extensions, function references, abstract bases with super, objects and companions, templates and chars), EXECUTED under LuaJ. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class LuaLanguageShapes3Test {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-language-shapes-3").toFile()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToLuaTranspiler()
            val lua =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val globals = JsePlatform.standardGlobals()
            globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    private class Sink {
        fun put(a: Int, b: Int = a * 2, c: String = "c", d: Boolean = false): String = "" + a + "/" + b + "/" + c + "/" + d

        fun tag(prefix: String = "<", body: String, suffix: String = ">"): String = prefix + body + suffix
    }

    private class Config(val host: String = "h", val port: Int = 80, val secure: Boolean = false) {
        fun show(): String = host + ":" + port + ":" + secure
    }

    private fun top(x: Int, y: Int = x + 1, label: String = "t"): String = label + (x * y)

    private fun namedArgumentsProbe(): String {
        val s = Sink()
        return s.put(1) + "|" + s.put(2, c = "z") + "|" + s.put(d = true, a = 3) + "|" + s.put(4, 5, d = true) + "|" + s.tag(body = "b") + "|" + s.tag(suffix = "]", body = "x", prefix = "[") + "|" + Config(port = 8080).show() + "|" + Config(secure = true, host = "q").show() + "|" + top(y = 3, x = 2) + "|" + top(5, label = "L")
    }

    private class Pt(val x: Int, val y: Int) {
        val trace = mutableListOf<String>()

        constructor(v: Int) : this(v, v) {
            trace.add("sec")
        }

        constructor() : this(0)

        init {
            trace.add("init" + x + y)
        }

        val sum = x + y

        override fun toString(): String = "" + x + "," + y + ":" + sum + ":" + trace.joinToString("")
    }

    private fun secondaryConstructorProbe(): String = "" + Pt(1, 2) + "|" + Pt(3) + "|" + Pt()

    private class BadInput(message: String) : Exception(message)

    private fun parseAge(s: String): Int {
        val n = s.toIntOrNull() ?: throw BadInput("not a number: " + s)
        require(n >= 0) { "negative: " + n }
        check(n < 150) { "too old: " + n }
        if (n == 42) error("no answer")
        return n
    }

    private fun attempt(s: String): String =
        try {
            "ok " + parseAge(s)
        } catch (e: BadInput) {
            "bad " + e.message
        } catch (e: IllegalArgumentException) {
            "arg " + e.message
        } catch (e: IllegalStateException) {
            "state " + e.message
        }

    private fun exceptionsProbe(): String {
        val steps = mutableListOf<String>()
        val r =
            try {
                steps.add("t")
                parseAge("7")
            } catch (e: Exception) {
                steps.add("c")
                -1
            } finally {
                steps.add("f")
            }
        return attempt("7") + "|" + attempt("x") + "|" + attempt("-1") + "|" + attempt("200") + "|" + attempt("42") + "|" + r + steps.joinToString("")
    }

    private fun collectionsAProbe(): String {
        val xs = listOf(5, 3, 8, 1, 9, 2)
        val names = listOf("ann", "bob", "cy")
        val zipped = names.zip(xs).joinToString(",") { (n, x) -> n + x }
        val zipped2 = names.zip(xs) { n, x -> n.length + x }.sum()
        val chunks = xs.chunked(4).joinToString(";") { it.joinToString("") }
        val windows = xs.windowed(3, 2).map { it.sum() }.joinToString(",")
        val (evens, odds) = xs.partition { it % 2 == 0 }
        val byLen = names.associateWith { it.length }.entries.joinToString(",") { it.key + "=" + it.value }
        val grouped = xs.groupBy { it % 3 }.mapValues { it.value.size }.entries.joinToString(",") { "" + it.key + ":" + it.value }
        return zipped + "|" + zipped2 + "|" + chunks + "|" + windows + "|" + evens + odds + "|" + byLen + "|" + grouped
    }

    private fun collectionsBProbe(): String {
        val xs = listOf(5, 3, 8, 1, 9, 2)
        val mutable = xs.toMutableList()
        mutable.removeAt(0)
        mutable.add(0, 7)
        mutable[1] = 4
        val m = mutableMapOf("a" to 1)
        m["b"] = 2
        m.getOrPut("c") { 3 }
        m.getOrPut("a") { 9 }
        m.remove("b")
        val sorted = xs.sortedByDescending { it }.take(3).joinToString("")
        val stats = "" + xs.any { it > 8 } + xs.all { it > 0 } + xs.none { it == 4 } + xs.count { it < 4 } + xs.indexOfFirst { it > 6 } + xs.last { it < 5 } + (xs.firstOrNull { it > 100 } ?: -1)
        val flat = listOf(listOf(1, 2), listOf(3)).flatten().joinToString("") + listOf(1, 2, 3).flatMap { listOf(it, it * 10) }.joinToString(",")
        val distinct = listOf(1, 1, 2, 3, 3).distinct().joinToString("") + listOf("b", "a", "b").toSet().size
        return mutable.joinToString("") + "|" + m + "|" + sorted + "|" + stats + "|" + flat + "|" + distinct
    }

    private fun loopsProbe(): String {
        val sb = StringBuilder()
        repeat(3) { sb.append(it) }
        outer@ for (i in 1..3) {
            for (j in 1..3) {
                if (j == 2) continue@outer
                if (i == 3) break@outer
                sb.append("" + i + j)
            }
        }
        var n = 0
        do {
            n += 2
        } while (n < 5)
        var k = 10
        while (k > 0) {
            k -= 3
            if (k == 4) continue
            sb.append(k)
        }
        return sb.toString() + "|" + n
    }

    private class Money(val cents: Int, val cur: String) {
        override fun equals(other: Any?): Boolean = other is Money && other.cents == cents && other.cur == cur

        override fun hashCode(): Int = cents * 31 + cur.hashCode()

        override fun toString(): String = "" + cents + cur
    }

    private fun equalityProbe(): String {
        val a = Money(5, "eur")
        val b = Money(5, "eur")
        val c = Money(7, "eur")
        val list = listOf(a, c)
        val set = setOf(a, b, c)
        return "" + (a == b) + (a == c) + (a != c) + "|" + (b in list) + list.indexOf(b) + "|" + set.size + "|" + listOf(a, b, c).distinct().size + "|" + a + "|" + (a.hashCode() == b.hashCode()) + "|" + mapOf(a to 1)[b]
    }

    private fun formatProbe(): String =
        "%d-%s".format(3, "x") + "|" + String.format("%.2f", 3.14159) + "|" + "%05d".format(42) + "|" + "%s|%3d|%-3d|".format("a", 7, 7) + "|" + "%x %X %c %%".format(255, 255, 'q') + "|" + "%08.3f".format(-2.5)

    private class Node(val v: Int, val next: Node? = null)

    private fun nullableProbe(): String {
        val n = Node(1, Node(2))
        val s: String? = null
        val t: String? = "hi"
        val o: Any = "hi"
        val npe =
            try {
                s!!.length
            } catch (e: NullPointerException) {
                -1
            }
        val cast = (o as? Int) ?: -2
        val bad =
            try {
                o as Int
                0
            } catch (e: ClassCastException) {
                -3
            }
        var v: String? = null
        val len = if (v != null) v.length else 0
        v = "abc"
        val len2 = if (v != null) v.length else 0
        val chain = n.next?.next?.v ?: n.next?.v ?: 0
        val words = listOf("a", null, "bcd").filterNotNull().joinToString("")
        val lens = listOf("a", null, "bcd").mapNotNull { it?.length }.sum()
        val tk = 5.takeIf { it > 3 }?.let { it * 2 } ?: 0
        return "" + npe + cast + bad + len + len2 + chain + "|" + words + lens + tk + "|" + (t?.uppercase() ?: "none") + (s?.uppercase() ?: "none")
    }

    private sealed class Expr

    private class Num(val v: Int) : Expr()

    private class Add(val l: Expr, val r: Expr) : Expr()

    private class Mul(val l: Expr, val r: Expr) : Expr()

    private class Neg(val e: Expr) : Expr()

    private fun eval(e: Expr): Int =
        when (e) {
            is Num -> e.v
            is Add -> eval(e.l) + eval(e.r)
            is Mul -> eval(e.l) * eval(e.r)
            is Neg -> -eval(e.e)
        }

    private fun show(e: Expr): String =
        when (e) {
            is Num -> "" + e.v
            is Add -> "(" + show(e.l) + "+" + show(e.r) + ")"
            is Mul -> show(e.l) + "*" + show(e.r)
            is Neg -> "-" + show(e.e)
        }

    private fun sealedProbe(): String {
        val e = Add(Num(2), Mul(Num(3), Neg(Num(4))))
        return show(e) + "=" + eval(e)
    }

    private class Stack<T> {
        private val items = mutableListOf<T>()

        fun push(x: T) {
            items.add(x)
        }

        fun pop(): T = items.removeAt(items.size - 1)

        fun peek(): T? = items.lastOrNull()

        fun isEmpty(): Boolean = items.isEmpty()

        val size: Int get() = items.size
    }

    private fun <T> firstAndLast(xs: List<T>): Pair<T, T> = xs.first() to xs.last()

    private fun <K, V> swap(p: Pair<K, V>): Pair<V, K> = p.second to p.first

    private fun genericsProbe(): String {
        val s = Stack<String>()
        s.push("a")
        s.push("b")
        s.push("c")
        val top = s.pop()
        val (f, l) = firstAndLast(listOf(1, 2, 3))
        val sw = swap("k" to 9)
        return top + s.peek() + s.size + s.isEmpty() + "|" + f + l + "|" + sw.first + sw.second + "|" + Stack<Int>().peek()
    }

    private class Vec(val x: Int, val y: Int)

    private fun Vec.len2(): Int = x * x + y * y

    private val Vec.sum: Int get() = x + y

    private fun String.shout(): String = uppercase() + "!"

    private val String.initials: String get() = split(" ").joinToString("") { it.take(1) }

    private fun List<Int>.second(): Int = this[1]

    private fun Int.times2(): Int = this * 2

    private fun <T> List<T>.penultimate(): T = this[size - 2]

    private fun extensionsProbe(): String {
        val v = Vec(3, 4)
        return "" + v.len2() + v.sum + "|" + "hi there".shout() + "|" + "ada lovelace".initials + "|" + listOf(4, 5, 6).second() + 7.times2() + listOf("p", "q", "r").penultimate()
    }

    private fun twice(n: Int): Int = n * 2

    private class Fmt(val prefix: String) {
        fun wrap(s: String): String = prefix + s
    }

    private fun compose(f: (Int) -> Int, g: (Int) -> Int): (Int) -> Int = { f(g(it)) }

    private fun adder(k: Int): (Int) -> Int = { it + k }

    private fun apply2(x: Int, f: (Int) -> Int): Int = f(f(x))

    private fun functionValuesProbe(): String {
        val fmt = Fmt("<")
        val ops: List<(Int) -> Int> = listOf(::twice, adder(3), compose(::twice, adder(1)))
        val applied = ops.map { it(5) }.joinToString(",")
        val mapped = listOf(1, 2).map(::twice).joinToString("")
        val bound = listOf("a", "b").map(fmt::wrap).joinToString("")
        var op: (Int, Int) -> Int = { a, b -> a + b }
        val r1 = op(2, 3)
        op = { a, b -> a * b }
        val r2 = op(2, 3)
        return applied + "|" + mapped + "|" + bound + "|" + r1 + r2 + "|" + apply2(1, ::twice) + apply2(1) { it + 10 }
    }

    private abstract class Shape(val name: String) {
        abstract fun area(): Int

        open fun describe(): String = name + ":" + area()

        fun twice(): Int = area() * 2
    }

    private open class Rect(val w: Int, val h: Int) : Shape("rect") {
        override fun area(): Int = w * h

        override fun describe(): String = super.describe() + "!"
    }

    private class Square(side: Int) : Rect(side, side) {
        override fun describe(): String = "sq " + super.describe()
    }

    private class Circle(val r: Int) : Shape("circle") {
        override fun area(): Int = 3 * r * r
    }

    private fun inheritanceProbe(): String {
        val shapes: List<Shape> = listOf(Rect(2, 3), Square(2), Circle(1))
        return shapes.joinToString(",") { it.describe() } + "|" + shapes.sumOf { it.twice() } + "|" + shapes.filterIsInstance<Rect>().size + "|" + (shapes[1] is Rect) + (shapes[2] is Rect)
    }

    private object Registry {
        private val items = mutableListOf<String>()
        var created = 0

        init {
            items.add("seed")
        }

        fun add(s: String): Int {
            items.add(s)
            created++
            return items.size
        }

        fun dump(): String = items.joinToString("+")
    }

    private class Ticket private constructor(val id: Int) {
        companion object {
            const val PREFIX = "T-"
            private var next = 1

            fun issue(): Ticket = Ticket(next++)
        }

        fun label(): String = PREFIX + id
    }

    private fun objectsProbe(): String {
        Registry.add("a")
        val n = Registry.add("b")
        val t1 = Ticket.issue()
        val t2 = Ticket.issue()
        return Registry.dump() + n + Registry.created + "|" + t1.label() + t2.label() + Ticket.PREFIX
    }

    private fun templatesProbe(): String {
        val name = "Ada"
        val n = 3
        val items = listOf(1, 2)
        val t = "hi $name, ${n * 2} items: ${items.joinToString("/")} ${if (n > 2) "many" else "few"} ${items.size}${'$'}"
        val chars = "abc".map { it + 1 }.joinToString("") + "abc".reversed() + "a-b-c".split("-").size + "x".repeat(3) + "Hello".lowercase().count { it == 'l' }
        val c = 'a' + 2
        val cmp = "" + ("apple" < "banana") + "abc".compareTo("abd") + "b".compareTo("a")
        val lines = "l1\nl2\nl3".lines().size
        val trimmed = "  pad  ".trim() + "|" + "xxhixx".trim('x') + "|" + "hello".replaceFirstChar { it.uppercase() } + "|" + "a,b,,c".split(",").filter { it.isNotEmpty() }.size
        return t + "|" + chars + c + "|" + cmp + "|" + lines + "|" + trimmed
    }

    @Test
    fun `named arguments on a member, a constructor and a function`() {
        assertEquals(
            namedArgumentsProbe(),
            probe(
                """
                class Sink {
                    fun put(a: Int, b: Int = a * 2, c: String = "c", d: Boolean = false): String = "" + a + "/" + b + "/" + c + "/" + d

                    fun tag(prefix: String = "<", body: String, suffix: String = ">"): String = prefix + body + suffix
                }

                class Config(val host: String = "h", val port: Int = 80, val secure: Boolean = false) {
                    fun show(): String = host + ":" + port + ":" + secure
                }

                fun top(x: Int, y: Int = x + 1, label: String = "t"): String = label + (x * y)

                fun probe(): String {
                    val s = Sink()
                    return s.put(1) + "|" + s.put(2, c = "z") + "|" + s.put(d = true, a = 3) + "|" + s.put(4, 5, d = true) + "|" + s.tag(body = "b") + "|" + s.tag(suffix = "]", body = "x", prefix = "[") + "|" + Config(port = 8080).show() + "|" + Config(secure = true, host = "q").show() + "|" + top(y = 3, x = 2) + "|" + top(5, label = "L")
                }
                """,
            ),
        )
    }

    @Test
    fun `secondary constructors and init order`() {
        assertEquals(
            secondaryConstructorProbe(),
            probe(
                """
                class Pt(val x: Int, val y: Int) {
                    val trace = mutableListOf<String>()

                    constructor(v: Int) : this(v, v) {
                        trace.add("sec")
                    }

                    constructor() : this(0)

                    init {
                        trace.add("init" + x + y)
                    }

                    val sum = x + y

                    override fun toString(): String = "" + x + "," + y + ":" + sum + ":" + trace.joinToString("")
                }

                fun probe(): String = "" + Pt(1, 2) + "|" + Pt(3) + "|" + Pt()
                """,
            ),
        )
    }

    @Test
    fun `require, check, error and a custom exception are caught by type`() {
        assertEquals(
            exceptionsProbe(),
            probe(
                """
                class BadInput(message: String) : Exception(message)

                fun parseAge(s: String): Int {
                    val n = s.toIntOrNull() ?: throw BadInput("not a number: " + s)
                    require(n >= 0) { "negative: " + n }
                    check(n < 150) { "too old: " + n }
                    if (n == 42) error("no answer")
                    return n
                }

                fun attempt(s: String): String =
                    try {
                        "ok " + parseAge(s)
                    } catch (e: BadInput) {
                        "bad " + e.message
                    } catch (e: IllegalArgumentException) {
                        "arg " + e.message
                    } catch (e: IllegalStateException) {
                        "state " + e.message
                    }

                fun probe(): String {
                    val steps = mutableListOf<String>()
                    val r =
                        try {
                            steps.add("t")
                            parseAge("7")
                        } catch (e: Exception) {
                            steps.add("c")
                            -1
                        } finally {
                            steps.add("f")
                        }
                    return attempt("7") + "|" + attempt("x") + "|" + attempt("-1") + "|" + attempt("200") + "|" + attempt("42") + "|" + r + steps.joinToString("")
                }
                """,
            ),
        )
    }

    @Test
    fun `zip, chunked, windowed, partition, associateWith and groupBy`() {
        assertEquals(
            collectionsAProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = listOf(5, 3, 8, 1, 9, 2)
                    val names = listOf("ann", "bob", "cy")
                    val zipped = names.zip(xs).joinToString(",") { (n, x) -> n + x }
                    val zipped2 = names.zip(xs) { n, x -> n.length + x }.sum()
                    val chunks = xs.chunked(4).joinToString(";") { it.joinToString("") }
                    val windows = xs.windowed(3, 2).map { it.sum() }.joinToString(",")
                    val (evens, odds) = xs.partition { it % 2 == 0 }
                    val byLen = names.associateWith { it.length }.entries.joinToString(",") { it.key + "=" + it.value }
                    val grouped = xs.groupBy { it % 3 }.mapValues { it.value.size }.entries.joinToString(",") { "" + it.key + ":" + it.value }
                    return zipped + "|" + zipped2 + "|" + chunks + "|" + windows + "|" + evens + odds + "|" + byLen + "|" + grouped
                }
                """,
            ),
        )
    }

    @Test
    fun `mutation, getOrPut, sortedByDescending, predicates, flatten and distinct`() {
        assertEquals(
            collectionsBProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = listOf(5, 3, 8, 1, 9, 2)
                    val mutable = xs.toMutableList()
                    mutable.removeAt(0)
                    mutable.add(0, 7)
                    mutable[1] = 4
                    val m = mutableMapOf("a" to 1)
                    m["b"] = 2
                    m.getOrPut("c") { 3 }
                    m.getOrPut("a") { 9 }
                    m.remove("b")
                    val sorted = xs.sortedByDescending { it }.take(3).joinToString("")
                    val stats = "" + xs.any { it > 8 } + xs.all { it > 0 } + xs.none { it == 4 } + xs.count { it < 4 } + xs.indexOfFirst { it > 6 } + xs.last { it < 5 } + (xs.firstOrNull { it > 100 } ?: -1)
                    val flat = listOf(listOf(1, 2), listOf(3)).flatten().joinToString("") + listOf(1, 2, 3).flatMap { listOf(it, it * 10) }.joinToString(",")
                    val distinct = listOf(1, 1, 2, 3, 3).distinct().joinToString("") + listOf("b", "a", "b").toSet().size
                    return mutable.joinToString("") + "|" + m + "|" + sorted + "|" + stats + "|" + flat + "|" + distinct
                }
                """,
            ),
        )
    }

    @Test
    fun `repeat, labelled break and continue, do-while`() {
        assertEquals(
            loopsProbe(),
            probe(
                """
                fun probe(): String {
                    val sb = StringBuilder()
                    repeat(3) { sb.append(it) }
                    outer@ for (i in 1..3) {
                        for (j in 1..3) {
                            if (j == 2) continue@outer
                            if (i == 3) break@outer
                            sb.append("" + i + j)
                        }
                    }
                    var n = 0
                    do {
                        n += 2
                    } while (n < 5)
                    var k = 10
                    while (k > 0) {
                        k -= 3
                        if (k == 4) continue
                        sb.append(k)
                    }
                    return sb.toString() + "|" + n
                }
                """,
            ),
        )
    }

    @Test
    fun `a class with its own equals, hashCode and toString inside collections`() {
        assertEquals(
            equalityProbe(),
            probe(
                """
                class Money(val cents: Int, val cur: String) {
                    override fun equals(other: Any?): Boolean = other is Money && other.cents == cents && other.cur == cur

                    override fun hashCode(): Int = cents * 31 + cur.hashCode()

                    override fun toString(): String = "" + cents + cur
                }

                fun probe(): String {
                    val a = Money(5, "eur")
                    val b = Money(5, "eur")
                    val c = Money(7, "eur")
                    val list = listOf(a, c)
                    val set = setOf(a, b, c)
                    return "" + (a == b) + (a == c) + (a != c) + "|" + (b in list) + list.indexOf(b) + "|" + set.size + "|" + listOf(a, b, c).distinct().size + "|" + a + "|" + (a.hashCode() == b.hashCode()) + "|" + mapOf(a to 1)[b]
                }
                """,
            ),
        )
    }

    @Test
    fun `String format`() {
        assertEquals(
            formatProbe(),
            probe(
                """
                fun probe(): String =
                    "%d-%s".format(3, "x") + "|" + String.format("%.2f", 3.14159) + "|" + "%05d".format(42) + "|" + "%s|%3d|%-3d|".format("a", 7, 7) + "|" + "%x %X %c %%".format(255, 255, 'q') + "|" + "%08.3f".format(-2.5)
                """,
            ),
        )
    }

    @Test
    fun `a nullable batch - not-null assertion, safe cast, cast failure, smart casts, filterNotNull`() {
        assertEquals(
            nullableProbe(),
            probe(
                """
                class Node(val v: Int, val next: Node? = null)

                fun probe(): String {
                    val n = Node(1, Node(2))
                    val s: String? = null
                    val t: String? = "hi"
                    val o: Any = "hi"
                    val npe =
                        try {
                            s!!.length
                        } catch (e: NullPointerException) {
                            -1
                        }
                    val cast = (o as? Int) ?: -2
                    val bad =
                        try {
                            o as Int
                            0
                        } catch (e: ClassCastException) {
                            -3
                        }
                    var v: String? = null
                    val len = if (v != null) v.length else 0
                    v = "abc"
                    val len2 = if (v != null) v.length else 0
                    val chain = n.next?.next?.v ?: n.next?.v ?: 0
                    val words = listOf("a", null, "bcd").filterNotNull().joinToString("")
                    val lens = listOf("a", null, "bcd").mapNotNull { it?.length }.sum()
                    val tk = 5.takeIf { it > 3 }?.let { it * 2 } ?: 0
                    return "" + npe + cast + bad + len + len2 + chain + "|" + words + lens + tk + "|" + (t?.uppercase() ?: "none") + (s?.uppercase() ?: "none")
                }
                """,
            ),
        )
    }

    @Test
    fun `a sealed expression tree evaluates and prints`() {
        assertEquals(
            sealedProbe(),
            probe(
                """
                sealed class Expr

                class Num(val v: Int) : Expr()

                class Add(val l: Expr, val r: Expr) : Expr()

                class Mul(val l: Expr, val r: Expr) : Expr()

                class Neg(val e: Expr) : Expr()

                fun eval(e: Expr): Int =
                    when (e) {
                        is Num -> e.v
                        is Add -> eval(e.l) + eval(e.r)
                        is Mul -> eval(e.l) * eval(e.r)
                        is Neg -> -eval(e.e)
                    }

                fun show(e: Expr): String =
                    when (e) {
                        is Num -> "" + e.v
                        is Add -> "(" + show(e.l) + "+" + show(e.r) + ")"
                        is Mul -> show(e.l) + "*" + show(e.r)
                        is Neg -> "-" + show(e.e)
                    }

                fun probe(): String {
                    val e = Add(Num(2), Mul(Num(3), Neg(Num(4))))
                    return show(e) + "=" + eval(e)
                }
                """,
            ),
        )
    }

    @Test
    fun `a generic Stack and generic functions over Pair`() {
        assertEquals(
            genericsProbe(),
            probe(
                """
                class Stack<T> {
                    private val items = mutableListOf<T>()

                    fun push(x: T) {
                        items.add(x)
                    }

                    fun pop(): T = items.removeAt(items.size - 1)

                    fun peek(): T? = items.lastOrNull()

                    fun isEmpty(): Boolean = items.isEmpty()

                    val size: Int get() = items.size
                }

                fun <T> firstAndLast(xs: List<T>): Pair<T, T> = xs.first() to xs.last()

                fun <K, V> swap(p: Pair<K, V>): Pair<V, K> = p.second to p.first

                fun probe(): String {
                    val s = Stack<String>()
                    s.push("a")
                    s.push("b")
                    s.push("c")
                    val top = s.pop()
                    val (f, l) = firstAndLast(listOf(1, 2, 3))
                    val sw = swap("k" to 9)
                    return top + s.peek() + s.size + s.isEmpty() + "|" + f + l + "|" + sw.first + sw.second + "|" + Stack<Int>().peek()
                }
                """,
            ),
        )
    }

    @Test
    fun `extension functions and properties on own and stdlib types`() {
        assertEquals(
            extensionsProbe(),
            probe(
                """
                class Vec(val x: Int, val y: Int)

                fun Vec.len2(): Int = x * x + y * y

                val Vec.sum: Int get() = x + y

                fun String.shout(): String = uppercase() + "!"

                val String.initials: String get() = split(" ").joinToString("") { it.take(1) }

                fun List<Int>.second(): Int = this[1]

                fun Int.times2(): Int = this * 2

                fun <T> List<T>.penultimate(): T = this[size - 2]

                fun probe(): String {
                    val v = Vec(3, 4)
                    return "" + v.len2() + v.sum + "|" + "hi there".shout() + "|" + "ada lovelace".initials + "|" + listOf(4, 5, 6).second() + 7.times2() + listOf("p", "q", "r").penultimate()
                }
                """,
            ),
        )
    }

    @Test
    fun `function references, bound references and function-typed values`() {
        assertEquals(
            functionValuesProbe(),
            probe(
                """
                fun twice(n: Int): Int = n * 2

                class Fmt(val prefix: String) {
                    fun wrap(s: String): String = prefix + s
                }

                fun compose(f: (Int) -> Int, g: (Int) -> Int): (Int) -> Int = { f(g(it)) }

                fun adder(k: Int): (Int) -> Int = { it + k }

                fun apply2(x: Int, f: (Int) -> Int): Int = f(f(x))

                fun probe(): String {
                    val fmt = Fmt("<")
                    val ops: List<(Int) -> Int> = listOf(::twice, adder(3), compose(::twice, adder(1)))
                    val applied = ops.map { it(5) }.joinToString(",")
                    val mapped = listOf(1, 2).map(::twice).joinToString("")
                    val bound = listOf("a", "b").map(fmt::wrap).joinToString("")
                    var op: (Int, Int) -> Int = { a, b -> a + b }
                    val r1 = op(2, 3)
                    op = { a, b -> a * b }
                    val r2 = op(2, 3)
                    return applied + "|" + mapped + "|" + bound + "|" + r1 + r2 + "|" + apply2(1, ::twice) + apply2(1) { it + 10 }
                }
                """,
            ),
        )
    }

    @Test
    fun `an abstract base, open overrides and super calls`() {
        assertEquals(
            inheritanceProbe(),
            probe(
                """
                abstract class Shape(val name: String) {
                    abstract fun area(): Int

                    open fun describe(): String = name + ":" + area()

                    fun twice(): Int = area() * 2
                }

                open class Rect(val w: Int, val h: Int) : Shape("rect") {
                    override fun area(): Int = w * h

                    override fun describe(): String = super.describe() + "!"
                }

                class Square(side: Int) : Rect(side, side) {
                    override fun describe(): String = "sq " + super.describe()
                }

                class Circle(val r: Int) : Shape("circle") {
                    override fun area(): Int = 3 * r * r
                }

                fun probe(): String {
                    val shapes: List<Shape> = listOf(Rect(2, 3), Square(2), Circle(1))
                    return shapes.joinToString(",") { it.describe() } + "|" + shapes.sumOf { it.twice() } + "|" + shapes.filterIsInstance<Rect>().size + "|" + (shapes[1] is Rect) + (shapes[2] is Rect)
                }
                """,
            ),
        )
    }

    @Test
    fun `an object with state and a companion factory with a const`() {
        assertEquals(
            objectsProbe(),
            probe(
                """
                object Registry {
                    private val items = mutableListOf<String>()
                    var created = 0

                    init {
                        items.add("seed")
                    }

                    fun add(s: String): Int {
                        items.add(s)
                        created++
                        return items.size
                    }

                    fun dump(): String = items.joinToString("+")
                }

                class Ticket private constructor(val id: Int) {
                    companion object {
                        const val PREFIX = "T-"
                        private var next = 1

                        fun issue(): Ticket = Ticket(next++)
                    }

                    fun label(): String = PREFIX + id
                }

                fun probe(): String {
                    Registry.add("a")
                    val n = Registry.add("b")
                    val t1 = Ticket.issue()
                    val t2 = Ticket.issue()
                    return Registry.dump() + n + Registry.created + "|" + t1.label() + t2.label() + Ticket.PREFIX
                }
                """,
            ),
        )
    }

    @Test
    fun `string templates and a char batch`() {
        assertEquals(
            templatesProbe(),
            probe(
                """
                fun probe(): String {
                    val name = "Ada"
                    val n = 3
                    val items = listOf(1, 2)
                    val t = "hi ${'$'}name, ${'$'}{n * 2} items: ${'$'}{items.joinToString("/")} ${'$'}{if (n > 2) "many" else "few"} ${'$'}{items.size}${'$'}{'${'$'}'}"
                    val chars = "abc".map { it + 1 }.joinToString("") + "abc".reversed() + "a-b-c".split("-").size + "x".repeat(3) + "Hello".lowercase().count { it == 'l' }
                    val c = 'a' + 2
                    val cmp = "" + ("apple" < "banana") + "abc".compareTo("abd") + "b".compareTo("a")
                    val lines = "l1\nl2\nl3".lines().size
                    val trimmed = "  pad  ".trim() + "|" + "xxhixx".trim('x') + "|" + "hello".replaceFirstChar { it.uppercase() } + "|" + "a,b,,c".split(",").filter { it.isNotEmpty() }.size
                    return t + "|" + chars + c + "|" + cmp + "|" + lines + "|" + trimmed
                }
                """,
            ),
        )
    }
}
