package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The js face of CppLanguageShapes8Test: an eighth set of everyday Kotlin shapes (when, formatting, collection and map transforms, characters, constructors and accessors, reified types, extension properties, bits, fun interfaces, tailrec, labels, Any dispatch, sequences, Result, object expressions, nullable collections), EXECUTED on V8. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class JsLanguageShapes8Test {
    private val tempDir: File = Files.createTempDirectory("ktox-js-shapes8").toFile()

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

    private fun classify(n: Int): String =
        when {
            n < 0 -> "neg"
            n == 0 -> "zero"
            n in 1..9 -> "digit"
            n !in 10..99 -> "big"
            else -> "two"
        }

    private fun parity(x: Any): String =
        when (x) {
            is Int -> if (x % 2 == 0) "even" else "odd"
            is String -> "text" + x.length
            else -> "other"
        }

    private fun whenProbe(): String {
        val a = listOf(-5, 0, 7, 42, 1000).joinToString(",") { classify(it) }
        val b =
            when (val size = "hello".length) {
                in 0..3 -> "short" + size
                5 -> "five"
                else -> "long" + size
            }
        val c = listOf<Any>(3, 4, "ab", 2.5).joinToString(",") { parity(it) }
        val grade = { s: Int ->
            when (s) {
                90, 91, 92 -> "A"
                in 80 until 90 -> "B"
                else -> "C"
            }
        }
        return a + "|" + b + "|" + c + "|" + grade(91) + grade(85) + grade(10)
    }

    private fun formatProbe(): String {
        val a = "%.2f".format(3.14159)
        val b = String.format("%5d|%-5s|%05d", 42, "ab", 7)
        val c = "7".padStart(3, '0') + "x".padEnd(3, '.')
        val d = "%x %o %s %b".format(255, 8, "s", true)
        val e = "%,d".format(1234567)
        val f = 3.0.toString() + " " + 2.5f.toString() + " " + 1e10.toString() + " " + 0.1.toString() + " " + 100.0.toString()
        val g = "%08.3f".format(-3.5) + "|" + "%+d".format(5)
        return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g
    }

    private fun transformsProbe(): String {
        val xs = listOf(5, 3, 8, 1, 9, 2)
        val (evens, odds) = xs.partition { it % 2 == 0 }
        val grouped = xs.groupBy { if (it > 4) "big" else "small" }
        val assoc = xs.associateWith { it * it }
        val running = xs.runningFold(0) { acc, x -> acc + x }
        val scanned = xs.scan(1) { acc, x -> acc * x % 100 }
        val steps = xs.zipWithNext { a, b -> b - a }
        val flat = listOf(listOf(1, 2), listOf(3), emptyList()).flatten()
        val distinct = listOf("apple", "avocado", "banana", "blueberry", "cherry").distinctBy { it.first() }
        val sortedDesc = xs.sortedByDescending { it }
        val reduced = xs.reduce { a, b -> maxOf(a, b) }
        val sums = xs.chunked(2).map { it.sum() }
        val win = xs.windowed(3, 2).map { it.joinToString("") }
        return "" + evens + odds + "|" + grouped + "|" + assoc + "|" + running + "|" + scanned + "|" + steps + "|" + flat + "|" + distinct +
            "|" + sortedDesc + "|" + reduced + "|" + sums + "|" + win
    }

    private fun mapsProbe(): String {
        val m = mutableMapOf("a" to 1, "b" to 2, "c" to 3)
        val doubled = m.mapValues { it.value * 2 }
        val upperKeys = m.mapKeys { it.key.uppercase() }
        val filtered = m.filterKeys { it != "b" }
        val byValue = m.filterValues { it > 1 }
        val d = m.getOrDefault("z", 0) + m.getOrElse("y") { 10 }
        val counts = mutableMapOf<Char, Int>()
        for (ch in "mississippi") counts[ch] = (counts[ch] ?: 0) + 1
        val top = counts.entries.sortedByDescending { it.value }.take(2).map { "" + it.key + it.value }
        m.remove("a")
        m["d"] = 4
        m.putAll(mapOf("e" to 5))
        val pairs = m.toList()
        val maxKey = m.maxByOrNull { it.value }?.key
        val flags = "" + m.any { it.value > 4 } + m.all { it.value > 0 } + m.count { it.key > "c" }
        return "" + doubled + upperKeys + filtered + byValue + "|" + d + "|" + counts + top + "|" + pairs + maxKey + "|" + flags
    }

    private fun charsProbe(): String {
        val s = "Hello World 42!"
        val digits = s.filter { it.isDigit() }
        val letters = s.count { it.isLetter() }
        val upper = s.filter { it.isUpperCase() }
        val sum = digits.sumOf { it.digitToInt() }
        val codes = "AZ".map { it.code }
        val shifted = "abc".map { it + 1 }.joinToString("")
        val fromCode = Char(72).toString() + 105.toChar()
        val caesar = "xyz".map { 'a' + (it - 'a' + 3) % 26 }.joinToString("")
        val ws = " \t".all { it.isWhitespace() }
        val cmp = 'a' < 'b'
        val range = ('a'..'e').joinToString("")
        val title = "hello world".split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
        return digits + letters + upper + sum + codes + shifted + fromCode + caesar + ws + cmp + range + "|" + title
    }

    private class Temperature private constructor(val celsius: Double) {
        constructor(fahrenheit: Int) : this((fahrenheit - 32) / 1.8)

        companion object {
            fun ofCelsius(c: Double): Temperature = Temperature(c)
        }
    }

    private class Account(val owner: String) {
        var balance: Int = 0
            private set
        val log = mutableListOf<String>()
        var nickname: String = ""
            set(value) {
                field = value.trim().lowercase()
                log.add("nick")
            }

        init {
            log.add("init:" + owner)
        }

        constructor(owner: String, initial: Int) : this(owner) {
            balance = initial
            log.add("secondary")
        }

        fun deposit(n: Int) {
            require(n > 0)
            balance += n
        }
    }

    private class Lazyish {
        var computed = 0
        val value: Int by lazy {
            computed++
            42
        }
    }

    private class Late {
        lateinit var name: String

        fun ready(): Boolean = ::name.isInitialized
    }

    private fun constructorsProbe(): String {
        val t = Temperature(212)
        val t2 = Temperature.ofCelsius(20.0)
        val acc = Account("ann", 10)
        acc.deposit(5)
        acc.nickname = "  BOB "
        val lz = Lazyish()
        val v1 = lz.value
        val v2 = lz.value
        val late = Late()
        val before = late.ready()
        late.name = "x"
        val after = late.ready()
        return "" + t.celsius + "," + t2.celsius + "|" + acc.balance + acc.nickname + acc.log + "|" + v1 + v2 + lz.computed + "|" + before + after + late.name
    }

    private inline fun <reified T> List<Any>.only(): List<T> = filterIsInstance<T>()

    private inline fun <reified T> isA(x: Any): String = if (x is T) "yes" else "no"

    private fun reifiedProbe(): String {
        val mixed: List<Any> = listOf(1, "a", 2.5, "b", 3, true)
        val ints = mixed.filterIsInstance<Int>()
        val strs = mixed.only<String>()
        val y = isA<String>("s") + isA<Int>("s")
        val firstStr = mixed.firstOrNull { it is String } as? String
        val casted = (mixed[1] as? Int) ?: -1
        val bools = mixed.filterIsInstance<Boolean>().size
        return "" + ints + strs + "|" + y + "|" + firstStr + casted + bools
    }

    private val String.vowels: Int get() = count { it in "aeiou" }

    private val <T> List<T>.second: T get() = this[1]

    private fun <T> List<T>.swapped(): List<T> = if (size < 2) this else listOf(this[1], this[0]) + drop(2)

    private fun Int.isPrime(): Boolean = this > 1 && (2..sqrt(this.toDouble()).toInt()).none { this % it == 0 }

    private val Int.squared: Int get() = this * this

    private fun String?.orDash(): String = this ?: "-"

    private fun extensionsProbe(): String {
        val a = "education".vowels
        val b = listOf(1, 2, 3).second + listOf("x", "yy").second.length
        val c = listOf(1, 2, 3).swapped()
        val d = (1..20).filter { it.isPrime() }
        val e = 7.squared
        val nothing: String? = null
        val f = nothing.orDash() + "x".orDash()
        return "" + a + b + c + d + e + f
    }

    private fun bitsProbe(): String {
        val a = 0b1011 and 0b0110
        val b = 0b1011 or 0b0100
        val c = 5 xor 3
        val d = 1 shl 10
        val e = -16 shr 2
        val f = -16 ushr 28
        val g = 0xFF.inv()
        val h = 255.toString(2)
        val i = "1010".toInt(2)
        val k = (0 until 8).count { (0b10110101 shr it) and 1 == 1 }
        val l = 0x7FFFFFFF + 1
        val m = 1L shl 40
        val n = 255.countOneBits()
        return "" + a + "," + b + "," + c + "," + d + "," + e + "," + f + "," + g + "," + h + "," + i + "," + k + "," + l + "," + m + "," + n
    }

    private fun interface Transformer {
        fun apply(x: Int): Int
    }

    private fun interface Check<T> {
        fun test(value: T): Boolean
    }

    private fun runAll(x: Int, vararg ts: Transformer): Int = ts.fold(x) { acc, t -> t.apply(acc) }

    private fun samProbe(): String {
        val double = Transformer { it * 2 }
        val inc = Transformer { x -> x + 1 }
        val r = runAll(3, double, inc, double)
        val isEven = Check<Int> { it % 2 == 0 }
        val evens = (1..6).filter { isEven.test(it) }
        val composed = Transformer { double.apply(inc.apply(it)) }
        val obj =
            object : Transformer {
                override fun apply(x: Int): Int = x - 1
            }
        return "" + r + evens + composed.apply(4) + obj.apply(10) + listOf(double, inc).map { it.apply(10) }
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    private tailrec fun sumTo(n: Long, acc: Long = 0): Long = if (n == 0L) acc else sumTo(n - 1, acc + n)

    private fun collatz(n: Int): Int {
        var steps = 0
        var x = n
        while (x != 1) {
            x = if (x % 2 == 0) x / 2 else 3 * x + 1
            steps++
        }
        return steps
    }

    private fun tailrecProbe(): String = "" + gcd(1071, 462) + "|" + sumTo(100000) + "|" + collatz(27)

    private fun localFind(xs: List<Int>): Int {
        xs.forEach { if (it > 2) return it }
        return -1
    }

    private fun labelsProbe(): String {
        val out = mutableListOf<Int>()
        listOf(1, 2, 3, 4, 5).forEach {
            if (it == 3) return@forEach
            out.add(it)
        }
        val found =
            run {
                listOf(1, 2, 3).forEach { if (it == 2) return@run "found" }
                "none"
            }
        val names = listOf("a", "bb", "ccc").mapIndexedNotNull { i, s -> if (i == 1) null else s + i }
        var total = 0
        outer@ for (i in 1..3) {
            for (j in 1..3) {
                if (j == 2) continue@outer
                total += i * j
            }
        }
        return "" + out + found + names + total + localFind(listOf(1, 5, 7)) + localFind(listOf(1))
    }

    private fun describeAny(x: Any?): String =
        when (x) {
            null -> "null"
            is Int -> "int" + (x + 1)
            is Double -> "double" + x
            is String -> "str" + x.uppercase()
            is Boolean -> if (x) "yes" else "no"
            is List<*> -> "list" + x.size
            is Map<*, *> -> "map" + x.keys
            is Pair<*, *> -> "pair" + x.first
            else -> "other"
        }

    private class Opaque

    private fun anytypesProbe(): String =
        listOf(1, "hi", true, 2.5, listOf(1, 2), mapOf("k" to 1), Pair("p", 1), null, Opaque()).joinToString(",") { describeAny(it) }

    private fun sequencesProbe(): String {
        val fib = generateSequence(Pair(0, 1)) { Pair(it.second, it.first + it.second) }.map { it.first }.take(10).toList()
        val powers = generateSequence(1) { it * 2 }.takeWhile { it < 100 }.toList()
        val seen = mutableListOf<Int>()
        val firstBig =
            (1..1000).asSequence().map {
                seen.add(it)
                it * it
            }.first { it > 50 }
        val seqSum = sequenceOf(1, 2, 3).filter { it != 2 }.sum()
        val chunks = (1..7).asSequence().chunked(3).map { it.sum() }.toList()
        return "" + fib + powers + firstBig + seen.size + seqSum + chunks
    }

    private fun parse(s: String): Result<Int> = runCatching { s.toInt() }

    private fun resultsProbe(): String {
        val ok = parse("12").getOrDefault(0)
        val bad = parse("x").getOrDefault(-1)
        val folded = parse("7").fold({ it * 2 }, { -1 })
        val folded2 = parse("q").fold({ it * 2 }, { -2 })
        val mapped = parse("5").map { it + 1 }.getOrNull()
        val failed = parse("z").isFailure
        val msg = parse("z").exceptionOrNull()?.message
        val recovered = parse("bad").recover { 0 }.getOrThrow()
        val chained = runCatching { error("boom") }.getOrElse { e -> e.message ?: "?" }
        return "" + ok + bad + folded + folded2 + mapped + failed + "|" + msg + "|" + recovered + chained
    }

    private interface Ticker {
        val count: Int

        fun next(): Int
    }

    private fun makeTicker(start: Int): Ticker =
        object : Ticker {
            private var n = start
            override val count: Int get() = n - start

            override fun next(): Int {
                n += 1
                return n
            }
        }

    private fun objectsProbe(): String {
        val c1 = makeTicker(10)
        c1.next()
        c1.next()
        val c2 = makeTicker(0)
        val adder =
            object {
                var total = 0

                fun add(x: Int) {
                    total += x
                }
            }
        adder.add(3)
        adder.add(4)
        val byLength =
            object : Comparator<String> {
                override fun compare(a: String, b: String): Int = b.length - a.length
            }
        val sorted = listOf("a", "ccc", "bb").sortedWith(byLength)
        return "" + c1.next() + c1.count + c2.next() + "|" + adder.total + "|" + sorted
    }

    private fun nullablesProbe(): String {
        val xs: List<Int?> = listOf(1, null, 3, null, 5)
        val nn = xs.filterNotNull()
        val mapped = listOf("1", "x", "3").mapNotNull { it.toIntOrNull() }
        val first = xs.firstOrNull { it != null && it > 2 }
        val none: List<Int>? = null
        val safeSize = none?.size ?: -1
        val orEmpty = none.orEmpty().size
        val filled = emptyList<Int>().ifEmpty { listOf(9) }
        val total = xs.sumOf { it ?: 0 }
        val last = xs.lastOrNull { it != null }
        val maybe: String? = listOf("a", "b").getOrNull(5)
        val joined = listOf(null, "x", null).joinToString("") { it ?: "_" }
        val blank = "   ".ifBlank { "blank" }
        val emptyMax = emptyList<Int>().maxOrNull()
        return "" + nn + mapped + first + safeSize + orEmpty + filled + total + last + maybe + joined + blank + emptyMax
    }

    private interface Named {
        val label: String
    }

    private open class Animal(val legs: Int)

    private class Dog : Animal(4), Named {
        override val label: String get() = "dog"
    }

    private class Cat : Animal(4)

    private class Robot : Named {
        override val label: String = "robot"
    }

    private inline fun <reified T> countOf(items: List<Any>): Int = items.count { it is T }

    private inline fun <reified T> firstOf(items: List<Any>): T? = items.firstOrNull { it is T } as? T

    private inline fun <reified T> describe(x: Any): String =
        when (x) {
            is T -> "match"
            is String -> "string"
            else -> "other"
        }

    private inline fun <reified T> tally(items: List<Any>): String = items.filterIsInstance<T>().size.toString() + countOf<T>(items)

    private fun reifiedClassesProbe(): String {
        val zoo: List<Any> = listOf(Dog(), Cat(), Robot(), "x", 7, Dog())
        val a = countOf<Animal>(zoo)
        val b = countOf<Named>(zoo)
        val c = countOf<Cat>(zoo)
        val d = firstOf<Named>(zoo)?.label
        val e = firstOf<Robot>(listOf(Cat(), 3))?.label ?: "none"
        val f = describe<Animal>(Cat()) + describe<Animal>("s") + describe<Named>(3)
        val g = tally<Dog>(zoo) + tally<Named>(zoo)
        val h = countOf<List<*>>(listOf(listOf(1), mapOf(1 to 2), 1 to 2, "s"))
        val i = countOf<Pair<*, *>>(listOf(1 to 2, listOf(1, 2)))
        val j = countOf<Int>(listOf(1, 2.5, "4")) + countOf<Double>(listOf(2.5, "x"))
        return listOf(a, b, c, d, e, f, g, h, i, j).joinToString(" ")
    }

    private fun intBitsProbe(): String {
        val xs = listOf(0, 1, -1, 255, -8, Int.MIN_VALUE, Int.MAX_VALUE, 0x12345678)
        val counts = xs.map { "" + it.countOneBits() + "/" + it.countLeadingZeroBits() + "/" + it.countTrailingZeroBits() }
        val takes = xs.map { "" + it.takeHighestOneBit() + "/" + it.takeLowestOneBit() }
        val rotations = listOf(0, 4, 31, 32, 36, -4).map { d -> "" + 0x12345678.rotateLeft(d) + "/" + (-8).rotateRight(d) }
        return counts.joinToString(",") + "|" + takes.joinToString(",") + "|" + rotations.joinToString(",")
    }

    @Test
    fun `when - with no subject, ranges and !in, a subject binding, several constants per branch, is-branches on Any`() {
        assertEquals(
            whenProbe(),
            probe(
                """
                fun classify(n: Int): String =
                    when {
                        n < 0 -> "neg"
                        n == 0 -> "zero"
                        n in 1..9 -> "digit"
                        n !in 10..99 -> "big"
                        else -> "two"
                    }

                fun parity(x: Any): String =
                    when (x) {
                        is Int -> if (x % 2 == 0) "even" else "odd"
                        is String -> "text" + x.length
                        else -> "other"
                    }

                fun probe(): String {
                    val a = listOf(-5, 0, 7, 42, 1000).joinToString(",") { classify(it) }
                    val b =
                        when (val size = "hello".length) {
                            in 0..3 -> "short" + size
                            5 -> "five"
                            else -> "long" + size
                        }
                    val c = listOf<Any>(3, 4, "ab", 2.5).joinToString(",") { parity(it) }
                    val grade = { s: Int ->
                        when (s) {
                            90, 91, 92 -> "A"
                            in 80 until 90 -> "B"
                            else -> "C"
                        }
                    }
                    return a + "|" + b + "|" + c + "|" + grade(91) + grade(85) + grade(10)
                }
                """,
            ),
        )
    }

    @Test
    fun `formatting - format with precision, width, flags and grouping, padStart and padEnd, Double and Float printing`() {
        assertEquals(
            formatProbe(),
            probe(
                """
                fun probe(): String {
                    val a = "%.2f".format(3.14159)
                    val b = String.format("%5d|%-5s|%05d", 42, "ab", 7)
                    val c = "7".padStart(3, '0') + "x".padEnd(3, '.')
                    val d = "%x %o %s %b".format(255, 8, "s", true)
                    val e = "%,d".format(1234567)
                    val f = 3.0.toString() + " " + 2.5f.toString() + " " + 1e10.toString() + " " + 0.1.toString() + " " + 100.0.toString()
                    val g = "%08.3f".format(-3.5) + "|" + "%+d".format(5)
                    return a + "|" + b + "|" + c + "|" + d + "|" + e + "|" + f + "|" + g
                }
                """,
            ),
        )
    }

    @Test
    fun `collection transforms - partition, groupBy, associateWith, runningFold, scan, zipWithNext, flatten, distinctBy, reduce, chunked, windowed`() {
        assertEquals(
            transformsProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = listOf(5, 3, 8, 1, 9, 2)
                    val (evens, odds) = xs.partition { it % 2 == 0 }
                    val grouped = xs.groupBy { if (it > 4) "big" else "small" }
                    val assoc = xs.associateWith { it * it }
                    val running = xs.runningFold(0) { acc, x -> acc + x }
                    val scanned = xs.scan(1) { acc, x -> acc * x % 100 }
                    val steps = xs.zipWithNext { a, b -> b - a }
                    val flat = listOf(listOf(1, 2), listOf(3), emptyList()).flatten()
                    val distinct = listOf("apple", "avocado", "banana", "blueberry", "cherry").distinctBy { it.first() }
                    val sortedDesc = xs.sortedByDescending { it }
                    val reduced = xs.reduce { a, b -> maxOf(a, b) }
                    val sums = xs.chunked(2).map { it.sum() }
                    val win = xs.windowed(3, 2).map { it.joinToString("") }
                    return "" + evens + odds + "|" + grouped + "|" + assoc + "|" + running + "|" + scanned + "|" + steps + "|" + flat + "|" + distinct +
                        "|" + sortedDesc + "|" + reduced + "|" + sums + "|" + win
                }
                """,
            ),
        )
    }

    @Test
    fun `map transforms - mapValues, mapKeys, filterKeys, filterValues, getOrDefault, getOrElse, counting, remove, putAll, toList, any, all, count`() {
        assertEquals(
            mapsProbe(),
            probe(
                """
                fun probe(): String {
                    val m = mutableMapOf("a" to 1, "b" to 2, "c" to 3)
                    val doubled = m.mapValues { it.value * 2 }
                    val upperKeys = m.mapKeys { it.key.uppercase() }
                    val filtered = m.filterKeys { it != "b" }
                    val byValue = m.filterValues { it > 1 }
                    val d = m.getOrDefault("z", 0) + m.getOrElse("y") { 10 }
                    val counts = mutableMapOf<Char, Int>()
                    for (ch in "mississippi") counts[ch] = (counts[ch] ?: 0) + 1
                    val top = counts.entries.sortedByDescending { it.value }.take(2).map { "" + it.key + it.value }
                    m.remove("a")
                    m["d"] = 4
                    m.putAll(mapOf("e" to 5))
                    val pairs = m.toList()
                    val maxKey = m.maxByOrNull { it.value }?.key
                    val flags = "" + m.any { it.value > 4 } + m.all { it.value > 0 } + m.count { it.key > "c" }
                    return "" + doubled + upperKeys + filtered + byValue + "|" + d + "|" + counts + top + "|" + pairs + maxKey + "|" + flags
                }
                """,
            ),
        )
    }

    @Test
    fun `characters - isDigit, isLetter, isUpperCase, digitToInt, code, arithmetic, Char(code), ranges, replaceFirstChar`() {
        assertEquals(
            charsProbe(),
            probe(
                """
                fun probe(): String {
                    val s = "Hello World 42!"
                    val digits = s.filter { it.isDigit() }
                    val letters = s.count { it.isLetter() }
                    val upper = s.filter { it.isUpperCase() }
                    val sum = digits.sumOf { it.digitToInt() }
                    val codes = "AZ".map { it.code }
                    val shifted = "abc".map { it + 1 }.joinToString("")
                    val fromCode = Char(72).toString() + 105.toChar()
                    val caesar = "xyz".map { 'a' + (it - 'a' + 3) % 26 }.joinToString("")
                    val ws = " \t".all { it.isWhitespace() }
                    val cmp = 'a' < 'b'
                    val range = ('a'..'e').joinToString("")
                    val title = "hello world".split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
                    return digits + letters + upper + sum + codes + shifted + fromCode + caesar + ws + cmp + range + "|" + title
                }
                """,
            ),
        )
    }

    @Test
    fun `constructors and properties - a private primary with a secondary, a companion factory, init order, a private setter, a custom setter with field, by lazy, lateinit`() {
        assertEquals(
            constructorsProbe(),
            probe(
                """
                class Temperature private constructor(val celsius: Double) {
                    constructor(fahrenheit: Int) : this((fahrenheit - 32) / 1.8)

                    companion object {
                        fun ofCelsius(c: Double): Temperature = Temperature(c)
                    }
                }

                class Account(val owner: String) {
                    var balance: Int = 0
                        private set
                    val log = mutableListOf<String>()
                    var nickname: String = ""
                        set(value) {
                            field = value.trim().lowercase()
                            log.add("nick")
                        }

                    init {
                        log.add("init:" + owner)
                    }

                    constructor(owner: String, initial: Int) : this(owner) {
                        balance = initial
                        log.add("secondary")
                    }

                    fun deposit(n: Int) {
                        require(n > 0)
                        balance += n
                    }
                }

                class Lazyish {
                    var computed = 0
                    val value: Int by lazy {
                        computed++
                        42
                    }
                }

                class Late {
                    lateinit var name: String

                    fun ready(): Boolean = ::name.isInitialized
                }

                fun probe(): String {
                    val t = Temperature(212)
                    val t2 = Temperature.ofCelsius(20.0)
                    val acc = Account("ann", 10)
                    acc.deposit(5)
                    acc.nickname = "  BOB "
                    val lz = Lazyish()
                    val v1 = lz.value
                    val v2 = lz.value
                    val late = Late()
                    val before = late.ready()
                    late.name = "x"
                    val after = late.ready()
                    return "" + t.celsius + "," + t2.celsius + "|" + acc.balance + acc.nickname + acc.log + "|" + v1 + v2 + lz.computed + "|" + before + after + late.name
                }
                """,
            ),
        )
    }

    @Test
    fun `reified type parameters - filterIsInstance, an inline reified filter and is-check, safe casts with as?`() {
        assertEquals(
            reifiedProbe(),
            probe(
                """
                inline fun <reified T> List<Any>.only(): List<T> = filterIsInstance<T>()

                inline fun <reified T> isA(x: Any): String = if (x is T) "yes" else "no"

                fun probe(): String {
                    val mixed: List<Any> = listOf(1, "a", 2.5, "b", 3, true)
                    val ints = mixed.filterIsInstance<Int>()
                    val strs = mixed.only<String>()
                    val y = isA<String>("s") + isA<Int>("s")
                    val firstStr = mixed.firstOrNull { it is String } as? String
                    val casted = (mixed[1] as? Int) ?: -1
                    val bools = mixed.filterIsInstance<Boolean>().size
                    return "" + ints + strs + "|" + y + "|" + firstStr + casted + bools
                }
                """,
            ),
        )
    }

    @Test
    fun `extension properties and generic extensions - a String property, a generic List property, a generic swap, Int predicates, a nullable receiver`() {
        assertEquals(
            extensionsProbe(),
            probe(
                """
                import kotlin.math.sqrt

                val String.vowels: Int get() = count { it in "aeiou" }

                val <T> List<T>.second: T get() = this[1]

                fun <T> List<T>.swapped(): List<T> = if (size < 2) this else listOf(this[1], this[0]) + drop(2)

                fun Int.isPrime(): Boolean = this > 1 && (2..sqrt(this.toDouble()).toInt()).none { this % it == 0 }

                val Int.squared: Int get() = this * this

                fun String?.orDash(): String = this ?: "-"

                fun probe(): String {
                    val a = "education".vowels
                    val b = listOf(1, 2, 3).second + listOf("x", "yy").second.length
                    val c = listOf(1, 2, 3).swapped()
                    val d = (1..20).filter { it.isPrime() }
                    val e = 7.squared
                    val nothing: String? = null
                    val f = nothing.orDash() + "x".orDash()
                    return "" + a + b + c + d + e + f
                }
                """,
            ),
        )
    }

    @Test
    fun `bit operations - and, or, xor, shl, shr, ushr, inv, binary and hex literals, radix parsing and printing, Int overflow, Long shifts, countOneBits`() {
        assertEquals(
            bitsProbe(),
            probe(
                """
                fun probe(): String {
                    val a = 0b1011 and 0b0110
                    val b = 0b1011 or 0b0100
                    val c = 5 xor 3
                    val d = 1 shl 10
                    val e = -16 shr 2
                    val f = -16 ushr 28
                    val g = 0xFF.inv()
                    val h = 255.toString(2)
                    val i = "1010".toInt(2)
                    val k = (0 until 8).count { (0b10110101 shr it) and 1 == 1 }
                    val l = 0x7FFFFFFF + 1
                    val m = 1L shl 40
                    val n = 255.countOneBits()
                    return "" + a + "," + b + "," + c + "," + d + "," + e + "," + f + "," + g + "," + h + "," + i + "," + k + "," + l + "," + m + "," + n
                }
                """,
            ),
        )
    }

    @Test
    fun `fun interfaces - SAM lambdas, a generic fun interface, varargs of them, composition, an object implementing one, a list of them`() {
        assertEquals(
            samProbe(),
            probe(
                """
                fun interface Transformer {
                    fun apply(x: Int): Int
                }

                fun interface Check<T> {
                    fun test(value: T): Boolean
                }

                fun runAll(x: Int, vararg ts: Transformer): Int = ts.fold(x) { acc, t -> t.apply(acc) }

                fun probe(): String {
                    val double = Transformer { it * 2 }
                    val inc = Transformer { x -> x + 1 }
                    val r = runAll(3, double, inc, double)
                    val isEven = Check<Int> { it % 2 == 0 }
                    val evens = (1..6).filter { isEven.test(it) }
                    val composed = Transformer { double.apply(inc.apply(it)) }
                    val obj =
                        object : Transformer {
                            override fun apply(x: Int): Int = x - 1
                        }
                    return "" + r + evens + composed.apply(4) + obj.apply(10) + listOf(double, inc).map { it.apply(10) }
                }
                """,
            ),
        )
    }

    @Test
    fun `tailrec - a gcd, a deep accumulating sum that must not grow the stack, a while-loop count`() {
        assertEquals(
            tailrecProbe(),
            probe(
                """
                tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

                tailrec fun sumTo(n: Long, acc: Long = 0): Long = if (n == 0L) acc else sumTo(n - 1, acc + n)

                fun collatz(n: Int): Int {
                    var steps = 0
                    var x = n
                    while (x != 1) {
                        x = if (x % 2 == 0) x / 2 else 3 * x + 1
                        steps++
                    }
                    return steps
                }

                fun probe(): String = "" + gcd(1071, 462) + "|" + sumTo(100000) + "|" + collatz(27)
                """,
            ),
        )
    }

    @Test
    fun `labelled returns - return@forEach, return@run with a value, continue@outer, a non-local return from forEach, mapIndexedNotNull`() {
        assertEquals(
            labelsProbe(),
            probe(
                """
                fun localFind(xs: List<Int>): Int {
                    xs.forEach { if (it > 2) return it }
                    return -1
                }

                fun probe(): String {
                    val out = mutableListOf<Int>()
                    listOf(1, 2, 3, 4, 5).forEach {
                        if (it == 3) return@forEach
                        out.add(it)
                    }
                    val found =
                        run {
                            listOf(1, 2, 3).forEach { if (it == 2) return@run "found" }
                            "none"
                        }
                    val names = listOf("a", "bb", "ccc").mapIndexedNotNull { i, s -> if (i == 1) null else s + i }
                    var total = 0
                    outer@ for (i in 1..3) {
                        for (j in 1..3) {
                            if (j == 2) continue@outer
                            total += i * j
                        }
                    }
                    return "" + out + found + names + total + localFind(listOf(1, 5, 7)) + localFind(listOf(1))
                }
                """,
            ),
        )
    }

    @Test
    fun `dispatch on Any - null, Int, Double, String, Boolean, star-projected List, Map and Pair, and else`() {
        assertEquals(
            anytypesProbe(),
            probe(
                """
                fun describeAny(x: Any?): String =
                    when (x) {
                        null -> "null"
                        is Int -> "int" + (x + 1)
                        is Double -> "double" + x
                        is String -> "str" + x.uppercase()
                        is Boolean -> if (x) "yes" else "no"
                        is List<*> -> "list" + x.size
                        is Map<*, *> -> "map" + x.keys
                        is Pair<*, *> -> "pair" + x.first
                        else -> "other"
                    }

                class Opaque

                fun probe(): String =
                    listOf(1, "hi", true, 2.5, listOf(1, 2), mapOf("k" to 1), Pair("p", 1), null, Opaque()).joinToString(",") { describeAny(it) }
                """,
            ),
        )
    }

    @Test
    fun `sequences - generateSequence with a seed and a pair, takeWhile, a lazy map stopping at first, sequenceOf, chunked`() {
        assertEquals(
            sequencesProbe(),
            probe(
                """
                fun probe(): String {
                    val fib = generateSequence(Pair(0, 1)) { Pair(it.second, it.first + it.second) }.map { it.first }.take(10).toList()
                    val powers = generateSequence(1) { it * 2 }.takeWhile { it < 100 }.toList()
                    val seen = mutableListOf<Int>()
                    val firstBig =
                        (1..1000).asSequence().map {
                            seen.add(it)
                            it * it
                        }.first { it > 50 }
                    val seqSum = sequenceOf(1, 2, 3).filter { it != 2 }.sum()
                    val chunks = (1..7).asSequence().chunked(3).map { it.sum() }.toList()
                    return "" + fib + powers + firstBig + seen.size + seqSum + chunks
                }
                """,
            ),
        )
    }

    @Test
    fun `Result - runCatching, getOrDefault, fold, map, isFailure, exceptionOrNull, recover, getOrElse with the exception`() {
        assertEquals(
            resultsProbe(),
            probe(
                """
                fun parse(s: String): Result<Int> = runCatching { s.toInt() }

                fun probe(): String {
                    val ok = parse("12").getOrDefault(0)
                    val bad = parse("x").getOrDefault(-1)
                    val folded = parse("7").fold({ it * 2 }, { -1 })
                    val folded2 = parse("q").fold({ it * 2 }, { -2 })
                    val mapped = parse("5").map { it + 1 }.getOrNull()
                    val failed = parse("z").isFailure
                    val msg = parse("z").exceptionOrNull()?.message
                    val recovered = parse("bad").recover { 0 }.getOrThrow()
                    val chained = runCatching { error("boom") }.getOrElse { e -> e.message ?: "?" }
                    return "" + ok + bad + folded + folded2 + mapped + failed + "|" + msg + "|" + recovered + chained
                }
                """,
            ),
        )
    }

    @Test
    fun `object expressions - one closing over a parameter with private state, an anonymous object with members, a Comparator object`() {
        assertEquals(
            objectsProbe(),
            probe(
                """
                interface Ticker {
                    val count: Int

                    fun next(): Int
                }

                fun makeTicker(start: Int): Ticker =
                    object : Ticker {
                        private var n = start
                        override val count: Int get() = n - start

                        override fun next(): Int {
                            n += 1
                            return n
                        }
                    }

                fun probe(): String {
                    val c1 = makeTicker(10)
                    c1.next()
                    c1.next()
                    val c2 = makeTicker(0)
                    val adder =
                        object {
                            var total = 0

                            fun add(x: Int) {
                                total += x
                            }
                        }
                    adder.add(3)
                    adder.add(4)
                    val byLength =
                        object : Comparator<String> {
                            override fun compare(a: String, b: String): Int = b.length - a.length
                        }
                    val sorted = listOf("a", "ccc", "bb").sortedWith(byLength)
                    return "" + c1.next() + c1.count + c2.next() + "|" + adder.total + "|" + sorted
                }
                """,
            ),
        )
    }

    @Test
    fun `nullable collections - filterNotNull, mapNotNull, firstOrNull and lastOrNull with predicates, orEmpty, ifEmpty, ifBlank, getOrNull, maxOrNull on empty`() {
        assertEquals(
            nullablesProbe(),
            probe(
                """
                fun probe(): String {
                    val xs: List<Int?> = listOf(1, null, 3, null, 5)
                    val nn = xs.filterNotNull()
                    val mapped = listOf("1", "x", "3").mapNotNull { it.toIntOrNull() }
                    val first = xs.firstOrNull { it != null && it > 2 }
                    val none: List<Int>? = null
                    val safeSize = none?.size ?: -1
                    val orEmpty = none.orEmpty().size
                    val filled = emptyList<Int>().ifEmpty { listOf(9) }
                    val total = xs.sumOf { it ?: 0 }
                    val last = xs.lastOrNull { it != null }
                    val maybe: String? = listOf("a", "b").getOrNull(5)
                    val joined = listOf(null, "x", null).joinToString("") { it ?: "_" }
                    val blank = "   ".ifBlank { "blank" }
                    val emptyMax = emptyList<Int>().maxOrNull()
                    return "" + nn + mapped + first + safeSize + orEmpty + filled + total + last + maybe + joined + blank + emptyMax
                }
                """,
            ),
        )
    }

    @Test
    fun `reified classes and interfaces - is T and when is T against a class, an interface, a container and a whole number, as? T, a reified T passed on to another reified call and to filterIsInstance`() {
        assertEquals(
            reifiedClassesProbe(),
            probe(
                """
                interface Named {
                    val label: String
                }

                open class Animal(val legs: Int)

                class Dog : Animal(4), Named {
                    override val label: String get() = "dog"
                }

                class Cat : Animal(4)

                class Robot : Named {
                    override val label: String = "robot"
                }

                inline fun <reified T> countOf(items: List<Any>): Int = items.count { it is T }

                inline fun <reified T> firstOf(items: List<Any>): T? = items.firstOrNull { it is T } as? T

                inline fun <reified T> describe(x: Any): String =
                    when (x) {
                        is T -> "match"
                        is String -> "string"
                        else -> "other"
                    }

                inline fun <reified T> tally(items: List<Any>): String = items.filterIsInstance<T>().size.toString() + countOf<T>(items)

                fun probe(): String {
                    val zoo: List<Any> = listOf(Dog(), Cat(), Robot(), "x", 7, Dog())
                    val a = countOf<Animal>(zoo)
                    val b = countOf<Named>(zoo)
                    val c = countOf<Cat>(zoo)
                    val d = firstOf<Named>(zoo)?.label
                    val e = firstOf<Robot>(listOf(Cat(), 3))?.label ?: "none"
                    val f = describe<Animal>(Cat()) + describe<Animal>("s") + describe<Named>(3)
                    val g = tally<Dog>(zoo) + tally<Named>(zoo)
                    val h = countOf<List<*>>(listOf(listOf(1), mapOf(1 to 2), 1 to 2, "s"))
                    val i = countOf<Pair<*, *>>(listOf(1 to 2, listOf(1, 2)))
                    val j = countOf<Int>(listOf(1, 2.5, "4")) + countOf<Double>(listOf(2.5, "x"))
                    return listOf(a, b, c, d, e, f, g, h, i, j).joinToString(" ")
                }
                """,
            ),
        )
    }

    @Test
    fun `Int bit functions - countOneBits, countLeadingZeroBits, countTrailingZeroBits, takeHighestOneBit, takeLowestOneBit, rotateLeft and rotateRight on negatives, the extremes and every rotate distance`() {
        assertEquals(
            intBitsProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = listOf(0, 1, -1, 255, -8, Int.MIN_VALUE, Int.MAX_VALUE, 0x12345678)
                    val counts = xs.map { "" + it.countOneBits() + "/" + it.countLeadingZeroBits() + "/" + it.countTrailingZeroBits() }
                    val takes = xs.map { "" + it.takeHighestOneBit() + "/" + it.takeLowestOneBit() }
                    val rotations = listOf(0, 4, 31, 32, 36, -4).map { d -> "" + 0x12345678.rotateLeft(d) + "/" + (-8).rotateRight(d) }
                    return counts.joinToString(",") + "|" + takes.joinToString(",") + "|" + rotations.joinToString(",")
                }
                """,
            ),
        )
    }
}
