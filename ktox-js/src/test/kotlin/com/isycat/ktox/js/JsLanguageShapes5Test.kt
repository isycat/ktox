package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The js face of CppLanguageShapes5Test: a fifth set of everyday Kotlin shapes (sealed classes, labelled loops, extensions, grouping, custom exceptions, hierarchies, generics, builders, conversions, mutation, operators, objects, when over Any, arithmetic, defaults, sequences), EXECUTED on V8. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class JsLanguageShapes5Test {
    private val tempDir: File = Files.createTempDirectory("ktox-js-language-shapes-5").toFile()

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

    private sealed class Shape {
        data class Circle(val r: Double) : Shape()

        data class Rect(val w: Double, val h: Double) : Shape()

        object Empty : Shape()
    }

    private fun area(s: Shape): Double =
        when (s) {
            is Shape.Circle -> 3.0 * s.r * s.r
            is Shape.Rect -> s.w * s.h
            Shape.Empty -> 0.0
        }

    private fun describe(s: Shape): String =
        when (s) {
            is Shape.Circle -> "circle " + s.r
            is Shape.Rect -> "rect " + s.w + "x" + s.h
            Shape.Empty -> "empty"
        }

    private fun sealedProbe(): String {
        val shapes = listOf(Shape.Circle(1.0), Shape.Rect(2.0, 3.0), Shape.Empty)
        return shapes.joinToString("|") { describe(it) + "=" + area(it) } + "|" + shapes.sumOf { area(it) } + "|" + (Shape.Circle(1.0) == Shape.Circle(1.0))
    }

    private fun loopsProbe(): String {
        var found = ""
        outer@ for (i in 1..5) {
            for (j in 1..5) {
                if (i * j == 12) {
                    found = "" + i + "x" + j
                    break@outer
                }
                if (j > i) continue@outer
            }
        }
        var count = 0
        loop@ while (true) {
            count++
            if (count >= 3) break@loop
        }
        val down = (10 downTo 1 step 3).joinToString(",")
        val until = (0 until 4).map { it * it }.joinToString(",")
        return found + "|" + count + "|" + down + "|" + until + "|" + (7 in 1..10) + (11 in 1..10) + "|" + 15.coerceIn(0, 10) + "," + (-3).coerceAtLeast(0) + "," + 3.coerceAtMost(2)
    }

    private class Point(val x: Int, val y: Int)

    private fun Point.manhattan(): Int = abs(x) + abs(y)

    private val Point.quadrant: Int
        get() = if (x >= 0) (if (y >= 0) 1 else 4) else (if (y >= 0) 2 else 3)

    private fun String?.orDash(): String = this ?: "-"

    private fun <T> List<T>.second(): T = this[1]

    private fun List<Int>.total(): Int = sum()

    private fun Int.times2(): Int = this * 2

    private fun extensionsProbe(): String {
        val p = Point(-3, 4)
        val none: String? = null
        return "" + p.manhattan() + "|" + p.quadrant + "|" + none.orDash() + "," + "x".orDash() + "|" + listOf("a", "b", "c").second() + "|" + listOf(1, 2, 3).total() + "|" + 21.times2()
    }

    private fun groupingProbe(): String {
        val words = listOf("apple", "avocado", "banana", "blueberry", "cherry")
        val byFirst = words.groupBy { it[0] }
        val lengths = words.associateBy({ it }, { it.length })
        val (long, short) = words.partition { it.length > 5 }
        val windows = listOf(1, 2, 3, 4, 5).windowed(2).map { it.sum() }
        val chunks = listOf(1, 2, 3, 4, 5).chunked(2).map { it.joinToString("+") }
        val flat = listOf(listOf(1, 2), listOf(3), emptyList()).flatten()
        val pairs = listOf("a" to 1, "b" to 2)
        val (names, nums) = pairs.unzip()
        val assoc = words.associateWith { it.length }.filterValues { it == 6 }.keys.joinToString(",")
        return byFirst.map { (k, v) -> "" + k + "=" + v.size }.joinToString(",") + "|" + lengths["banana"] + "|" + long.size + ":" + short.size + "|" + windows.joinToString(",") + "|" + chunks.joinToString(";") + "|" + flat.joinToString(",") + "|" + names.joinToString("") + nums.sum() + "|" + assoc
    }

    private class ValidationException(message: String, val code: Int) : Exception(message)

    private fun validate(n: Int): Int {
        require(n >= 0) { "negative: " + n }
        if (n > 100) throw ValidationException("too big", 42)
        return n
    }

    private fun attempt(n: Int): String {
        var log = ""
        try {
            log += validate(n)
        } catch (e: ValidationException) {
            log += "v" + e.code + ":" + e.message
        } catch (e: IllegalArgumentException) {
            log += "i:" + e.message
        } finally {
            log += "."
        }
        return log
    }

    private fun exceptionsProbe(): String {
        val r1 = runCatching { validate(5) }.getOrDefault(-1)
        val r2 = runCatching { validate(500) }.getOrNull()
        val r3 = runCatching { validate(-1) }.exceptionOrNull()?.message
        val r4 = runCatching { validate(7) }.map { it * 2 }.getOrThrow()
        return attempt(3) + "|" + attempt(200) + "|" + attempt(-2) + "|" + r1 + "," + r2 + "," + r3 + "," + r4
    }

    private interface Named {
        val name: String

        fun greet(): String = "hi " + name
    }

    private abstract class Animal(override val name: String, protected val legs: Int) : Named {
        abstract fun sound(): String

        open fun describe(): String = name + " says " + sound() + " on " + legs + " legs"
    }

    private class Dog(name: String) : Animal(name, 4) {
        override fun sound() = "woof"

        override fun describe(): String = super.describe() + "!"
    }

    private class Bird : Animal("tweety", 2) {
        override fun sound() = "tweet"

        override fun greet(): String = super.greet().uppercase()
    }

    private fun hierarchyProbe(): String {
        val zoo: List<Animal> = listOf(Dog("rex"), Bird())
        return zoo.joinToString("|") { it.describe() } + "|" + zoo.joinToString("|") { it.greet() } + "|" + zoo.map { it.name.length }.sum()
    }

    private class Stack<T> {
        private val items = mutableListOf<T>()

        fun push(v: T) {
            items.add(v)
        }

        fun pop(): T = items.removeAt(items.size - 1)

        fun peek(): T? = items.lastOrNull()

        val size: Int get() = items.size

        fun isEmpty() = items.isEmpty()
    }

    private class Box<T>(val value: T) {
        fun <R> map(f: (T) -> R): Box<R> = Box(f(value))

        override fun toString(): String = "Box(" + value + ")"
    }

    private fun <T : Comparable<T>> maxOf3(a: T, b: T, c: T): T = if (a >= b && a >= c) a else if (b >= c) b else c

    private fun genericsProbe(): String {
        val s = Stack<String>()
        s.push("a")
        s.push("b")
        s.push("c")
        val popped = s.pop()
        val b = Box(21).map { it * 2 }.map { "n" + it }
        return popped + s.peek() + s.size + s.isEmpty() + "|" + b + "|" + maxOf3(3, 9, 5) + maxOf3("pear", "apple", "fig") + "|" + Box(1.5).value
    }

    private class Html {
        private val parts = mutableListOf<String>()

        fun tag(name: String, body: String) {
            parts.add("<" + name + ">" + body + "</" + name + ">")
        }

        fun render() = parts.joinToString("")
    }

    private fun html(block: Html.() -> Unit): String {
        val h = Html()
        h.block()
        return h.render()
    }

    private fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

    private fun buildersProbe(): String {
        val page = html {
            tag("h1", "title")
            tag("p", "body")
        }
        val s = build {
            append("a")
            append(1)
            append(true)
        }
        val chained = listOf(3, 1, 2).also { }.let { it.sorted() }.run { joinToString("-") }
        val w = with(StringBuilder()) {
            append("x")
            append("y")
            length
        }
        val adder: (Int) -> (Int) -> Int = { a -> { b -> a + b } }
        val add5 = adder(5)
        val compose: ((Int) -> Int, (Int) -> Int) -> (Int) -> Int = { f, g -> { x -> g(f(x)) } }
        val inc = { x: Int -> x + 1 }
        val dbl = { x: Int -> x * 2 }
        return page + "|" + s + "|" + chained + "|" + w + "|" + add5(3) + "|" + compose(inc, dbl)(4) + "|" + generateSequence(1) { it * 3 }.takeWhile { it < 100 }.toList().joinToString(",")
    }

    private fun conversionsProbe(): String {
        val a = "42".toInt() + "8".toInt()
        val b = "x1".toIntOrNull() ?: -1
        val c = "3.5".toDouble() * 2
        val d = "2.5x".toDoubleOrNull()
        val e = 255.toString(16) + "," + 255.toString(2)
        val f = '7'.digitToInt() + 1
        val g = "a1 b".filter { it.isLetterOrDigit() } + "|" + 'q'.isLetter() + '9'.isDigit() + ' '.isWhitespace()
        val h = "7".padStart(3, '0') + "ab".repeat(2) + "x".padEnd(3, '.') + "|"
        val i = "key=value=x".substringAfter("=") + "," + "key=value=x".substringBefore("=") + "," + "a.b.c".substringAfterLast(".") + "," + "a.b.c".substringBeforeLast(".")
        val j = "a,b,c,d".split(",", limit = 2).joinToString("|") + "," + "one\ntwo".lines().size + "," + "abc".reversed() + "," + "prefix-x".commonPrefixWith("prefix-y")
        return "" + a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g + "|" + h + i + "|" + j
    }

    private fun mutationProbe(): String {
        val xs = mutableListOf(5, 3, 8, 1)
        xs.add(7)
        xs.remove(3)
        xs.removeAt(0)
        xs[0] = 9
        xs.addAll(listOf(2, 2))
        val a = xs.joinToString(",")
        xs.sort()
        val b = xs.joinToString(",")
        xs.sortDescending()
        val c = xs.joinToString(",")
        xs.reverse()
        xs.removeAll { it == 2 }
        val d = xs.joinToString(",") + ":" + xs.indexOf(9) + ":" + xs.lastIndexOf(7)
        val ws = mutableListOf("pear", "fig", "apple")
        ws.sortBy { it.length }
        val e = ws.joinToString(",")
        ws.retainAll { it.length > 3 }
        val f = ws.joinToString(",")
        val m = mutableMapOf("a" to 1)
        m.getOrPut("b") { 2 }
        m.getOrPut("a") { 99 }
        m.putIfAbsent("c", 3)
        m.remove("a")
        m["d"] = m.getOrDefault("zz", 10) + 1
        val g = m.entries.joinToString(",") { it.key + "=" + it.value }
        val set = mutableSetOf(1, 2, 3)
        set.add(2)
        set.remove(1)
        set.addAll(listOf(3, 4))
        val h = set.joinToString(",") + ":" + set.size + ":" + set.contains(4)
        val keep = mutableSetOf(1, 2, 3, 4)
        keep.retainAll(setOf(2, 4, 6))
        val i = keep.joinToString(",")
        return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g + "|" + h + "|" + i
    }

    private data class Vec(val x: Int, val y: Int) : Comparable<Vec> {
        operator fun plus(o: Vec) = Vec(x + o.x, y + o.y)

        operator fun minus(o: Vec) = Vec(x - o.x, y - o.y)

        operator fun times(k: Int) = Vec(x * k, y * k)

        operator fun unaryMinus() = Vec(-x, -y)

        operator fun inc() = Vec(x + 1, y + 1)

        override fun compareTo(other: Vec): Int = (x * x + y * y).compareTo(other.x * other.x + other.y * other.y)

        operator fun invoke(scale: Int): String = "" + (x * scale) + "/" + (y * scale)

        operator fun component3(): Int = x + y
    }

    private class Bag {
        val items = mutableListOf<String>()

        operator fun plusAssign(s: String) {
            items.add(s)
        }

        operator fun contains(s: String) = s in items

        operator fun get(i: Int) = items[i]
    }

    private fun operatorsProbe(): String {
        var v = Vec(1, 2)
        v++
        val w = -(v + Vec(1, 1)) * 2
        val (a, b, c) = Vec(3, 4)
        val bag = Bag()
        bag += "x"
        bag += "y"
        return "" + v + "|" + w + "|" + (Vec(1, 1) < Vec(2, 2)) + (Vec(3, 0) >= Vec(0, 3)) + "|" + Vec(2, 3)(10) + "|" + a + b + c + "|" + ("y" in bag) + ("z" !in bag) + bag[1] + "|" + listOf(Vec(3, 3), Vec(1, 0), Vec(2, 2)).sorted().first() + "|" + (v - Vec(2, 3) == Vec(0, 0))
    }

    private object Counter {
        var count = 0

        fun next(): Int {
            count += 1
            return count
        }
    }

    private class Config private constructor(val level: Int) {
        companion object {
            const val MAX = 3
            val DEFAULT = Config(1)

            fun of(level: Int): Config = if (level > MAX) DEFAULT else Config(level)
        }
    }

    private val greeting = "hello"
    private val computed = greeting.length * 2
    private var mutable = 0

    private fun bump(): Int {
        mutable += 5
        return mutable
    }

    private enum class Color(val hex: String) {
        RED("ff0000"),
        GREEN("00ff00"),
        ;

        companion object {
            fun byHex(h: String): Color? = entries.firstOrNull { it.hex == h }
        }
    }

    private fun objectsProbe(): String {
        Counter.next()
        Counter.next()
        return "" + Counter.next() + "|" + Config.of(9).level + Config.of(2).level + Config.MAX + "|" + computed + "|" + bump() + bump() + "|" + Color.byHex("00ff00") + "," + Color.byHex("x") + "|" + Color.entries.size + Color.valueOf("RED").ordinal + Color.GREEN.name
    }

    private fun classify(x: Any?): String =
        when (x) {
            null -> "null"
            is String -> if (x.isEmpty()) "empty" else "s:" + x.length
            is Int -> if (x < 0) "neg" else "int"
            is List<*> -> "list" + x.size
            is Boolean -> if (x) "yes" else "no"
            else -> "other"
        }

    private fun grade(score: Int): String =
        when {
            score >= 90 -> "A"
            score >= 80 -> "B"
            score in 50..79 -> "C"
            else -> "F"
        }

    private fun whenProbe(): String {
        val vowels = setOf('a', 'e', 'i')
        val v = "banana".count { it in vowels }
        val items = listOf(null, "", "abc", -4, 7, listOf(1, 2), true, 2.5)
        val w =
            when (val n = items.size) {
                8 -> "eight" + n
                else -> "n"
            }
        return items.joinToString(",") { classify(it) } + "|" + grade(95) + grade(85) + grade(60) + grade(10) + "|" + v + "|" + w + "|" + ("x" in listOf("x", "y")) + (3 in mapOf(3 to "a").keys)
    }

    private fun numericProbe(): String {
        val a = "" + (-7) / 2 + "," + (-7) % 2 + "," + 7 % -2 + "," + (-7).floorDiv(2) + "," + (-7).mod(2)
        val big = 3_000_000_000L + 1L
        val b = "" + big + "," + (big / 7) + "," + (Int.MAX_VALUE + 1) + "," + (Int.MAX_VALUE.toLong() + 1)
        val c = "" + (5 shl 2) + "," + (-16 shr 2) + "," + (-16 ushr 28) + "," + (6 and 3) + "," + (6 or 3) + "," + (6 xor 3) + "," + 5.inv()
        val d = "" + ('a' + 2) + "," + ('z' - 'a') + "," + ('c' - 1) + "," + 'A'.code + "," + 98.toChar()
        val e = "" + abs(-2.5) + "," + max(3, 9) + "," + min(2.0, 1.5) + "," + 2.0.pow(10).toInt() + "," + sqrt(2.0).roundToInt() + "," + 2.5.roundToInt() + "," + (-2.5).roundToInt() + "," + 7.0 / 2 + "," + 7 / 2 + "," + (7 / 2).toDouble()
        val f = "" + 1e3 + "," + 1.0e-5 + "," + 123456789.0 + "," + 0.1 + 0.2 + "," + (0.1 + 0.2) + "," + 100.0.toInt() + "," + 3.99.toInt() + "," + (-3.99).toInt()
        return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f
    }

    @JvmInline
    private value class Meters(val v: Double) {
        operator fun plus(o: Meters) = Meters(v + o.v)

        fun show() = "" + v + "m"
    }

    private data class User(val name: String, val age: Int = 18, val tags: List<String> = emptyList())

    private fun sumAll(vararg xs: Int, scale: Int = 1): Int = xs.sum() * scale

    private fun label(first: String, second: String = "b", third: String = "c") = first + second + third

    private fun defaultsProbe(): String {
        val u = User("ann")
        val older = u.copy(age = 30)
        val tagged = older.copy(tags = listOf("x"))
        val arr = intArrayOf(1, 2, 3)
        val d = Meters(1.5) + Meters(2.0)
        return u.toString() + "|" + older.age + tagged.tags.size + (u == User("ann", 18)) + "|" + sumAll(1, 2, 3) + sumAll(*arr, scale = 2) + sumAll() + "|" + label("a") + label("a", third = "z") + label(second = "q", first = "p") + "|" + d.show() + "," + d.v
    }

    private fun sequencesProbe(): String {
        var log = ""
        val r = listOf(1, 2, 3, 4).asSequence().map { log += "m" + it; it * 10 }.filter { log += "f" + it; it > 10 }.first()
        val eager = listOf(1, 2, 3).map { it + 1 }.filter { it % 2 == 0 }
        val dist = listOf("aa", "b", "cc", "ddd").distinctBy { it.length }
        val diffs = listOf(1, 4, 9, 16).zipWithNext { a, b -> b - a }
        val counts = "mississippi".fold(mutableMapOf<Char, Int>()) { acc, c -> acc[c] = (acc[c] ?: 0) + 1; acc }
        val top = counts.entries.maxByOrNull { it.value }
        val ordered = listOf("bb", "a", "ccc", "dd").sortedWith(compareBy<String> { it.length }.thenByDescending { it })
        val idx = listOf(5, 6, 7).indexOfFirst { it > 5 } + listOf(5, 6, 7).indexOfLast { it < 7 }
        val any = listOf(1, 2).any { it > 1 } && listOf(1, 2).all { it > 0 } && listOf<Int>().none()
        return "" + r + ":" + log + "|" + eager + "|" + dist + "|" + diffs + "|" + top?.key + top?.value + "|" + ordered + "|" + idx + "|" + any
    }

    @Test
    fun `sealed classes with data and object subclasses under an exhaustive when`() {
        assertEquals(
            sealedProbe(),
            probe(
                """
                sealed class Shape {
                    data class Circle(val r: Double) : Shape()

                    data class Rect(val w: Double, val h: Double) : Shape()

                    object Empty : Shape()
                }

                fun area(s: Shape): Double =
                    when (s) {
                        is Shape.Circle -> 3.0 * s.r * s.r
                        is Shape.Rect -> s.w * s.h
                        Shape.Empty -> 0.0
                    }

                fun describe(s: Shape): String =
                    when (s) {
                        is Shape.Circle -> "circle " + s.r
                        is Shape.Rect -> "rect " + s.w + "x" + s.h
                        Shape.Empty -> "empty"
                    }

                fun probe(): String {
                    val shapes = listOf(Shape.Circle(1.0), Shape.Rect(2.0, 3.0), Shape.Empty)
                    return shapes.joinToString("|") { describe(it) + "=" + area(it) } + "|" + shapes.sumOf { area(it) } + "|" + (Shape.Circle(1.0) == Shape.Circle(1.0))
                }
                """,
            ),
        )
    }

    @Test
    fun `labelled breaks and continues, progressions and coercions`() {
        assertEquals(
            loopsProbe(),
            probe(
                """
                fun probe(): String {
                    var found = ""
                    outer@ for (i in 1..5) {
                        for (j in 1..5) {
                            if (i * j == 12) {
                                found = "" + i + "x" + j
                                break@outer
                            }
                            if (j > i) continue@outer
                        }
                    }
                    var count = 0
                    loop@ while (true) {
                        count++
                        if (count >= 3) break@loop
                    }
                    val down = (10 downTo 1 step 3).joinToString(",")
                    val until = (0 until 4).map { it * it }.joinToString(",")
                    return found + "|" + count + "|" + down + "|" + until + "|" + (7 in 1..10) + (11 in 1..10) + "|" + 15.coerceIn(0, 10) + "," + (-3).coerceAtLeast(0) + "," + 3.coerceAtMost(2)
                }
                """,
            ),
        )
    }

    @Test
    fun `extension functions and properties, on a class, a nullable String, a generic list and an Int`() {
        assertEquals(
            extensionsProbe(),
            probe(
                """
                import kotlin.math.abs

                class Point(val x: Int, val y: Int)

                fun Point.manhattan(): Int = abs(x) + abs(y)

                val Point.quadrant: Int
                    get() = if (x >= 0) (if (y >= 0) 1 else 4) else (if (y >= 0) 2 else 3)

                fun String?.orDash(): String = this ?: "-"

                fun <T> List<T>.second(): T = this[1]

                fun List<Int>.total(): Int = sum()

                fun Int.times2(): Int = this * 2

                fun probe(): String {
                    val p = Point(-3, 4)
                    val none: String? = null
                    return "" + p.manhattan() + "|" + p.quadrant + "|" + none.orDash() + "," + "x".orDash() + "|" + listOf("a", "b", "c").second() + "|" + listOf(1, 2, 3).total() + "|" + 21.times2()
                }
                """,
            ),
        )
    }

    @Test
    fun `groupBy, associateBy, partition, windowed, chunked, flatten, unzip and associateWith`() {
        assertEquals(
            groupingProbe(),
            probe(
                """
                fun probe(): String {
                    val words = listOf("apple", "avocado", "banana", "blueberry", "cherry")
                    val byFirst = words.groupBy { it[0] }
                    val lengths = words.associateBy({ it }, { it.length })
                    val (long, short) = words.partition { it.length > 5 }
                    val windows = listOf(1, 2, 3, 4, 5).windowed(2).map { it.sum() }
                    val chunks = listOf(1, 2, 3, 4, 5).chunked(2).map { it.joinToString("+") }
                    val flat = listOf(listOf(1, 2), listOf(3), emptyList()).flatten()
                    val pairs = listOf("a" to 1, "b" to 2)
                    val (names, nums) = pairs.unzip()
                    val assoc = words.associateWith { it.length }.filterValues { it == 6 }.keys.joinToString(",")
                    return byFirst.map { (k, v) -> "" + k + "=" + v.size }.joinToString(",") + "|" + lengths["banana"] + "|" + long.size + ":" + short.size + "|" + windows.joinToString(",") + "|" + chunks.joinToString(";") + "|" + flat.joinToString(",") + "|" + names.joinToString("") + nums.sum() + "|" + assoc
                }
                """,
            ),
        )
    }

    @Test
    fun `a custom exception, require, two catch clauses, finally and runCatching`() {
        assertEquals(
            exceptionsProbe(),
            probe(
                """
                class ValidationException(message: String, val code: Int) : Exception(message)

                fun validate(n: Int): Int {
                    require(n >= 0) { "negative: " + n }
                    if (n > 100) throw ValidationException("too big", 42)
                    return n
                }

                fun attempt(n: Int): String {
                    var log = ""
                    try {
                        log += validate(n)
                    } catch (e: ValidationException) {
                        log += "v" + e.code + ":" + e.message
                    } catch (e: IllegalArgumentException) {
                        log += "i:" + e.message
                    } finally {
                        log += "."
                    }
                    return log
                }

                fun probe(): String {
                    val r1 = runCatching { validate(5) }.getOrDefault(-1)
                    val r2 = runCatching { validate(500) }.getOrNull()
                    val r3 = runCatching { validate(-1) }.exceptionOrNull()?.message
                    val r4 = runCatching { validate(7) }.map { it * 2 }.getOrThrow()
                    return attempt(3) + "|" + attempt(200) + "|" + attempt(-2) + "|" + r1 + "," + r2 + "," + r3 + "," + r4
                }
                """,
            ),
        )
    }

    @Test
    fun `an interface with a property and a default, an abstract class with a protected field, and super calls`() {
        assertEquals(
            hierarchyProbe(),
            probe(
                """
                interface Named {
                    val name: String

                    fun greet(): String = "hi " + name
                }

                abstract class Animal(override val name: String, protected val legs: Int) : Named {
                    abstract fun sound(): String

                    open fun describe(): String = name + " says " + sound() + " on " + legs + " legs"
                }

                class Dog(name: String) : Animal(name, 4) {
                    override fun sound() = "woof"

                    override fun describe(): String = super.describe() + "!"
                }

                class Bird : Animal("tweety", 2) {
                    override fun sound() = "tweet"

                    override fun greet(): String = super.greet().uppercase()
                }

                fun probe(): String {
                    val zoo: List<Animal> = listOf(Dog("rex"), Bird())
                    return zoo.joinToString("|") { it.describe() } + "|" + zoo.joinToString("|") { it.greet() } + "|" + zoo.map { it.name.length }.sum()
                }
                """,
            ),
        )
    }

    @Test
    fun `a generic stack, a generic box with a mapping member, and a bounded generic function`() {
        assertEquals(
            genericsProbe(),
            probe(
                """
                class Stack<T> {
                    private val items = mutableListOf<T>()

                    fun push(v: T) {
                        items.add(v)
                    }

                    fun pop(): T = items.removeAt(items.size - 1)

                    fun peek(): T? = items.lastOrNull()

                    val size: Int get() = items.size

                    fun isEmpty() = items.isEmpty()
                }

                class Box<T>(val value: T) {
                    fun <R> map(f: (T) -> R): Box<R> = Box(f(value))

                    override fun toString(): String = "Box(" + value + ")"
                }

                fun <T : Comparable<T>> maxOf3(a: T, b: T, c: T): T = if (a >= b && a >= c) a else if (b >= c) b else c

                fun probe(): String {
                    val s = Stack<String>()
                    s.push("a")
                    s.push("b")
                    s.push("c")
                    val popped = s.pop()
                    val b = Box(21).map { it * 2 }.map { "n" + it }
                    return popped + s.peek() + s.size + s.isEmpty() + "|" + b + "|" + maxOf3(3, 9, 5) + maxOf3("pear", "apple", "fig") + "|" + Box(1.5).value
                }
                """,
            ),
        )
    }

    @Test
    fun `receiver lambdas and builders, scope functions, curried and composed lambdas, generateSequence`() {
        assertEquals(
            buildersProbe(),
            probe(
                """
                class Html {
                    private val parts = mutableListOf<String>()

                    fun tag(name: String, body: String) {
                        parts.add("<" + name + ">" + body + "</" + name + ">")
                    }

                    fun render() = parts.joinToString("")
                }

                fun html(block: Html.() -> Unit): String {
                    val h = Html()
                    h.block()
                    return h.render()
                }

                fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

                fun probe(): String {
                    val page = html {
                        tag("h1", "title")
                        tag("p", "body")
                    }
                    val s = build {
                        append("a")
                        append(1)
                        append(true)
                    }
                    val chained = listOf(3, 1, 2).also { }.let { it.sorted() }.run { joinToString("-") }
                    val w = with(StringBuilder()) {
                        append("x")
                        append("y")
                        length
                    }
                    val adder: (Int) -> (Int) -> Int = { a -> { b -> a + b } }
                    val add5 = adder(5)
                    val compose: ((Int) -> Int, (Int) -> Int) -> (Int) -> Int = { f, g -> { x -> g(f(x)) } }
                    val inc = { x: Int -> x + 1 }
                    val dbl = { x: Int -> x * 2 }
                    return page + "|" + s + "|" + chained + "|" + w + "|" + add5(3) + "|" + compose(inc, dbl)(4) + "|" + generateSequence(1) { it * 3 }.takeWhile { it < 100 }.toList().joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `string and number conversions, char classification, padding and substring family`() {
        assertEquals(
            conversionsProbe(),
            probe(
                """
                fun probe(): String {
                    val a = "42".toInt() + "8".toInt()
                    val b = "x1".toIntOrNull() ?: -1
                    val c = "3.5".toDouble() * 2
                    val d = "2.5x".toDoubleOrNull()
                    val e = 255.toString(16) + "," + 255.toString(2)
                    val f = '7'.digitToInt() + 1
                    val g = "a1 b".filter { it.isLetterOrDigit() } + "|" + 'q'.isLetter() + '9'.isDigit() + ' '.isWhitespace()
                    val h = "7".padStart(3, '0') + "ab".repeat(2) + "x".padEnd(3, '.') + "|"
                    val i = "key=value=x".substringAfter("=") + "," + "key=value=x".substringBefore("=") + "," + "a.b.c".substringAfterLast(".") + "," + "a.b.c".substringBeforeLast(".")
                    val j = "a,b,c,d".split(",", limit = 2).joinToString("|") + "," + "one\ntwo".lines().size + "," + "abc".reversed() + "," + "prefix-x".commonPrefixWith("prefix-y")
                    return "" + a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g + "|" + h + i + "|" + j
                }
                """,
            ),
        )
    }

    @Test
    fun `mutable list, map and set operations in place`() {
        assertEquals(
            mutationProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = mutableListOf(5, 3, 8, 1)
                    xs.add(7)
                    xs.remove(3)
                    xs.removeAt(0)
                    xs[0] = 9
                    xs.addAll(listOf(2, 2))
                    val a = xs.joinToString(",")
                    xs.sort()
                    val b = xs.joinToString(",")
                    xs.sortDescending()
                    val c = xs.joinToString(",")
                    xs.reverse()
                    xs.removeAll { it == 2 }
                    val d = xs.joinToString(",") + ":" + xs.indexOf(9) + ":" + xs.lastIndexOf(7)
                    val ws = mutableListOf("pear", "fig", "apple")
                    ws.sortBy { it.length }
                    val e = ws.joinToString(",")
                    ws.retainAll { it.length > 3 }
                    val f = ws.joinToString(",")
                    val m = mutableMapOf("a" to 1)
                    m.getOrPut("b") { 2 }
                    m.getOrPut("a") { 99 }
                    m.putIfAbsent("c", 3)
                    m.remove("a")
                    m["d"] = m.getOrDefault("zz", 10) + 1
                    val g = m.entries.joinToString(",") { it.key + "=" + it.value }
                    val set = mutableSetOf(1, 2, 3)
                    set.add(2)
                    set.remove(1)
                    set.addAll(listOf(3, 4))
                    val h = set.joinToString(",") + ":" + set.size + ":" + set.contains(4)
                    val keep = mutableSetOf(1, 2, 3, 4)
                    keep.retainAll(setOf(2, 4, 6))
                    val i = keep.joinToString(",")
                    return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g + "|" + h + "|" + i
                }
                """,
            ),
        )
    }

    @Test
    fun `operators inc, unary minus, times, compareTo, invoke, component3, plusAssign, contains and get`() {
        assertEquals(
            operatorsProbe(),
            probe(
                """
                data class Vec(val x: Int, val y: Int) : Comparable<Vec> {
                    operator fun plus(o: Vec) = Vec(x + o.x, y + o.y)

                    operator fun minus(o: Vec) = Vec(x - o.x, y - o.y)

                    operator fun times(k: Int) = Vec(x * k, y * k)

                    operator fun unaryMinus() = Vec(-x, -y)

                    operator fun inc() = Vec(x + 1, y + 1)

                    override fun compareTo(other: Vec): Int = (x * x + y * y).compareTo(other.x * other.x + other.y * other.y)

                    operator fun invoke(scale: Int): String = "" + (x * scale) + "/" + (y * scale)

                    operator fun component3(): Int = x + y
                }

                class Bag {
                    val items = mutableListOf<String>()

                    operator fun plusAssign(s: String) {
                        items.add(s)
                    }

                    operator fun contains(s: String) = s in items

                    operator fun get(i: Int) = items[i]
                }

                fun probe(): String {
                    var v = Vec(1, 2)
                    v++
                    val w = -(v + Vec(1, 1)) * 2
                    val (a, b, c) = Vec(3, 4)
                    val bag = Bag()
                    bag += "x"
                    bag += "y"
                    return "" + v + "|" + w + "|" + (Vec(1, 1) < Vec(2, 2)) + (Vec(3, 0) >= Vec(0, 3)) + "|" + Vec(2, 3)(10) + "|" + a + b + c + "|" + ("y" in bag) + ("z" !in bag) + bag[1] + "|" + listOf(Vec(3, 3), Vec(1, 0), Vec(2, 2)).sorted().first() + "|" + (v - Vec(2, 3) == Vec(0, 0))
                }
                """,
            ),
        )
    }

    @Test
    fun `an object with state, a companion with a const and a factory, top-level state, and an enum companion over entries`() {
        assertEquals(
            objectsProbe(),
            probe(
                """
                object Counter {
                    var count = 0

                    fun next(): Int {
                        count += 1
                        return count
                    }
                }

                class Config private constructor(val level: Int) {
                    companion object {
                        const val MAX = 3
                        val DEFAULT = Config(1)

                        fun of(level: Int): Config = if (level > MAX) DEFAULT else Config(level)
                    }
                }

                val greeting = "hello"
                val computed = greeting.length * 2
                var mutable = 0

                fun bump(): Int {
                    mutable += 5
                    return mutable
                }

                enum class Color(val hex: String) {
                    RED("ff0000"),
                    GREEN("00ff00"),
                    ;

                    companion object {
                        fun byHex(h: String): Color? = entries.firstOrNull { it.hex == h }
                    }
                }

                fun probe(): String {
                    Counter.next()
                    Counter.next()
                    return "" + Counter.next() + "|" + Config.of(9).level + Config.of(2).level + Config.MAX + "|" + computed + "|" + bump() + bump() + "|" + Color.byHex("00ff00") + "," + Color.byHex("x") + "|" + Color.entries.size + Color.valueOf("RED").ordinal + Color.GREEN.name
                }
                """,
            ),
        )
    }

    @Test
    fun `when over Any with null, type and list branches, a subject binding, and membership`() {
        assertEquals(
            whenProbe(),
            probe(
                """
                fun classify(x: Any?): String =
                    when (x) {
                        null -> "null"
                        is String -> if (x.isEmpty()) "empty" else "s:" + x.length
                        is Int -> if (x < 0) "neg" else "int"
                        is List<*> -> "list" + x.size
                        is Boolean -> if (x) "yes" else "no"
                        else -> "other"
                    }

                fun grade(score: Int): String =
                    when {
                        score >= 90 -> "A"
                        score >= 80 -> "B"
                        score in 50..79 -> "C"
                        else -> "F"
                    }

                fun probe(): String {
                    val vowels = setOf('a', 'e', 'i')
                    val v = "banana".count { it in vowels }
                    val items = listOf(null, "", "abc", -4, 7, listOf(1, 2), true, 2.5)
                    val w =
                        when (val n = items.size) {
                            8 -> "eight" + n
                            else -> "n"
                        }
                    return items.joinToString(",") { classify(it) } + "|" + grade(95) + grade(85) + grade(60) + grade(10) + "|" + v + "|" + w + "|" + ("x" in listOf("x", "y")) + (3 in mapOf(3 to "a").keys)
                }
                """,
            ),
        )
    }

    @Test
    fun `integer division of negatives, Long, bit operations, Char arithmetic, kotlin math and Double spelling`() {
        assertEquals(
            numericProbe(),
            probe(
                """
                import kotlin.math.abs
                import kotlin.math.max
                import kotlin.math.min
                import kotlin.math.pow
                import kotlin.math.roundToInt
                import kotlin.math.sqrt

                fun probe(): String {
                    val a = "" + (-7) / 2 + "," + (-7) % 2 + "," + 7 % -2 + "," + (-7).floorDiv(2) + "," + (-7).mod(2)
                    val big = 3_000_000_000L + 1L
                    val b = "" + big + "," + (big / 7) + "," + (Int.MAX_VALUE + 1) + "," + (Int.MAX_VALUE.toLong() + 1)
                    val c = "" + (5 shl 2) + "," + (-16 shr 2) + "," + (-16 ushr 28) + "," + (6 and 3) + "," + (6 or 3) + "," + (6 xor 3) + "," + 5.inv()
                    val d = "" + ('a' + 2) + "," + ('z' - 'a') + "," + ('c' - 1) + "," + 'A'.code + "," + 98.toChar()
                    val e = "" + abs(-2.5) + "," + max(3, 9) + "," + min(2.0, 1.5) + "," + 2.0.pow(10).toInt() + "," + sqrt(2.0).roundToInt() + "," + 2.5.roundToInt() + "," + (-2.5).roundToInt() + "," + 7.0 / 2 + "," + 7 / 2 + "," + (7 / 2).toDouble()
                    val f = "" + 1e3 + "," + 1.0e-5 + "," + 123456789.0 + "," + 0.1 + 0.2 + "," + (0.1 + 0.2) + "," + 100.0.toInt() + "," + 3.99.toInt() + "," + (-3.99).toInt()
                    return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f
                }
                """,
            ),
        )
    }

    @Test
    fun `a value class, a data class with defaults and copy, vararg with a spread, and named arguments`() {
        assertEquals(
            defaultsProbe(),
            probe(
                """
                @JvmInline
                value class Meters(val v: Double) {
                    operator fun plus(o: Meters) = Meters(v + o.v)

                    fun show() = "" + v + "m"
                }

                data class User(val name: String, val age: Int = 18, val tags: List<String> = emptyList())

                fun sumAll(vararg xs: Int, scale: Int = 1): Int = xs.sum() * scale

                fun label(first: String, second: String = "b", third: String = "c") = first + second + third

                fun probe(): String {
                    val u = User("ann")
                    val older = u.copy(age = 30)
                    val tagged = older.copy(tags = listOf("x"))
                    val arr = intArrayOf(1, 2, 3)
                    val d = Meters(1.5) + Meters(2.0)
                    return u.toString() + "|" + older.age + tagged.tags.size + (u == User("ann", 18)) + "|" + sumAll(1, 2, 3) + sumAll(*arr, scale = 2) + sumAll() + "|" + label("a") + label("a", third = "z") + label(second = "q", first = "p") + "|" + d.show() + "," + d.v
                }
                """,
            ),
        )
    }

    @Test
    fun `a lazy sequence's evaluation order, distinctBy, zipWithNext, a fold into a map, sortedWith and index searches`() {
        assertEquals(
            sequencesProbe(),
            probe(
                """
                fun probe(): String {
                    var log = ""
                    val r = listOf(1, 2, 3, 4).asSequence().map { log += "m" + it; it * 10 }.filter { log += "f" + it; it > 10 }.first()
                    val eager = listOf(1, 2, 3).map { it + 1 }.filter { it % 2 == 0 }
                    val dist = listOf("aa", "b", "cc", "ddd").distinctBy { it.length }
                    val diffs = listOf(1, 4, 9, 16).zipWithNext { a, b -> b - a }
                    val counts = "mississippi".fold(mutableMapOf<Char, Int>()) { acc, c -> acc[c] = (acc[c] ?: 0) + 1; acc }
                    val top = counts.entries.maxByOrNull { it.value }
                    val ordered = listOf("bb", "a", "ccc", "dd").sortedWith(compareBy<String> { it.length }.thenByDescending { it })
                    val idx = listOf(5, 6, 7).indexOfFirst { it > 5 } + listOf(5, 6, 7).indexOfLast { it < 7 }
                    val any = listOf(1, 2).any { it > 1 } && listOf(1, 2).all { it > 0 } && listOf<Int>().none()
                    return "" + r + ":" + log + "|" + eager + "|" + dist + "|" + diffs + "|" + top?.key + top?.value + "|" + ordered + "|" + idx + "|" + any
                }
                """,
            ),
        )
    }

    private enum class Suit(val symbol: String) {
        HEARTS("h"),
        SPADES("s"),
    }

    private fun pick(n: Int): Suit? = if (n == 0) null else Suit.entries[n - 1]

    private fun nullableEnumProbe(): String {
        val a = pick(1)
        val b = pick(0)
        return "" + a?.name + "," + a?.ordinal + "," + a?.symbol + "|" + b?.name + "," + b?.symbol + "|" + (a?.name ?: "-") + (b?.symbol ?: "-")
    }

    @Test
    fun `a nullable enum's name, ordinal and property through a safe call`() {
        assertEquals(
            nullableEnumProbe(),
            probe(
                """
                enum class Suit(val symbol: String) {
                    HEARTS("h"),
                    SPADES("s"),
                }

                fun pick(n: Int): Suit? = if (n == 0) null else Suit.entries[n - 1]

                fun probe(): String {
                    val a = pick(1)
                    val b = pick(0)
                    return "" + a?.name + "," + a?.ordinal + "," + a?.symbol + "|" + b?.name + "," + b?.symbol + "|" + (a?.name ?: "-") + (b?.symbol ?: "-")
                }
                """,
            ),
        )
    }
}
