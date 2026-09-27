package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.truncate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The js face of CppLanguageShapes7Test: a seventh set of everyday Kotlin shapes (ArrayDeque, StringBuilder, joinToString options, operator overloads, sealed interfaces, abstract/interface properties, equals/hashCode keys, destructuring, scope chains, loops, generics, higher-order functions, kotlin.math, Long, preconditions, recursion, parameter defaults), EXECUTED on V8. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class JsLanguageShapes7Test {
    private val tempDir: File = Files.createTempDirectory("ktox-js-shapes7").toFile()

    // A sequence source needs the sequence runtime, which a panorama page loads as its own script.
    private val sequenceLib: String =
        checkNotNull(javaClass.getResourceAsStream("/ktox_sequence.js")) { "ktox_sequence.js missing" }.bufferedReader().readText()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToJsTranspiler(useV8 = true)
            val js =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val result =
                V8TestEngine.run(
                    listOf("\"use strict\";", "var $ = { Msg: function () {} };", KtoxJsRuntime.all, sequenceLib, js, "console.log(String(probe()));", "").joinToString(System.lineSeparator()),
                )
            if (result.exitCode == 0) result.output.trim() else "!! ${result.output.take(500)}\n--- js:\n$js"
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    private fun dequeProbe(): String {
        val q = ArrayDeque<Int>()
        q.addLast(1)
        q.addLast(2)
        q.addFirst(0)
        val first = q.removeFirst()
        val last = q.removeLast()
        q.addLast(9)
        var walked = ""
        for (x in q) walked += x
        val stack = ArrayDeque<String>()
        stack.addLast("a")
        stack.addLast("b")
        val top = stack.last()
        val popped = stack.removeLast()
        return "" + first + last + "|" + walked + q.size + q.first() + q.last() + "|" + top + popped + stack.size + stack.isEmpty() + "|" + q.contains(9) + q.indexOf(9) + q.toList()
    }

    private fun builderProbe(): String {
        val sb = StringBuilder()
        sb.append("hello")
        sb.append(' ')
        sb.append(42)
        sb.insert(0, ">")
        sb.append(true)
        val len = sb.length
        sb.deleteAt(0)
        sb.reverse()
        val reversed = sb.toString()
        sb.reverse()
        sb.setLength(5)
        val cut = sb.toString()
        sb.clear()
        sb.append("x")
        val built =
            buildString {
                for (i in 1..3) {
                    append(i)
                    if (i < 3) append(",")
                }
                appendLine()
                append("end")
            }
        return "" + len + "|" + reversed + "|" + cut + "|" + sb + sb.length + "|" + built.replace("\n", "/") + "|" + sb.indexOf("x") + StringBuilder("ab").append("c").insert(1, "-")
    }

    private fun joinProbe(): String {
        val xs = listOf(1, 2, 3, 4, 5)
        val a = xs.joinToString(separator = "-", prefix = "<", postfix = ">")
        val b = xs.joinToString(limit = 2, truncated = "…")
        val c = xs.joinToString("") { (it * 2).toString() }
        val margin =
            """
            |one
            |  two
            """.trimMargin()
        val lines = margin.lines()
        val chunks = "abcdefg".chunked(3)
        val windows = "abcd".windowed(2)
        val zipped = "abc".zip("xyz") { p, q -> "" + p + q }
        val counted = "banana".count { it == 'a' }
        val after = "key=value=x".substringAfter("=") + "," + "none".substringAfter("=", "?") + "," + "a.b".substringBeforeLast(".", "!")
        return a + "|" + b + "|" + c + "|" + lines.size + lines[1] + "|" + chunks + windows + "|" + zipped + counted + "|" + after + "|" + "x".repeat(3) + "ab".compareTo("ab") + "abc".take(2) + "abc".drop(2) + "abc".takeLast(1)
    }

    private class Grid(val w: Int, val h: Int) {
        private val cells = IntArray(w * h)

        operator fun get(
            x: Int,
            y: Int,
        ): Int = cells[y * w + x]

        operator fun set(
            x: Int,
            y: Int,
            v: Int,
        ) {
            cells[y * w + x] = v
        }

        operator fun contains(v: Int): Boolean = cells.contains(v)

        operator fun invoke(x: Int): Int = get(x, 0)

        operator fun iterator(): Iterator<Int> = cells.toList().iterator()

        operator fun unaryMinus(): Grid {
            val g = Grid(w, h)
            for (i in cells.indices) g.cells[i] = -cells[i]
            return g
        }

        operator fun times(k: Int): Grid {
            val g = Grid(w, h)
            for (i in cells.indices) g.cells[i] = cells[i] * k
            return g
        }

        operator fun plus(other: Grid): Grid {
            val g = Grid(w, h)
            for (i in cells.indices) g.cells[i] = cells[i] + other.cells[i]
            return g
        }

        fun total(): Int = cells.sum()
    }

    private fun operatorsProbe(): String {
        val g = Grid(2, 2)
        g[0, 0] = 1
        g[1, 1] = 4
        g[1, 0] = 2
        val neg = -g
        val scaled = g * 3
        val sum = g + scaled
        var walked = ""
        for (v in g) walked += v
        return "" + g[1, 1] + g(1) + "|" + (4 in g) + (7 in g) + "|" + neg.total() + scaled.total() + sum.total() + "|" + walked + "|" + neg[1, 1] + sum[1, 0]
    }

    private sealed interface Event {
        val priority: Int
    }

    private data class Click(val x: Int, val y: Int) : Event {
        override val priority: Int get() = 1
    }

    private data class Key(val code: Char) : Event {
        override val priority: Int = 2
    }

    private data object Tick : Event {
        override val priority: Int = 0
    }

    private enum class Suit(val symbol: String) {
        HEARTS("h"),
        SPADES("s"),
        ;

        fun label(): String = name.lowercase() + symbol
    }

    private fun describe(e: Event): String =
        when (e) {
            is Click -> "click" + e.x + e.y
            is Key -> "key" + e.code
            Tick -> "tick"
        }

    private fun sealedInterfaceProbe(): String {
        val events: List<Event> = listOf(Click(1, 2), Tick, Key('k'), Tick)
        val described = events.joinToString(",") { describe(it) }
        val prios = events.map { it.priority }
        val ticks = events.count { it == Tick }
        val labels = Suit.entries.joinToString(",") { it.label() }
        val spades = Suit.valueOf("SPADES")
        return described + "|" + prios + ticks + "|" + labels + "|" + spades.label() + "|" + (Tick.toString()) + "|" + (Click(1, 2) == Click(1, 2)) + (events[1] === Tick)
    }

    private abstract class Shape(val name: String) {
        abstract val sides: Int
        open val label: String get() = name + sides

        abstract fun area(): Double

        fun summary(): String = label + ":" + area()
    }

    private interface Colored {
        val color: String
        val shade: String get() = color + "-light"
    }

    private class Square(val side: Double) : Shape("square"), Colored {
        override val sides: Int = 4
        override val color: String = "red"

        override fun area(): Double = side * side
    }

    private class Tri(val base: Double, val height: Double) : Shape("tri"), Colored {
        override val sides: Int get() = 3
        override val label: String get() = "T" + super.label
        override val color: String get() = "blue"
        override val shade: String get() = "dark-" + super.shade

        override fun area(): Double = base * height / 2
    }

    private fun propertiesProbe(): String {
        val shapes: List<Shape> = listOf(Square(2.0), Tri(4.0, 3.0))
        val summaries = shapes.joinToString(";") { it.summary() }
        val colored: List<Colored> = listOf(Square(1.0), Tri(1.0, 1.0))
        val shades = colored.joinToString(";") { it.shade }
        val total = shapes.sumOf { it.sides }
        return summaries + "|" + shades + "|" + total + "|" + shapes.maxByOrNull { it.area() }?.name
    }

    private class Coord(val x: Int, val y: Int) {
        override fun equals(other: Any?): Boolean = other is Coord && other.x == x && other.y == y

        override fun hashCode(): Int = x * 31 + y

        override fun toString(): String = "(" + x + "," + y + ")"
    }

    private fun keysProbe(): String {
        val a = Coord(1, 2)
        val b = Coord(1, 2)
        val c = Coord(2, 1)
        val set = mutableSetOf(a, b, c)
        val map = mutableMapOf(a to "first")
        map[b] = "second"
        map[c] = "third"
        val visited = mutableSetOf<Coord>()
        val path = listOf(Coord(0, 0), Coord(0, 1), Coord(0, 0))
        var repeats = 0
        for (p in path) if (!visited.add(p)) repeats += 1
        return "" + (a == b) + (a === b) + (a != c) + "|" + set.size + map.size + map[Coord(1, 2)] + "|" + set.contains(Coord(2, 1)) + "|" + repeats + visited.size + "|" + listOf(a, c).indexOf(Coord(2, 1)) + a.hashCode() + "|" + set.sortedBy { it.x }
    }

    private class Span(val start: Int, val end: Int) {
        operator fun component1(): Int = start

        operator fun component2(): Int = end
    }

    private fun destructuringProbe(): String {
        val (s, e) = Span(3, 9)
        val pairs = listOf("a" to 1, "b" to 2)
        val joined = pairs.joinToString(",") { (k, v) -> k + v }
        val m = mapOf("x" to 10, "y" to 20)
        var walked = ""
        for ((k, v) in m) walked += k + v
        val (first, _, third) = Triple(1, 2, 3)
        val swapped = pairs.map { (k, v) -> v to k }
        val (q, r) = 17 divmod 5
        var nested = ""
        for ((i, p) in pairs.withIndex()) nested += "" + i + p.first
        val lambda = { (a, b): Pair<Int, Int> -> a * b }
        return "" + s + e + "|" + joined + "|" + walked + "|" + first + third + "|" + swapped + "|" + q + r + "|" + nested + "|" + lambda(3 to 4) + m.entries.joinToString("") { (k, v) -> k + (v / 10) }
    }

    private infix fun Int.divmod(d: Int): Pair<Int, Int> = Pair(this / d, this % d)

    private fun scopeProbe(): String {
        val text: String? = "value"
        val none: String? = null
        val a = text?.let { it.uppercase() } ?: "-"
        val b = none?.let { it.uppercase() } ?: "-"
        val c = text?.takeIf { it.length > 3 }?.length ?: 0
        val d = text?.takeUnless { it.startsWith("v") } ?: "skip"
        val list = mutableListOf<Int>().apply { add(1); add(2) }.also { it.add(3) }
        val e = list.run { size * 10 + first() }
        val f = with(StringBuilder()) { append("w"); append(list.size); toString() }
        val g = none.let { it ?: "n" }.also { }
        val h = text!!.length
        val i = (text ?: return "early").length
        return a + b + "|" + c + d + "|" + list + e + "|" + f + g + h + i + "|" + text.let { s -> s.length }.takeIf { it > 3 }
    }

    private fun loopsProbe(): String {
        var acc = ""
        repeat(3) { acc += it }
        var n = 0
        do {
            n += 2
        } while (n < 7)
        var i = 10
        var steps = 0
        while (i > 0) {
            i -= 3
            steps += 1
            if (steps > 5) break
        }
        var found = -1
        search@ for (row in 0 until 3) {
            for (col in 0 until 3) {
                when {
                    row * col == 2 -> {
                        found = row * 10 + col
                        break@search
                    }
                    col > row -> continue@search
                }
            }
        }
        var collected = ""
        for (k in 5 downTo 1 step 2) collected += k
        val evens = (1..10).filter { it % 2 == 0 }.map { it * it }
        var idx = 0
        val squares = mutableListOf<Int>()
        while (true) {
            idx += 1
            if (idx % 2 == 1) continue
            if (idx > 6) break
            squares.add(idx * idx)
        }
        return acc + "|" + n + steps + i + "|" + found + "|" + collected + "|" + evens + squares
    }

    private interface Source<out T> {
        fun next(): T
    }

    private interface Sink<in T> {
        fun put(item: T)
    }

    private class Counter(private var n: Int) : Source<Int> {
        override fun next(): Int {
            n += 1
            return n
        }
    }

    private class Collector<T> : Sink<T> {
        val seen = mutableListOf<String>()

        override fun put(item: T) {
            seen.add(item.toString())
        }
    }

    private class Bag<T> {
        private val items = mutableListOf<T>()

        fun add(item: T): Bag<T> {
            items.add(item)
            return this
        }

        fun get(i: Int): T = items[i]

        fun size(): Int = items.size

        fun <R> mapAll(f: (T) -> R): List<R> = items.map(f)
    }

    private fun <T> drain(
        source: Source<T>,
        sink: Sink<T>,
        count: Int,
    ) {
        repeat(count) { sink.put(source.next()) }
    }

    private fun <T> pairUp(
        a: T,
        b: T,
    ): List<T> where T : Comparable<T>, T : Any = if (a <= b) listOf(a, b) else listOf(b, a)

    private fun varianceProbe(): String {
        val src: Source<Int> = Counter(0)
        val collector = Collector<Int>()
        drain(Counter(10), collector, 3)
        val bag = Bag<String>().add("x").add("yy")
        val lengths = bag.mapAll { it.length }
        val strings = Collector<String>()
        strings.put("s")
        return "" + src.next() + "|" + collector.seen + "|" + bag.size() + bag.get(1) + lengths + "|" + pairUp(3, 1) + pairUp("b", "a") + "|" + collector.seen.size + strings.seen
    }

    private class Point(val x: Int, val y: Int) {
        fun dist(): Int = abs(x) + abs(y)

        override fun toString(): String = "P" + x + y
    }

    private fun compose(
        f: (Int) -> Int,
        g: (Int) -> Int,
    ): (Int) -> Int = { g(f(it)) }

    private fun applyTwice(
        x: Int,
        f: (Int) -> Int = { it + 1 },
    ): Int = f(f(x))

    private fun StringBuilder.tag(s: String): StringBuilder = append("<").append(s).append(">")

    private fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

    private fun higherOrderProbe(): String {
        val points = listOf(1 to 2, 3 to 4).map { (x, y) -> Point(x, y) }
        val dists = points.map(Point::dist)
        val p = Point(-1, 5)
        val bound = p::dist
        val inc: (Int) -> Int = Int::inc
        val add = { a: Int, b: Int -> a + b }
        val add5 = { x: Int -> add(x, 5) }
        val chain = compose(add5, inc)
        val built = build { tag("a"); tag("b") }
        val fns = mapOf("double" to { x: Int -> x * 2 }, "neg" to { x: Int -> -x })
        val applied = fns.entries.sortedBy { it.key }.joinToString(",") { it.key + it.value(3) }
        val strings = listOf("aa", "b").map(String::length)
        return "" + points + dists + "|" + bound() + inc(1) + chain(1) + "|" + applyTwice(1) + applyTwice(1) { it * 3 } + "|" + built + "|" + applied + strings + "|" + listOf(3, 1, 2).sortedWith(Comparator { a, b -> b - a })
    }

    private fun mathProbe(): String {
        val a = 2.0.pow(10).toInt()
        val b = sqrt(144.0).toInt()
        val c = floor(-1.5).toInt()
        val d = ceil(-1.5).toInt()
        val e = truncate(-1.7).toInt()
        val f = 2.5.roundToInt() + 3.5.roundToInt() + (-2.5).roundToInt()
        val g = 7.7.roundToLong()
        val h = abs(-3) + abs(-2.5).toInt()
        val i = sign(-4.0).toInt() + sign(0.0).toInt() + sign(9.0).toInt()
        val j = hypot(3.0, 4.0).toInt()
        val k = (PI * 100).toInt()
        val l = minOf(3, 1, 2) + maxOf(3, 1, 2)
        val m = 10.coerceIn(1, 5) + (-3).coerceAtLeast(0) + 9.coerceAtMost(4)
        val n = (0.1 + 0.2 == 0.3)
        val o = 7 / 2 + 7 % 2 + (-7) / 2 + (7.0 / 2).toInt()
        val p = Double.NaN.isNaN()
        val q = (1.0 / 0).isInfinite()
        return "" + a + b + "|" + c + d + e + "|" + f + g + "|" + h + i + j + "|" + k + l + m + "|" + n + o + p + q + "|" + 3.7.toInt() + (-3.7).toInt() + 255.toString(16) + 5.toDouble()
    }

    private fun longProbe(): String {
        val big = 3_000_000_000L
        val doubled = big * 2
        val div = big / 7
        val rem = big % 7
        val mixed = big + 1
        val asInt = (big / 1000).toInt()
        val fromInt = 41.toLong() + 1L
        val cmp = big > Int.MAX_VALUE.toLong()
        val hex = 255L.toString(16)
        val parsed = "9007199254740991".toLong() - 1
        val sum = listOf(1L, 2L, 3L).sum()
        val max = listOf(5L, 9L, 2L).max()
        val neg = -big
        val range = (1L..3L).map { it * 2 }
        return "" + doubled + "|" + div + rem + "|" + mixed + asInt + fromInt + "|" + cmp + hex + "|" + parsed + "|" + sum + max + neg + "|" + range + (big == 3000000000L) + big.toDouble() / 2
    }

    private fun validate(n: Int): String {
        require(n >= 0) { "negative: " + n }
        check(n != 13) { "unlucky" }
        val label = requireNotNull(if (n > 100) null else "n" + n) { "too big" }
        return label
    }

    private fun preconditionsProbe(): String {
        val results = mutableListOf<String>()
        for (n in listOf(5, -1, 13, 200)) {
            results.add(
                try {
                    validate(n)
                } catch (e: IllegalArgumentException) {
                    "IAE:" + e.message
                } catch (e: IllegalStateException) {
                    "ISE:" + e.message
                },
            )
        }
        val nullable: String? = null
        val checked =
            try {
                checkNotNull(nullable) { "missing" }
            } catch (e: IllegalStateException) {
                e.message
            }
        val errored =
            try {
                error("boom")
            } catch (e: IllegalStateException) {
                e.message
            }
        val parsed = "x".toIntOrNull() ?: "12".toIntOrNull() ?: 0
        val safe =
            try {
                "abc".toInt()
            } catch (e: NumberFormatException) {
                -1
            }
        val bare =
            try {
                require(false)
                "no"
            } catch (e: IllegalArgumentException) {
                e.message
            }
        return results.joinToString(";") + "|" + checked + errored + "|" + parsed + safe + "|" + bare
    }

    private class Node(val value: Int, val children: List<Node> = emptyList()) {
        fun sum(): Int = value + children.sumOf { it.sum() }

        fun depth(): Int = 1 + (children.maxOfOrNull { it.depth() } ?: 0)

        fun flatten(): List<Int> = listOf(value) + children.flatMap { it.flatten() }
    }

    private val memo = mutableMapOf<Int, Long>()

    private fun fib(n: Int): Long = if (n < 2) n.toLong() else memo.getOrPut(n) { fib(n - 1) + fib(n - 2) }

    private fun isEven(n: Int): Boolean = if (n == 0) true else isOdd(n - 1)

    private fun isOdd(n: Int): Boolean = if (n == 0) false else isEven(n - 1)

    private fun hanoi(
        n: Int,
        from: String,
        to: String,
        via: String,
        moves: MutableList<String>,
    ) {
        if (n == 0) return
        hanoi(n - 1, from, via, to, moves)
        moves.add(from + to)
        hanoi(n - 1, via, to, from, moves)
    }

    private fun recursionProbe(): String {
        val tree = Node(1, listOf(Node(2, listOf(Node(4))), Node(3)))
        val moves = mutableListOf<String>()
        hanoi(3, "A", "C", "B", moves)
        val fact = (1..10).fold(1L) { acc, i -> acc * i }
        return "" + tree.sum() + tree.depth() + tree.flatten() + "|" + fib(40) + memo.size + "|" + isEven(10) + isOdd(7) + "|" + moves.size + moves.take(3) + "|" + fact
    }

    private fun mk(
        a: Int,
        b: Int = a * 2,
    ): Int = a + b

    private fun total(
        a: Int,
        xs: List<Int> = listOf(1, 2),
    ): Int = a + xs.sum()

    private fun greet(
        name: String,
        punctuation: String = "!",
        times: Int = 2,
    ): String = (name + punctuation).repeat(times)

    private fun defaultsProbe(): String =
        "" + mk(3) + mk(3, 1) + "|" + total(0) + total(1, listOf(5)) + "|" + greet("a") + greet("b", "?") + greet("c", times = 1)

    @Test
    fun `an ArrayDeque as queue and stack - addFirst, addLast, removeFirst, removeLast, first, last, contains, iteration`() {
        assertEquals(
            dequeProbe(),
            probe(
                """
                fun probe(): String {
                    val q = ArrayDeque<Int>()
                    q.addLast(1)
                    q.addLast(2)
                    q.addFirst(0)
                    val first = q.removeFirst()
                    val last = q.removeLast()
                    q.addLast(9)
                    var walked = ""
                    for (x in q) walked += x
                    val stack = ArrayDeque<String>()
                    stack.addLast("a")
                    stack.addLast("b")
                    val top = stack.last()
                    val popped = stack.removeLast()
                    return "" + first + last + "|" + walked + q.size + q.first() + q.last() + "|" + top + popped + stack.size + stack.isEmpty() + "|" + q.contains(9) + q.indexOf(9) + q.toList()
                }
                """,
            ),
        )
    }

    @Test
    fun `StringBuilder - append, insert, deleteAt, reverse, setLength, clear, indexOf, and buildString with loops`() {
        assertEquals(
            builderProbe(),
            probe(
                """
                fun probe(): String {
                    val sb = StringBuilder()
                    sb.append("hello")
                    sb.append(' ')
                    sb.append(42)
                    sb.insert(0, ">")
                    sb.append(true)
                    val len = sb.length
                    sb.deleteAt(0)
                    sb.reverse()
                    val reversed = sb.toString()
                    sb.reverse()
                    sb.setLength(5)
                    val cut = sb.toString()
                    sb.clear()
                    sb.append("x")
                    val built =
                        buildString {
                            for (i in 1..3) {
                                append(i)
                                if (i < 3) append(",")
                            }
                            appendLine()
                            append("end")
                        }
                    return "" + len + "|" + reversed + "|" + cut + "|" + sb + sb.length + "|" + built.replace("\n", "/") + "|" + sb.indexOf("x") + StringBuilder("ab").append("c").insert(1, "-")
                }
                """,
            ),
        )
    }

    @Test
    fun `joinToString options and string utilities - prefix, postfix, limit, truncated, transform, trimMargin, lines, chunked, windowed, zip`() {
        assertEquals(
            joinProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = listOf(1, 2, 3, 4, 5)
                    val a = xs.joinToString(separator = "-", prefix = "<", postfix = ">")
                    val b = xs.joinToString(limit = 2, truncated = "…")
                    val c = xs.joinToString("") { (it * 2).toString() }
                    val margin =
                        ""${'"'}
                        |one
                        |  two
                        ""${'"'}.trimMargin()
                    val lines = margin.lines()
                    val chunks = "abcdefg".chunked(3)
                    val windows = "abcd".windowed(2)
                    val zipped = "abc".zip("xyz") { p, q -> "" + p + q }
                    val counted = "banana".count { it == 'a' }
                    val after = "key=value=x".substringAfter("=") + "," + "none".substringAfter("=", "?") + "," + "a.b".substringBeforeLast(".", "!")
                    return a + "|" + b + "|" + c + "|" + lines.size + lines[1] + "|" + chunks + windows + "|" + zipped + counted + "|" + after + "|" + "x".repeat(3) + "ab".compareTo("ab") + "abc".take(2) + "abc".drop(2) + "abc".takeLast(1)
                }
                """,
            ),
        )
    }

    @Test
    fun `operator overloads - index get and set, invoke, contains, iterator, unaryMinus, times, plus`() {
        assertEquals(
            operatorsProbe(),
            probe(
                """
                class Grid(val w: Int, val h: Int) {
                    private val cells = IntArray(w * h)
                    operator fun get(x: Int, y: Int): Int = cells[y * w + x]
                    operator fun set(x: Int, y: Int, v: Int) {
                        cells[y * w + x] = v
                    }
                    operator fun contains(v: Int): Boolean = cells.contains(v)
                    operator fun invoke(x: Int): Int = get(x, 0)
                    operator fun iterator(): Iterator<Int> = cells.toList().iterator()
                    operator fun unaryMinus(): Grid {
                        val g = Grid(w, h)
                        for (i in cells.indices) g.cells[i] = -cells[i]
                        return g
                    }
                    operator fun times(k: Int): Grid {
                        val g = Grid(w, h)
                        for (i in cells.indices) g.cells[i] = cells[i] * k
                        return g
                    }
                    operator fun plus(other: Grid): Grid {
                        val g = Grid(w, h)
                        for (i in cells.indices) g.cells[i] = cells[i] + other.cells[i]
                        return g
                    }
                    fun total(): Int = cells.sum()
                }

                fun probe(): String {
                    val g = Grid(2, 2)
                    g[0, 0] = 1
                    g[1, 1] = 4
                    g[1, 0] = 2
                    val neg = -g
                    val scaled = g * 3
                    val sum = g + scaled
                    var walked = ""
                    for (v in g) walked += v
                    return "" + g[1, 1] + g(1) + "|" + (4 in g) + (7 in g) + "|" + neg.total() + scaled.total() + sum.total() + "|" + walked + "|" + neg[1, 1] + sum[1, 0]
                }
                """,
            ),
        )
    }

    @Test
    fun `a sealed interface with data classes and a data object, an enum member function, exhaustive when`() {
        assertEquals(
            sealedInterfaceProbe(),
            probe(
                """
                sealed interface Event {
                    val priority: Int
                }

                data class Click(val x: Int, val y: Int) : Event {
                    override val priority: Int get() = 1
                }

                data class Key(val code: Char) : Event {
                    override val priority: Int = 2
                }

                data object Tick : Event {
                    override val priority: Int = 0
                }

                enum class Suit(val symbol: String) {
                    HEARTS("h"),
                    SPADES("s"),
                    ;

                    fun label(): String = name.lowercase() + symbol
                }

                fun describe(e: Event): String =
                    when (e) {
                        is Click -> "click" + e.x + e.y
                        is Key -> "key" + e.code
                        Tick -> "tick"
                    }

                fun probe(): String {
                    val events: List<Event> = listOf(Click(1, 2), Tick, Key('k'), Tick)
                    val described = events.joinToString(",") { describe(it) }
                    val prios = events.map { it.priority }
                    val ticks = events.count { it == Tick }
                    val labels = Suit.entries.joinToString(",") { it.label() }
                    val spades = Suit.valueOf("SPADES")
                    return described + "|" + prios + ticks + "|" + labels + "|" + spades.label() + "|" + (Tick.toString()) + "|" + (Click(1, 2) == Click(1, 2)) + (events[1] === Tick)
                }
                """,
            ),
        )
    }

    @Test
    fun `abstract and interface properties - abstract val, open val with super, interface val with a default getter, overrides`() {
        assertEquals(
            propertiesProbe(),
            probe(
                """
                abstract class Shape(val name: String) {
                    abstract val sides: Int
                    open val label: String get() = name + sides
                    abstract fun area(): Double
                    fun summary(): String = label + ":" + area()
                }

                interface Colored {
                    val color: String
                    val shade: String get() = color + "-light"
                }

                class Square(val side: Double) : Shape("square"), Colored {
                    override val sides: Int = 4
                    override val color: String = "red"
                    override fun area(): Double = side * side
                }

                class Tri(val base: Double, val height: Double) : Shape("tri"), Colored {
                    override val sides: Int get() = 3
                    override val label: String get() = "T" + super.label
                    override val color: String get() = "blue"
                    override val shade: String get() = "dark-" + super.shade
                    override fun area(): Double = base * height / 2
                }

                fun probe(): String {
                    val shapes: List<Shape> = listOf(Square(2.0), Tri(4.0, 3.0))
                    val summaries = shapes.joinToString(";") { it.summary() }
                    val colored: List<Colored> = listOf(Square(1.0), Tri(1.0, 1.0))
                    val shades = colored.joinToString(";") { it.shade }
                    val total = shapes.sumOf { it.sides }
                    return summaries + "|" + shades + "|" + total + "|" + shapes.maxByOrNull { it.area() }?.name
                }
                """,
            ),
        )
    }

    @Test
    fun `equals and hashCode overrides - as set elements and map keys, structural versus identity, indexOf`() {
        assertEquals(
            keysProbe(),
            probe(
                """
                class Coord(val x: Int, val y: Int) {
                    override fun equals(other: Any?): Boolean = other is Coord && other.x == x && other.y == y
                    override fun hashCode(): Int = x * 31 + y
                    override fun toString(): String = "(" + x + "," + y + ")"
                }

                fun probe(): String {
                    val a = Coord(1, 2)
                    val b = Coord(1, 2)
                    val c = Coord(2, 1)
                    val set = mutableSetOf(a, b, c)
                    val map = mutableMapOf(a to "first")
                    map[b] = "second"
                    map[c] = "third"
                    val visited = mutableSetOf<Coord>()
                    val path = listOf(Coord(0, 0), Coord(0, 1), Coord(0, 0))
                    var repeats = 0
                    for (p in path) if (!visited.add(p)) repeats += 1
                    return "" + (a == b) + (a === b) + (a != c) + "|" + set.size + map.size + map[Coord(1, 2)] + "|" + set.contains(Coord(2, 1)) + "|" + repeats + visited.size + "|" + listOf(a, c).indexOf(Coord(2, 1)) + a.hashCode() + "|" + set.sortedBy { it.x }
                }
                """,
            ),
        )
    }

    @Test
    fun `destructuring - componentN on a plain class, pairs in lambdas and loops, map entries, underscores, an infix returning a pair`() {
        assertEquals(
            destructuringProbe(),
            probe(
                """
                class Span(val start: Int, val end: Int) {
                    operator fun component1(): Int = start
                    operator fun component2(): Int = end
                }

                infix fun Int.divmod(d: Int): Pair<Int, Int> = Pair(this / d, this % d)

                fun probe(): String {
                    val (s, e) = Span(3, 9)
                    val pairs = listOf("a" to 1, "b" to 2)
                    val joined = pairs.joinToString(",") { (k, v) -> k + v }
                    val m = mapOf("x" to 10, "y" to 20)
                    var walked = ""
                    for ((k, v) in m) walked += k + v
                    val (first, _, third) = Triple(1, 2, 3)
                    val swapped = pairs.map { (k, v) -> v to k }
                    val (q, r) = 17 divmod 5
                    var nested = ""
                    for ((i, p) in pairs.withIndex()) nested += "" + i + p.first
                    val lambda = { (a, b): Pair<Int, Int> -> a * b }
                    return "" + s + e + "|" + joined + "|" + walked + "|" + first + third + "|" + swapped + "|" + q + r + "|" + nested + "|" + lambda(3 to 4) + m.entries.joinToString("") { (k, v) -> k + (v / 10) }
                }
                """,
            ),
        )
    }

    @Test
    fun `scope-function chains - let, takeIf, takeUnless, apply, also, run, with, elvis with return, not-null assertion`() {
        assertEquals(
            scopeProbe(),
            probe(
                """
                fun probe(): String {
                    val text: String? = "value"
                    val none: String? = null
                    val a = text?.let { it.uppercase() } ?: "-"
                    val b = none?.let { it.uppercase() } ?: "-"
                    val c = text?.takeIf { it.length > 3 }?.length ?: 0
                    val d = text?.takeUnless { it.startsWith("v") } ?: "skip"
                    val list = mutableListOf<Int>().apply { add(1); add(2) }.also { it.add(3) }
                    val e = list.run { size * 10 + first() }
                    val f = with(StringBuilder()) { append("w"); append(list.size); toString() }
                    val g = none.let { it ?: "n" }.also { }
                    val h = text!!.length
                    val i = (text ?: return "early").length
                    return a + b + "|" + c + d + "|" + list + e + "|" + f + g + h + i + "|" + text.let { s -> s.length }.takeIf { it > 3 }
                }
                """,
            ),
        )
    }

    @Test
    fun `loops - repeat, do-while, while with break, a labelled break out of a when, downTo with step, continue in an endless loop`() {
        assertEquals(
            loopsProbe(),
            probe(
                """
                fun probe(): String {
                    var acc = ""
                    repeat(3) { acc += it }
                    var n = 0
                    do {
                        n += 2
                    } while (n < 7)
                    var i = 10
                    var steps = 0
                    while (i > 0) {
                        i -= 3
                        steps += 1
                        if (steps > 5) break
                    }
                    var found = -1
                    search@ for (row in 0 until 3) {
                        for (col in 0 until 3) {
                            when {
                                row * col == 2 -> {
                                    found = row * 10 + col
                                    break@search
                                }
                                col > row -> continue@search
                            }
                        }
                    }
                    var collected = ""
                    for (k in 5 downTo 1 step 2) collected += k
                    val evens = (1..10).filter { it % 2 == 0 }.map { it * it }
                    var idx = 0
                    val squares = mutableListOf<Int>()
                    while (true) {
                        idx += 1
                        if (idx % 2 == 1) continue
                        if (idx > 6) break
                        squares.add(idx * idx)
                    }
                    return acc + "|" + n + steps + i + "|" + found + "|" + collected + "|" + evens + squares
                }
                """,
            ),
        )
    }

    @Test
    fun `generics - an out producer, an in consumer, a generic class with a generic member, a where clause`() {
        assertEquals(
            varianceProbe(),
            probe(
                """
                interface Source<out T> {
                    fun next(): T
                }

                interface Sink<in T> {
                    fun put(item: T)
                }

                class Counter(private var n: Int) : Source<Int> {
                    override fun next(): Int {
                        n += 1
                        return n
                    }
                }

                class Collector<T> : Sink<T> {
                    val seen = mutableListOf<String>()
                    override fun put(item: T) {
                        seen.add(item.toString())
                    }
                }

                class Bag<T> {
                    private val items = mutableListOf<T>()
                    fun add(item: T): Bag<T> {
                        items.add(item)
                        return this
                    }
                    fun get(i: Int): T = items[i]
                    fun size(): Int = items.size
                    fun <R> mapAll(f: (T) -> R): List<R> = items.map(f)
                }

                fun <T> drain(source: Source<T>, sink: Sink<T>, count: Int) {
                    repeat(count) { sink.put(source.next()) }
                }

                fun <T> pairUp(a: T, b: T): List<T> where T : Comparable<T>, T : Any = if (a <= b) listOf(a, b) else listOf(b, a)

                fun probe(): String {
                    val src: Source<Int> = Counter(0)
                    val collector = Collector<Int>()
                    drain(Counter(10), collector, 3)
                    val bag = Bag<String>().add("x").add("yy")
                    val lengths = bag.mapAll { it.length }
                    val strings = Collector<String>()
                    strings.put("s")
                    return "" + src.next() + "|" + collector.seen + "|" + bag.size() + bag.get(1) + lengths + "|" + pairUp(3, 1) + pairUp("b", "a") + "|" + collector.seen.size + strings.seen
                }
                """,
            ),
        )
    }

    @Test
    fun `higher-order functions - member and bound references, composition, a default lambda parameter, a receiver lambda, a map of functions`() {
        assertEquals(
            higherOrderProbe(),
            probe(
                """
                import kotlin.math.abs

                class Point(val x: Int, val y: Int) {
                    fun dist(): Int = abs(x) + abs(y)
                    override fun toString(): String = "P" + x + y
                }

                fun compose(f: (Int) -> Int, g: (Int) -> Int): (Int) -> Int = { g(f(it)) }

                fun applyTwice(x: Int, f: (Int) -> Int = { it + 1 }): Int = f(f(x))

                fun StringBuilder.tag(s: String): StringBuilder = append("<").append(s).append(">")

                fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

                fun probe(): String {
                    val points = listOf(1 to 2, 3 to 4).map { (x, y) -> Point(x, y) }
                    val dists = points.map(Point::dist)
                    val p = Point(-1, 5)
                    val bound = p::dist
                    val inc: (Int) -> Int = Int::inc
                    val add = { a: Int, b: Int -> a + b }
                    val add5 = { x: Int -> add(x, 5) }
                    val chain = compose(add5, inc)
                    val built = build { tag("a"); tag("b") }
                    val fns = mapOf("double" to { x: Int -> x * 2 }, "neg" to { x: Int -> -x })
                    val applied = fns.entries.sortedBy { it.key }.joinToString(",") { it.key + it.value(3) }
                    val strings = listOf("aa", "b").map(String::length)
                    return "" + points + dists + "|" + bound() + inc(1) + chain(1) + "|" + applyTwice(1) + applyTwice(1) { it * 3 } + "|" + built + "|" + applied + strings + "|" + listOf(3, 1, 2).sortedWith(Comparator { a, b -> b - a })
                }
                """,
            ),
        )
    }

    @Test
    fun `kotlin math - pow, sqrt, floor, ceil, truncate, roundToInt, roundToLong, abs, sign, hypot, PI, minOf, coerce, NaN and infinity`() {
        assertEquals(
            mathProbe(),
            probe(
                """
                import kotlin.math.PI
                import kotlin.math.abs
                import kotlin.math.ceil
                import kotlin.math.floor
                import kotlin.math.hypot
                import kotlin.math.pow
                import kotlin.math.roundToInt
                import kotlin.math.roundToLong
                import kotlin.math.sign
                import kotlin.math.sqrt
                import kotlin.math.truncate

                fun probe(): String {
                    val a = 2.0.pow(10).toInt()
                    val b = sqrt(144.0).toInt()
                    val c = floor(-1.5).toInt()
                    val d = ceil(-1.5).toInt()
                    val e = truncate(-1.7).toInt()
                    val f = 2.5.roundToInt() + 3.5.roundToInt() + (-2.5).roundToInt()
                    val g = 7.7.roundToLong()
                    val h = abs(-3) + abs(-2.5).toInt()
                    val i = sign(-4.0).toInt() + sign(0.0).toInt() + sign(9.0).toInt()
                    val j = hypot(3.0, 4.0).toInt()
                    val k = (PI * 100).toInt()
                    val l = minOf(3, 1, 2) + maxOf(3, 1, 2)
                    val m = 10.coerceIn(1, 5) + (-3).coerceAtLeast(0) + 9.coerceAtMost(4)
                    val n = (0.1 + 0.2 == 0.3)
                    val o = 7 / 2 + 7 % 2 + (-7) / 2 + (7.0 / 2).toInt()
                    val p = Double.NaN.isNaN()
                    val q = (1.0 / 0).isInfinite()
                    return "" + a + b + "|" + c + d + e + "|" + f + g + "|" + h + i + j + "|" + k + l + m + "|" + n + o + p + q + "|" + 3.7.toInt() + (-3.7).toInt() + 255.toString(16) + 5.toDouble()
                }
                """,
            ),
        )
    }

    @Test
    fun `Long arithmetic and conversions - literals past Int, division and remainder, toInt, toLong, comparisons, radix, parsing, sum and max`() {
        assertEquals(
            longProbe(),
            probe(
                """
                fun probe(): String {
                    val big = 3_000_000_000L
                    val doubled = big * 2
                    val div = big / 7
                    val rem = big % 7
                    val mixed = big + 1
                    val asInt = (big / 1000).toInt()
                    val fromInt = 41.toLong() + 1L
                    val cmp = big > Int.MAX_VALUE.toLong()
                    val hex = 255L.toString(16)
                    val parsed = "9007199254740991".toLong() - 1
                    val sum = listOf(1L, 2L, 3L).sum()
                    val max = listOf(5L, 9L, 2L).max()
                    val neg = -big
                    val range = (1L..3L).map { it * 2 }
                    return "" + doubled + "|" + div + rem + "|" + mixed + asInt + fromInt + "|" + cmp + hex + "|" + parsed + "|" + sum + max + neg + "|" + range + (big == 3000000000L) + big.toDouble() / 2
                }
                """,
            ),
        )
    }

    @Test
    fun `preconditions - require, check, requireNotNull, checkNotNull, error, their messages, toIntOrNull chains, NumberFormatException`() {
        assertEquals(
            preconditionsProbe(),
            probe(
                """
                fun validate(n: Int): String {
                    require(n >= 0) { "negative: " + n }
                    check(n != 13) { "unlucky" }
                    val label = requireNotNull(if (n > 100) null else "n" + n) { "too big" }
                    return label
                }

                fun probe(): String {
                    val results = mutableListOf<String>()
                    for (n in listOf(5, -1, 13, 200)) {
                        results.add(
                            try {
                                validate(n)
                            } catch (e: IllegalArgumentException) {
                                "IAE:" + e.message
                            } catch (e: IllegalStateException) {
                                "ISE:" + e.message
                            },
                        )
                    }
                    val nullable: String? = null
                    val checked =
                        try {
                            checkNotNull(nullable) { "missing" }
                        } catch (e: IllegalStateException) {
                            e.message
                        }
                    val errored =
                        try {
                            error("boom")
                        } catch (e: IllegalStateException) {
                            e.message
                        }
                    val parsed = "x".toIntOrNull() ?: "12".toIntOrNull() ?: 0
                    val safe =
                        try {
                            "abc".toInt()
                        } catch (e: NumberFormatException) {
                            -1
                        }
                    val bare =
                        try {
                            require(false)
                            "no"
                        } catch (e: IllegalArgumentException) {
                            e.message
                        }
                    return results.joinToString(";") + "|" + checked + errored + "|" + parsed + safe + "|" + bare
                }
                """,
            ),
        )
    }

    @Test
    fun `recursion - a recursive tree class, memoized fibonacci through getOrPut, mutual recursion, towers of hanoi, a fold`() {
        assertEquals(
            recursionProbe(),
            probe(
                """
                class Node(val value: Int, val children: List<Node> = emptyList()) {
                    fun sum(): Int = value + children.sumOf { it.sum() }
                    fun depth(): Int = 1 + (children.maxOfOrNull { it.depth() } ?: 0)
                    fun flatten(): List<Int> = listOf(value) + children.flatMap { it.flatten() }
                }

                val memo = mutableMapOf<Int, Long>()

                fun fib(n: Int): Long = if (n < 2) n.toLong() else memo.getOrPut(n) { fib(n - 1) + fib(n - 2) }

                fun isEven(n: Int): Boolean = if (n == 0) true else isOdd(n - 1)

                fun isOdd(n: Int): Boolean = if (n == 0) false else isEven(n - 1)

                fun hanoi(n: Int, from: String, to: String, via: String, moves: MutableList<String>) {
                    if (n == 0) return
                    hanoi(n - 1, from, via, to, moves)
                    moves.add(from + to)
                    hanoi(n - 1, via, to, from, moves)
                }

                fun probe(): String {
                    val tree = Node(1, listOf(Node(2, listOf(Node(4))), Node(3)))
                    val moves = mutableListOf<String>()
                    hanoi(3, "A", "C", "B", moves)
                    val fact = (1..10).fold(1L) { acc, i -> acc * i }
                    return "" + tree.sum() + tree.depth() + tree.flatten() + "|" + fib(40) + memo.size + "|" + isEven(10) + isOdd(7) + "|" + moves.size + moves.take(3) + "|" + fact
                }
                """,
            ),
        )
    }

    @Test
    fun `parameter defaults - one reading another parameter, a list, literals skipped by a named argument`() {
        assertEquals(
            defaultsProbe(),
            probe(
                """
                fun mk(a: Int, b: Int = a * 2): Int = a + b

                fun total(a: Int, xs: List<Int> = listOf(1, 2)): Int = a + xs.sum()

                fun greet(name: String, punctuation: String = "!", times: Int = 2): String = (name + punctuation).repeat(times)

                fun probe(): String =
                    "" + mk(3) + mk(3, 1) + "|" + total(0) + total(1, listOf(5)) + "|" + greet("a") + greet("b", "?") + greet("c", times = 1)
                """,
            ),
        )
    }

    @Test
    fun `an enum overriding an interface's member is refused, as documented - an interface call cannot reach a wire value's member`() {
        // docs/known-limitations.md, "An enum's member function reached through an interface".
        val answer =
            probe(
                """
                interface Labelled {
                    fun label(): String
                }

                enum class Suit(val symbol: String) : Labelled {
                    HEARTS("h"),
                    SPADES("s"),
                    ;

                    override fun label(): String = name.lowercase() + symbol
                }

                fun probe(): String {
                    val labelled: Labelled = Suit.SPADES
                    return labelled.label()
                }
                """,
            )
        assertTrue(answer.contains("enum 'Suit' declares member function 'label()'"), answer)
        assertTrue(answer.contains("cannot be lowered to a function taking the entry"), answer)
    }

    @Test
    fun `declaration-site variance - a producer read as a wider type, a consumer given a narrower one`() {
        // A C++ template is invariant, so this shape is lua's and JS's alone (docs/known-limitations.md).
        assertEquals(
            "1|[11, 12, 13, s]",
            probe(
                """
                interface Source<out T> {
                    fun next(): T
                }

                interface Sink<in T> {
                    fun put(item: T)
                }

                class Counter(private var n: Int) : Source<Int> {
                    override fun next(): Int {
                        n += 1
                        return n
                    }
                }

                class Collector : Sink<Any> {
                    val seen = mutableListOf<String>()
                    override fun put(item: Any) {
                        seen.add(item.toString())
                    }
                }

                fun <T> drain(source: Source<T>, sink: Sink<T>, count: Int) {
                    repeat(count) { sink.put(source.next()) }
                }

                fun probe(): String {
                    val src: Source<Number> = Counter(0)
                    val collector = Collector()
                    drain(Counter(10), collector, 3)
                    val anySink: Sink<String> = collector
                    anySink.put("s")
                    return "" + src.next() + "|" + collector.seen
                }
                """,
            ),
        )
    }
}
