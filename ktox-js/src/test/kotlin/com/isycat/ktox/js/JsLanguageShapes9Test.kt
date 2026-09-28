package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.properties.Delegates
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The js face of CppLanguageShapes9Test: a ninth set of everyday Kotlin shapes (value classes, strings, ranges, collection builders, exceptions, bounded generics, inheritance, operators, delegates, enums, function values, nullability, loops, numbers, objects and companions, companion extensions, sealed classes, scope builders, interfaces, and the batch's edges), EXECUTED on V8. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class JsLanguageShapes9Test {
    private val tempDir: File = Files.createTempDirectory("ktox-js-shapes9").toFile()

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

    @JvmInline
    private value class Meters(val v: Int)

    @JvmInline
    private value class Label(val text: String)

    private fun describeUnit(x: Any): String =
        when (x) {
            is Meters -> "m" + x.v
            is Label -> "l" + x.text
            else -> "?"
        }

    private fun doubled(m: Meters): Meters = Meters(m.v * 2)

    private fun valueClassesProbe(): String {
        val a = Meters(3)
        val same = a == Meters(3)
        val distinct = setOf(Meters(1), Meters(1), Meters(2)).size
        val lookup = mapOf(Label("k") to 1)[Label("k")]
        val described = listOf<Any>(Meters(5), Label("x"), 2.5).joinToString(",") { describeUnit(it) }
        val notMeters = (2.5 as Any) as? Meters
        val twice = doubled(a).v
        val sum = listOf(Meters(1), Meters(2)).sumOf { it.v }
        return "" + same + distinct + lookup + "|" + described + "|" + notMeters + "|" + twice + sum + Label("z").text.length
    }

    private fun initials(name: String): String = name.split(" ").joinToString("") { it.first().uppercase() }

    private fun stringsProbe(): String {
        val who = "ada lovelace"
        val t = "Hi ${initials(who)}, ${who.length} chars, ${if (who.startsWith("a")) "a-name" else "other"}"
        val esc = "tab\there \"q\" \$x back\\slash"
        val limited = "a,b,c,d".split(",", limit = 2)
        val lines = "one\ntwo\n\nfour".lines()
        val chunks = "abcdefg".chunked(3)
        val windows = "abcd".windowed(2)
        val rev = "stressed".reversed()
        val vowels = "education".filter { it in "aeiou" }
        val count = "banana".count { it == 'a' }
        val rep = "ab".repeat(3)
        val hex = "%x|%5s|%-4s|%03d".format(255, "r", "l", 7)
        val chars = "xyz".toCharArray().joinToString("-")
        return t + "|" + esc + "|" + limited + lines + chunks + windows + "|" + rev + vowels + count + rep + "|" + hex + "|" + chars
    }

    private fun rangesProbe(): String {
        val down = (10 downTo 1 step 3).toList()
        val up = (0 until 10 step 4).toList()
        val rev = (1..4).reversed().toList()
        val inD = 1.5 in 1.0..2.0
        val outD = 2.5 in 1.0..2.0
        val inC = 'q' in 'a'..'z'
        val sum = (1..100).sum()
        val prog = 1..10 step 4
        val firstLast = "" + prog.first + prog.last
        val empty = (5..1).isEmpty()
        val count = (1..20).count { it % 3 == 0 }
        val longIn = 5_000_000_000L in 1L..10_000_000_000L
        val charList = ('a'..'e' step 2).joinToString("")
        return "" + down + up + rev + "|" + inD + outD + inC + "|" + sum + firstLast + empty + count + longIn + charList
    }

    private fun buildersProbe(): String {
        val built =
            buildList {
                add(1)
                addAll(listOf(2, 3))
                add(0, 0)
            }
        val m =
            buildMap {
                put("a", 1)
                put("b", 2)
                putIfAbsent("a", 9)
            }
        val counts = "mississippi".groupingBy { it }.eachCount()
        val assoc = listOf("x" to 1, "y" to 2).associate { (k, v) -> v to k }
        val flat = listOf(listOf(1, 2), listOf(3)).flatMap { it.map { n -> n * 10 } }
        val zipped = listOf(1, 2, 3).zip(listOf(10, 20)) { a, b -> a + b }
        val windows = (1..5).toList().windowed(2, 2, partialWindows = true)
        val chunkSums = (1..7).toList().chunked(3) { it.sum() }
        val cache = mutableMapOf<String, Int>()
        val g1 = cache.getOrPut("k") { 7 }
        val g2 = cache.getOrPut("k") { 8 }
        val nums = mutableListOf(1, 2, 3, 4, 5, 6)
        nums.removeAll { it % 2 == 0 }
        val keep = mutableListOf(1, 2, 3, 4)
        keep.retainAll(listOf(2, 4, 6))
        val idx = listOf("a", "b", "c")
        val found = listOf(1, 3, 5, 7, 9).binarySearch(7)
        return "" + built + m + counts + assoc + "|" + flat + zipped + windows + chunkSums + "|" + g1 + g2 + nums + keep + idx.indices + idx.lastIndex + found
    }

    private class ValidationError(message: String, cause: Throwable? = null) : Exception(message, cause)

    private fun parsePositive(s: String): Int {
        val n = s.toIntOrNull() ?: throw ValidationError("not a number: " + s)
        if (n <= 0) throw ValidationError("not positive: " + n, IllegalArgumentException("sign"))
        return n
    }

    private fun exceptionsProbe(): String {
        val log = mutableListOf<String>()
        val a =
            try {
                parsePositive("12")
            } catch (e: ValidationError) {
                -1
            }
        val b =
            try {
                parsePositive("x")
            } catch (e: ValidationError) {
                log.add(e.message ?: "?")
                -2
            }
        val c =
            try {
                parsePositive("-3")
            } catch (e: ValidationError) {
                log.add(e.cause?.message ?: "none")
                -3
            } finally {
                log.add("finally")
            }
        val nested =
            try {
                try {
                    error("inner")
                } catch (e: IllegalStateException) {
                    throw RuntimeException("outer:" + e.message)
                }
            } catch (e: RuntimeException) {
                e.message
            }
        val r = runCatching { require(false) { "req" } }.exceptionOrNull()?.message
        val k = runCatching { check(1 > 2) { "chk" } }.onFailure { log.add("failed") }.isFailure
        val typed =
            try {
                listOf(1).elementAt(5)
                "no"
            } catch (e: IndexOutOfBoundsException) {
                "ioobe"
            }
        return "" + a + b + c + "|" + nested + r + k + typed + "|" + log
    }

    private fun <T : Comparable<T>> largest(items: List<T>): T? {
        var best: T? = null
        for (item in items) {
            val b = best
            if (b == null || item > b) best = item
        }
        return best
    }

    private class Box<T>(val value: T) {
        fun <R> map(f: (T) -> R): Box<R> = Box(f(value))

        companion object {
            fun <T> of(v: T): Box<T> = Box(v)
        }
    }

    private fun countAll(items: List<*>): Int = items.size

    private fun <T> T?.orDefault(d: T): T = this ?: d

    private fun boundedGenericsProbe(): String {
        val l1 = largest(listOf(3, 9, 2))
        val l2 = largest(listOf("pear", "apple", "zoo"))
        val l3 = largest(emptyList<Int>())
        val b = Box.of(21).map { it * 2 }.map { "v" + it }
        val star = countAll(listOf(1, "a", null))
        val n: String? = null
        val d = n.orDefault("dflt") + "x".orDefault("y")
        return "" + l1 + l2 + l3 + "|" + b.value + star + d
    }

    private interface Greeter {
        fun name(): String

        fun greet(): String = "hello " + name()
    }

    private abstract class Base(val id: Int) {
        open fun describe(): String = "base" + id

        protected fun tag(): String = "#" + id
    }

    private open class Middle(id: Int) : Base(id), Greeter {
        override fun describe(): String = "middle(" + super.describe() + ")"

        override fun name(): String = "m" + id

        open val kind: String get() = "mid"
    }

    private class Leaf(id: Int) : Middle(id) {
        override fun describe(): String = "leaf[" + super.describe() + "]" + tag()

        override fun greet(): String = super<Middle>.greet() + "!"

        override val kind: String get() = "leaf:" + super.kind
    }

    private fun inheritanceProbe(): String {
        val l = Leaf(7)
        val asBase: Base = l
        val asGreeter: Greeter = l
        return l.describe() + "|" + asBase.describe() + "|" + asGreeter.greet() + "|" + l.kind + "|" + Middle(2).greet()
    }

    private class Grid(val w: Int, val h: Int) {
        private val cells = IntArray(w * h)

        operator fun get(x: Int, y: Int): Int = cells[y * w + x]

        operator fun set(x: Int, y: Int, v: Int) {
            cells[y * w + x] = v
        }

        operator fun contains(v: Int): Boolean = cells.contains(v)

        operator fun invoke(): Int = cells.sum()
    }

    private class Money(val cents: Int) : Comparable<Money> {
        operator fun plus(o: Money): Money = Money(cents + o.cents)

        operator fun unaryMinus(): Money = Money(-cents)

        operator fun inc(): Money = Money(cents + 1)

        override fun compareTo(other: Money): Int = cents.compareTo(other.cents)

        operator fun component1(): Int = cents / 100

        operator fun component2(): Int = cents % 100

        override fun toString(): String = "$" + (cents / 100) + "." + (cents % 100)
    }

    private class Tally {
        var total = 0

        operator fun plusAssign(n: Int) {
            total += n
        }
    }

    private fun operatorsProbe(): String {
        val g = Grid(3, 2)
        g[1, 1] = 5
        g[2, 0] = 4
        val has = 5 in g
        val sum = g()
        var m = Money(250)
        m++
        val neg = -m
        val bigger = Money(100) < Money(200)
        val (d, c) = Money(1234)
        val t = Tally()
        t += 3
        t += 4
        return "" + g[1, 1] + has + sum + "|" + m + neg.cents + bigger + d + c + "|" + t.total + (Money(5) + Money(7)).cents
    }

    private class Clamped(private val max: Int) : ReadWriteProperty<Any?, Int> {
        private var value = 0

        override fun getValue(thisRef: Any?, property: KProperty<*>): Int = value

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
            this.value = if (value > max) max else value
        }
    }

    private class Settings(map: Map<String, Any?>) {
        val theme: String by map
        val size: Int by map
    }

    private class Tracker {
        val changes = mutableListOf<String>()
        var level: Int by Delegates.observable(1) { _, old, new -> changes.add("" + old + ">" + new) }
        var positive: Int by Delegates.vetoable(1) { _, _, new -> new > 0 }
        var capped: Int by Clamped(10)
    }

    private fun delegatesProbe(): String {
        val t = Tracker()
        t.level = 2
        t.level = 5
        t.positive = -4
        t.positive = 3
        t.capped = 50
        val s = Settings(mapOf("theme" to "dark", "size" to 12))
        var computed = 0
        val lazyValue by lazy {
            computed++
            "L"
        }
        val first = lazyValue + lazyValue
        return "" + t.changes + t.level + t.positive + t.capped + "|" + s.theme + s.size + "|" + first + computed
    }

    private enum class Planet(val mass: Double, val radius: Double) {
        MERCURY(3.303e23, 2.4397e6),
        EARTH(5.976e24, 6.37814e6),
        ;

        val gravity: Double get() = 6.67300E-11 * mass / (radius * radius)

        companion object {
            fun heaviest(): Planet = entries.maxByOrNull { it.mass }!!
        }
    }

    private enum class Op {
        ADD {
            override fun apply(a: Int, b: Int): Int = a + b
        },
        MUL {
            override fun apply(a: Int, b: Int): Int = a * b
        },
        ;

        abstract fun apply(a: Int, b: Int): Int
    }

    private fun enumsProbe(): String {
        val g = (Planet.EARTH.gravity * 100).toInt()
        val h = Planet.heaviest()
        val names = Planet.entries.joinToString(",") { it.name.lowercase() }
        val byName = Planet.valueOf("MERCURY").ordinal
        val generic = enumValueOf<Op>("MUL").apply(6, 7)
        val ops = Op.entries.map { it.apply(3, 4) }
        val cmp = Op.ADD < Op.MUL
        val w =
            when (h) {
                Planet.MERCURY -> "small"
                Planet.EARTH -> "home"
            }
        return "" + g + h + names + byName + generic + ops + cmp + w
    }

    private data class Pt(val x: Int, val y: Int)

    private fun counter(): () -> Int {
        var n = 0
        return { ++n }
    }

    private fun adder(a: Int): (Int) -> Int = { b -> a + b }

    private fun curry(f: (Int, Int) -> Int): (Int) -> (Int) -> Int = { a -> { b -> f(a, b) } }

    private fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

    private fun functionValuesProbe(): String {
        val make = ::Pt
        val p = make(1, 2)
        val c = counter()
        c()
        c()
        val third = c()
        val add5 = adder(5)
        val mul = curry { a, b -> a * b }
        val s =
            build {
                append("x")
                append(3)
            }
        val kept = 10.takeIf { it > 5 }
        val dropped = 10.takeUnless { it > 5 }
        val chain = "abc".let { it.uppercase() }.also { }.run { length }
        val pts = listOf(1, 2).map { Pt(it, it * it) }
        return "" + p + third + add5(10) + mul(6)(7) + s + kept + dropped + chain + pts
    }

    private class Node(val value: Int, val next: Node?)

    private fun depth(n: Node?): Int = n?.next?.let { 1 + depth(it) } ?: 0

    private fun nullabilityProbe(): String {
        val chain = Node(1, Node(2, Node(3, null)))
        val third = chain.next?.next?.value
        val missing = chain.next?.next?.next?.value
        val d = depth(chain)
        val npe =
            try {
                missing!!
                "no"
            } catch (e: NullPointerException) {
                "npe"
            }
        val req =
            try {
                requireNotNull(missing) { "needed" }
                "no"
            } catch (e: IllegalArgumentException) {
                e.message
            }
        val chk =
            try {
                checkNotNull(missing)
                "no"
            } catch (e: IllegalStateException) {
                "chk"
            }
        val flag: Boolean? = null
        val t = flag == true
        val f = flag != false
        val any: Any? = "str"
        val len = (any as? String)?.length ?: -1
        val num = (any as? Int)?.plus(1) ?: -1
        val fallback = missing ?: run { "ran" }
        return "" + third + missing + d + npe + req + chk + t + f + len + num + fallback
    }

    private fun loopsProbe(): String {
        val found = StringBuilder()
        outer@ for (i in 1..4) {
            for (j in 1..4) {
                if (i * j == 6) {
                    found.append("" + i + j)
                    break@outer
                }
            }
        }
        var k = 0
        do {
            k += 3
        } while (k < 10)
        var reps = 0
        repeat(4) { reps += it }
        val indexed = StringBuilder()
        listOf("a", "b").forEachIndexed { i, s -> indexed.append(s + i) }
        val wi = listOf("x", "y").withIndex().joinToString(",") { (i, v) -> v + i }
        val entries = StringBuilder()
        for ((key, value) in mapOf("p" to 1, "q" to 2)) entries.append(key + value)
        val chars = StringBuilder()
        for (ch in "hey") chars.append(ch.uppercaseChar())
        val stepped = StringBuilder()
        for (i in 0 until 10 step 3) stepped.append(i)
        var a = 0
        var b = 10
        while (a < b && b - a > 2) {
            a += 2
            b -= 1
        }
        return "" + found + "|" + k + reps + indexed + wi + entries + chars + stepped + "|" + a + b
    }

    private fun numbersProbe(): String {
        val over = 100_000 * 100_000
        val longMul = 100_000L * 100_000L
        val negMod = -7 % 3
        val fdiv = (-7).floorDiv(2)
        val m = (-7).mod(3)
        val clamp = 15.coerceIn(0, 10)
        val r = 2.5.roundToInt()
        val r2 = (-2.5).roundToInt()
        val a = abs(-9)
        val p = 2.0.pow(10).toInt()
        val h = hypot(3.0, 4.0)
        val b = 300.toByte()
        val s = 70000.toShort()
        val c = 'A' + 2
        val code = 'z'.code
        val back = 98.toChar()
        val trunc = (-3.9).toInt()
        return "" + over + "|" + longMul + "|" + negMod + fdiv + m + clamp + r + r2 + a + p + h + "|" + b + s + c + code + back + trunc
    }

    private interface Shape {
        fun area(): Double
    }

    private object UnitSquare : Shape {
        var measured = 0

        override fun area(): Double {
            measured++
            return 1.0
        }
    }

    private class Registry {
        companion object {
            const val PREFIX = "id-"
            private var next = 0

            fun issue(): String = PREFIX + (next++)
        }

        object Defaults {
            val size = 3
        }
    }

    private fun objectsCompanionsProbe(): String {
        val shapes: List<Shape> = listOf(UnitSquare, UnitSquare)
        val total = shapes.sumOf { it.area() }
        val ids = listOf(Registry.issue(), Registry.issue())
        return "" + total + UnitSquare.measured + ids + Registry.Defaults.size + Registry.PREFIX
    }

    private class Counter {
        companion object {
            var created = 0
        }
    }

    private fun Counter.Companion.bump(): Int {
        created++
        return created
    }

    private fun Counter.Companion.describe(): String = "made " + created

    private fun companionExtensionsProbe(): String {
        Counter.bump()
        Counter.bump()
        return Counter.describe() + "|" + Counter.bump()
    }

    private enum class Dir { N, E, S, W }

    private var sideCalls = 0

    private fun side(): Int {
        sideCalls++
        return 5
    }

    private fun batchEdgesProbe(): String {
        val present: Int? = 3
        val a = present ?: side()
        val absent: Int? = null
        val b = absent ?: side()
        val cause = IllegalStateException("outer", IllegalArgumentException("inner")).cause?.message
        val found = listOf(1, 3, 5, 7).binarySearch { it.compareTo(5) }
        val missing = listOf(1, 3, 5, 7).binarySearch(4)
        val dirs = enumValues<Dir>().joinToString("")
        val set =
            buildSet {
                add(2)
                add(1)
                add(2)
            }
        val m = mutableMapOf("a" to 1)
        m += "b" to 2
        m += mapOf("c" to 3)
        m -= "a"
        val xs = mutableListOf(1, 2, 3, 4)
        xs -= 2
        xs -= listOf(3)
        xs += listOf(9, 8)
        val ranges = "" + (1..4) + " " + (10 downTo 1 step 3) + " " + (0 until 3) + " " + ('a'..'c') + " " + (1..10 step 4)
        val empty = (5..1).toString()
        return "" + a + b + sideCalls + "|" + cause + found + missing + dirs + set + "|" + m + xs + "|" + ranges + "|" + empty
    }

    private sealed class Expr {
        data class Num(val v: Int) : Expr()

        data class Add(val l: Expr, val r: Expr) : Expr()

        data class Mul(val l: Expr, val r: Expr) : Expr()

        object Zero : Expr()
    }

    private fun eval(e: Expr): Int =
        when (e) {
            is Expr.Num -> e.v
            is Expr.Add -> eval(e.l) + eval(e.r)
            is Expr.Mul -> eval(e.l) * eval(e.r)
            Expr.Zero -> 0
        }

    private fun show(e: Expr): String =
        when (e) {
            is Expr.Num -> "" + e.v
            is Expr.Add -> "(" + show(e.l) + "+" + show(e.r) + ")"
            is Expr.Mul -> show(e.l) + "*" + show(e.r)
            Expr.Zero -> "0"
        }

    private fun sealedClassesProbe(): String {
        val e = Expr.Add(Expr.Num(2), Expr.Mul(Expr.Num(3), Expr.Num(4)))
        val copy = e.copy(r = Expr.Zero)
        val (left, right) = e
        val set = setOf(Expr.Num(1), Expr.Num(1), Expr.Num(2)).size
        return "" + eval(e) + show(e) + "|" + eval(copy) + show(copy) + "|" + left + (right is Expr.Mul) + set + (Expr.Num(5) == Expr.Num(5))
    }

    private class Config {
        var host = "localhost"
        var port = 80
        val tags = mutableListOf<String>()

        override fun toString(): String = host + ":" + port + tags
    }

    private fun scopeBuildersProbe(): String {
        val cfg =
            Config().apply {
                host = "example.org"
                port = 8080
                tags += "a"
            }
        val summary = with(cfg) { host.length + port }
        val maybe: Config? = null
        val r = maybe?.run { port } ?: -1
        val seen = mutableListOf<String>()
        val v = "value".also { seen.add(it) }.length
        val s =
            buildString {
                append("[")
                listOf(1, 2, 3).joinTo(this, separator = ";")
                append("]")
            }
        val sb = StringBuilder("x")
        listOf("p", "q").joinTo(sb, prefix = "<", postfix = ">")
        return "" + cfg + summary + r + seen + v + s + sb
    }

    private interface Named {
        val name: String
        val display: String get() = "<" + name + ">"
    }

    private interface Repo<T> {
        fun all(): List<T>

        fun count(): Int = all().size
    }

    private interface Entity : Named {
        val id: Int
    }

    private class User(override val id: Int, override val name: String) : Entity

    private class UserRepo : Repo<User> {
        override fun all(): List<User> = listOf(User(1, "ann"), User(2, "bob"))
    }

    private class NameRepo : Repo<String> {
        override fun all(): List<String> = listOf("x")
    }

    private fun describeAny(x: Any): String =
        (if (x is Entity) "E" + x.id else "") + (if (x is Named) x.display else "") + (if (x is Repo<*>) "R" + x.count() else "")

    private fun interfacesProbe(): String {
        val repo = UserRepo()
        val names = repo.all().joinToString(",") { it.display }
        return names + "|" + repo.count() + NameRepo().count() + "|" + describeAny(User(9, "z")) + describeAny(repo) + describeAny("s")
    }

    @Test
    fun `value classes - is and as? on an Any, a when over value classes, equality, a set and a map key, a function over one`() {
        assertEquals(
            valueClassesProbe(),
            probe(
                """
                @JvmInline
                value class Meters(val v: Int)

                @JvmInline
                value class Label(val text: String)

                fun describeUnit(x: Any): String =
                    when (x) {
                        is Meters -> "m" + x.v
                        is Label -> "l" + x.text
                        else -> "?"
                    }

                fun doubled(m: Meters): Meters = Meters(m.v * 2)

                fun probe(): String {
                    val a = Meters(3)
                    val same = a == Meters(3)
                    val distinct = setOf(Meters(1), Meters(1), Meters(2)).size
                    val lookup = mapOf(Label("k") to 1)[Label("k")]
                    val described = listOf<Any>(Meters(5), Label("x"), 2.5).joinToString(",") { describeUnit(it) }
                    val notMeters = (2.5 as Any) as? Meters
                    val twice = doubled(a).v
                    val sum = listOf(Meters(1), Meters(2)).sumOf { it.v }
                    return "" + same + distinct + lookup + "|" + described + "|" + notMeters + "|" + twice + sum + Label("z").text.length
                }
                """,
            ),
        )
    }

    @Test
    fun `strings - nested templates, escapes, split with a limit, lines, chunked and windowed, reversed, filter, count, repeat, format with %x and widths, toCharArray`() {
        assertEquals(
            stringsProbe(),
            probe(
                """
                fun initials(name: String): String = name.split(" ").joinToString("") { it.first().uppercase() }

                fun probe(): String {
                    val who = "ada lovelace"
                    val t = "Hi ${'$'}{initials(who)}, ${'$'}{who.length} chars, ${'$'}{if (who.startsWith("a")) "a-name" else "other"}"
                    val esc = "tab\there \"q\" \${'$'}x back\\slash"
                    val limited = "a,b,c,d".split(",", limit = 2)
                    val lines = "one\ntwo\n\nfour".lines()
                    val chunks = "abcdefg".chunked(3)
                    val windows = "abcd".windowed(2)
                    val rev = "stressed".reversed()
                    val vowels = "education".filter { it in "aeiou" }
                    val count = "banana".count { it == 'a' }
                    val rep = "ab".repeat(3)
                    val hex = "%x|%5s|%-4s|%03d".format(255, "r", "l", 7)
                    val chars = "xyz".toCharArray().joinToString("-")
                    return t + "|" + esc + "|" + limited + lines + chunks + windows + "|" + rev + vowels + count + rep + "|" + hex + "|" + chars
                }
                """,
            ),
        )
    }

    @Test
    fun `ranges and progressions - downTo with step, until with step, reversed, a Double range, a Char range, sum, a progression's first and last, empty ranges, Long ranges, stepped Char ranges`() {
        assertEquals(
            rangesProbe(),
            probe(
                """
                fun probe(): String {
                    val down = (10 downTo 1 step 3).toList()
                    val up = (0 until 10 step 4).toList()
                    val rev = (1..4).reversed().toList()
                    val inD = 1.5 in 1.0..2.0
                    val outD = 2.5 in 1.0..2.0
                    val inC = 'q' in 'a'..'z'
                    val sum = (1..100).sum()
                    val prog = 1..10 step 4
                    val firstLast = "" + prog.first + prog.last
                    val empty = (5..1).isEmpty()
                    val count = (1..20).count { it % 3 == 0 }
                    val longIn = 5_000_000_000L in 1L..10_000_000_000L
                    val charList = ('a'..'e' step 2).joinToString("")
                    return "" + down + up + rev + "|" + inD + outD + inC + "|" + sum + firstLast + empty + count + longIn + charList
                }
                """,
            ),
        )
    }

    @Test
    fun `collection builders and grouping - buildList, buildMap, groupingBy eachCount, associate, flatMap, zip with a transform, windowed with partial windows, chunked with a transform, getOrPut, removeAll, retainAll, indices, lastIndex, binarySearch`() {
        assertEquals(
            buildersProbe(),
            probe(
                """
                fun probe(): String {
                    val built =
                        buildList {
                            add(1)
                            addAll(listOf(2, 3))
                            add(0, 0)
                        }
                    val m =
                        buildMap {
                            put("a", 1)
                            put("b", 2)
                            putIfAbsent("a", 9)
                        }
                    val counts = "mississippi".groupingBy { it }.eachCount()
                    val assoc = listOf("x" to 1, "y" to 2).associate { (k, v) -> v to k }
                    val flat = listOf(listOf(1, 2), listOf(3)).flatMap { it.map { n -> n * 10 } }
                    val zipped = listOf(1, 2, 3).zip(listOf(10, 20)) { a, b -> a + b }
                    val windows = (1..5).toList().windowed(2, 2, partialWindows = true)
                    val chunkSums = (1..7).toList().chunked(3) { it.sum() }
                    val cache = mutableMapOf<String, Int>()
                    val g1 = cache.getOrPut("k") { 7 }
                    val g2 = cache.getOrPut("k") { 8 }
                    val nums = mutableListOf(1, 2, 3, 4, 5, 6)
                    nums.removeAll { it % 2 == 0 }
                    val keep = mutableListOf(1, 2, 3, 4)
                    keep.retainAll(listOf(2, 4, 6))
                    val idx = listOf("a", "b", "c")
                    val found = listOf(1, 3, 5, 7, 9).binarySearch(7)
                    return "" + built + m + counts + assoc + "|" + flat + zipped + windows + chunkSums + "|" + g1 + g2 + nums + keep + idx.indices + idx.lastIndex + found
                }
                """,
            ),
        )
    }

    @Test
    fun `exceptions - a custom exception with a cause, try as an expression, finally, a rethrow from a nested catch, require and check through runCatching, onFailure, a typed catch`() {
        assertEquals(
            exceptionsProbe(),
            probe(
                """
                class ValidationError(message: String, cause: Throwable? = null) : Exception(message, cause)

                fun parsePositive(s: String): Int {
                    val n = s.toIntOrNull() ?: throw ValidationError("not a number: " + s)
                    if (n <= 0) throw ValidationError("not positive: " + n, IllegalArgumentException("sign"))
                    return n
                }

                fun probe(): String {
                    val log = mutableListOf<String>()
                    val a =
                        try {
                            parsePositive("12")
                        } catch (e: ValidationError) {
                            -1
                        }
                    val b =
                        try {
                            parsePositive("x")
                        } catch (e: ValidationError) {
                            log.add(e.message ?: "?")
                            -2
                        }
                    val c =
                        try {
                            parsePositive("-3")
                        } catch (e: ValidationError) {
                            log.add(e.cause?.message ?: "none")
                            -3
                        } finally {
                            log.add("finally")
                        }
                    val nested =
                        try {
                            try {
                                error("inner")
                            } catch (e: IllegalStateException) {
                                throw RuntimeException("outer:" + e.message)
                            }
                        } catch (e: RuntimeException) {
                            e.message
                        }
                    val r = runCatching { require(false) { "req" } }.exceptionOrNull()?.message
                    val k = runCatching { check(1 > 2) { "chk" } }.onFailure { log.add("failed") }.isFailure
                    val typed =
                        try {
                            listOf(1).elementAt(5)
                            "no"
                        } catch (e: IndexOutOfBoundsException) {
                            "ioobe"
                        }
                    return "" + a + b + c + "|" + nested + r + k + typed + "|" + log
                }
                """,
            ),
        )
    }

    @Test
    fun `bounded generics - a Comparable upper bound, a generic class with a companion factory and map, star projections, an extension on a nullable T`() {
        assertEquals(
            boundedGenericsProbe(),
            probe(
                """
                fun <T : Comparable<T>> largest(items: List<T>): T? {
                    var best: T? = null
                    for (item in items) {
                        val b = best
                        if (b == null || item > b) best = item
                    }
                    return best
                }

                class Box<T>(val value: T) {
                    fun <R> map(f: (T) -> R): Box<R> = Box(f(value))

                    companion object {
                        fun <T> of(v: T): Box<T> = Box(v)
                    }
                }

                fun countAll(items: List<*>): Int = items.size

                fun <T> T?.orDefault(d: T): T = this ?: d

                fun probe(): String {
                    val l1 = largest(listOf(3, 9, 2))
                    val l2 = largest(listOf("pear", "apple", "zoo"))
                    val l3 = largest(emptyList<Int>())
                    val b = Box.of(21).map { it * 2 }.map { "v" + it }
                    val star = countAll(listOf(1, "a", null))
                    val n: String? = null
                    val d = n.orDefault("dflt") + "x".orDefault("y")
                    return "" + l1 + l2 + l3 + "|" + b.value + star + d
                }
                """,
            ),
        )
    }

    @Test
    fun `inheritance - multi-level super calls, an abstract class's constructor, a super call qualified by the superclass reaching an interface default, protected members, an open property's super getter`() {
        assertEquals(
            inheritanceProbe(),
            probe(
                """
                interface Greeter {
                    fun name(): String

                    fun greet(): String = "hello " + name()
                }

                abstract class Base(val id: Int) {
                    open fun describe(): String = "base" + id

                    protected fun tag(): String = "#" + id
                }

                open class Middle(id: Int) : Base(id), Greeter {
                    override fun describe(): String = "middle(" + super.describe() + ")"

                    override fun name(): String = "m" + id

                    open val kind: String get() = "mid"
                }

                class Leaf(id: Int) : Middle(id) {
                    override fun describe(): String = "leaf[" + super.describe() + "]" + tag()

                    override fun greet(): String = super<Middle>.greet() + "!"

                    override val kind: String get() = "leaf:" + super.kind
                }

                fun probe(): String {
                    val l = Leaf(7)
                    val asBase: Base = l
                    val asGreeter: Greeter = l
                    return l.describe() + "|" + asBase.describe() + "|" + asGreeter.greet() + "|" + l.kind + "|" + Middle(2).greet()
                }
                """,
            ),
        )
    }

    @Test
    fun `operator overloading - get and set with two indices, contains, invoke, plus, unaryMinus, inc, compareTo, componentN on a class, plusAssign`() {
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

                    operator fun invoke(): Int = cells.sum()
                }

                class Money(val cents: Int) : Comparable<Money> {
                    operator fun plus(o: Money): Money = Money(cents + o.cents)

                    operator fun unaryMinus(): Money = Money(-cents)

                    operator fun inc(): Money = Money(cents + 1)

                    override fun compareTo(other: Money): Int = cents.compareTo(other.cents)

                    operator fun component1(): Int = cents / 100

                    operator fun component2(): Int = cents % 100

                    override fun toString(): String = "${'$'}" + (cents / 100) + "." + (cents % 100)
                }

                class Tally {
                    var total = 0

                    operator fun plusAssign(n: Int) {
                        total += n
                    }
                }

                fun probe(): String {
                    val g = Grid(3, 2)
                    g[1, 1] = 5
                    g[2, 0] = 4
                    val has = 5 in g
                    val sum = g()
                    var m = Money(250)
                    m++
                    val neg = -m
                    val bigger = Money(100) < Money(200)
                    val (d, c) = Money(1234)
                    val t = Tally()
                    t += 3
                    t += 4
                    return "" + g[1, 1] + has + sum + "|" + m + neg.cents + bigger + d + c + "|" + t.total + (Money(5) + Money(7)).cents
                }
                """,
            ),
        )
    }

    @Test
    fun `property delegates - observable, vetoable, a custom ReadWriteProperty, by map, a local by lazy counted`() {
        assertEquals(
            delegatesProbe(),
            probe(
                """
                import kotlin.properties.Delegates
                import kotlin.properties.ReadWriteProperty
                import kotlin.reflect.KProperty

                class Clamped(private val max: Int) : ReadWriteProperty<Any?, Int> {
                    private var value = 0

                    override fun getValue(thisRef: Any?, property: KProperty<*>): Int = value

                    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
                        this.value = if (value > max) max else value
                    }
                }

                class Settings(map: Map<String, Any?>) {
                    val theme: String by map
                    val size: Int by map
                }

                class Tracker {
                    val changes = mutableListOf<String>()
                    var level: Int by Delegates.observable(1) { _, old, new -> changes.add("" + old + ">" + new) }
                    var positive: Int by Delegates.vetoable(1) { _, _, new -> new > 0 }
                    var capped: Int by Clamped(10)
                }

                fun probe(): String {
                    val t = Tracker()
                    t.level = 2
                    t.level = 5
                    t.positive = -4
                    t.positive = 3
                    t.capped = 50
                    val s = Settings(mapOf("theme" to "dark", "size" to 12))
                    var computed = 0
                    val lazyValue by lazy {
                        computed++
                        "L"
                    }
                    val first = lazyValue + lazyValue
                    return "" + t.changes + t.level + t.positive + t.capped + "|" + s.theme + s.size + "|" + first + computed
                }
                """,
            ),
        )
    }

    @Test
    fun `enums - constructor properties with a computed getter, a companion over entries, entry bodies overriding an abstract member, valueOf, enumValueOf, ordinal comparison, an exhaustive when`() {
        assertEquals(
            enumsProbe(),
            probe(
                """
                enum class Planet(val mass: Double, val radius: Double) {
                    MERCURY(3.303e23, 2.4397e6),
                    EARTH(5.976e24, 6.37814e6),
                    ;

                    val gravity: Double get() = 6.67300E-11 * mass / (radius * radius)

                    companion object {
                        fun heaviest(): Planet = entries.maxByOrNull { it.mass }!!
                    }
                }

                enum class Op {
                    ADD {
                        override fun apply(a: Int, b: Int): Int = a + b
                    },
                    MUL {
                        override fun apply(a: Int, b: Int): Int = a * b
                    },
                    ;

                    abstract fun apply(a: Int, b: Int): Int
                }

                fun probe(): String {
                    val g = (Planet.EARTH.gravity * 100).toInt()
                    val h = Planet.heaviest()
                    val names = Planet.entries.joinToString(",") { it.name.lowercase() }
                    val byName = Planet.valueOf("MERCURY").ordinal
                    val generic = enumValueOf<Op>("MUL").apply(6, 7)
                    val ops = Op.entries.map { it.apply(3, 4) }
                    val cmp = Op.ADD < Op.MUL
                    val w =
                        when (h) {
                            Planet.MERCURY -> "small"
                            Planet.EARTH -> "home"
                        }
                    return "" + g + h + names + byName + generic + ops + cmp + w
                }
                """,
            ),
        )
    }

    @Test
    fun `function values - a constructor reference, a closure over a counter, functions returning functions, currying, a receiver-typed builder, takeIf and takeUnless, let also run chains`() {
        assertEquals(
            functionValuesProbe(),
            probe(
                """
                data class Pt(val x: Int, val y: Int)

                fun counter(): () -> Int {
                    var n = 0
                    return { ++n }
                }

                fun adder(a: Int): (Int) -> Int = { b -> a + b }

                fun curry(f: (Int, Int) -> Int): (Int) -> (Int) -> Int = { a -> { b -> f(a, b) } }

                fun build(block: StringBuilder.() -> Unit): String = StringBuilder().apply(block).toString()

                fun probe(): String {
                    val make = ::Pt
                    val p = make(1, 2)
                    val c = counter()
                    c()
                    c()
                    val third = c()
                    val add5 = adder(5)
                    val mul = curry { a, b -> a * b }
                    val s =
                        build {
                            append("x")
                            append(3)
                        }
                    val kept = 10.takeIf { it > 5 }
                    val dropped = 10.takeUnless { it > 5 }
                    val chain = "abc".let { it.uppercase() }.also { }.run { length }
                    val pts = listOf(1, 2).map { Pt(it, it * it) }
                    return "" + p + third + add5(10) + mul(6)(7) + s + kept + dropped + chain + pts
                }
                """,
            ),
        )
    }

    @Test
    fun `nullability - safe-call chains, let with elvis, !! throwing NPE, requireNotNull, checkNotNull, a nullable Boolean against true and false, safe casts, elvis with run`() {
        assertEquals(
            nullabilityProbe(),
            probe(
                """
                class Node(val value: Int, val next: Node?)

                fun depth(n: Node?): Int = n?.next?.let { 1 + depth(it) } ?: 0

                fun probe(): String {
                    val chain = Node(1, Node(2, Node(3, null)))
                    val third = chain.next?.next?.value
                    val missing = chain.next?.next?.next?.value
                    val d = depth(chain)
                    val npe =
                        try {
                            missing!!
                            "no"
                        } catch (e: NullPointerException) {
                            "npe"
                        }
                    val req =
                        try {
                            requireNotNull(missing) { "needed" }
                            "no"
                        } catch (e: IllegalArgumentException) {
                            e.message
                        }
                    val chk =
                        try {
                            checkNotNull(missing)
                            "no"
                        } catch (e: IllegalStateException) {
                            "chk"
                        }
                    val flag: Boolean? = null
                    val t = flag == true
                    val f = flag != false
                    val any: Any? = "str"
                    val len = (any as? String)?.length ?: -1
                    val num = (any as? Int)?.plus(1) ?: -1
                    val fallback = missing ?: run { "ran" }
                    return "" + third + missing + d + npe + req + chk + t + f + len + num + fallback
                }
                """,
            ),
        )
    }

    @Test
    fun `loops - a labelled break out of nested fors, do-while, repeat, forEachIndexed, withIndex destructured, map entries destructured, a String's chars, until with step, a compound while condition`() {
        assertEquals(
            loopsProbe(),
            probe(
                """
                fun probe(): String {
                    val found = StringBuilder()
                    outer@ for (i in 1..4) {
                        for (j in 1..4) {
                            if (i * j == 6) {
                                found.append("" + i + j)
                                break@outer
                            }
                        }
                    }
                    var k = 0
                    do {
                        k += 3
                    } while (k < 10)
                    var reps = 0
                    repeat(4) { reps += it }
                    val indexed = StringBuilder()
                    listOf("a", "b").forEachIndexed { i, s -> indexed.append(s + i) }
                    val wi = listOf("x", "y").withIndex().joinToString(",") { (i, v) -> v + i }
                    val entries = StringBuilder()
                    for ((key, value) in mapOf("p" to 1, "q" to 2)) entries.append(key + value)
                    val chars = StringBuilder()
                    for (ch in "hey") chars.append(ch.uppercaseChar())
                    val stepped = StringBuilder()
                    for (i in 0 until 10 step 3) stepped.append(i)
                    var a = 0
                    var b = 10
                    while (a < b && b - a > 2) {
                        a += 2
                        b -= 1
                    }
                    return "" + found + "|" + k + reps + indexed + wi + entries + chars + stepped + "|" + a + b
                }
                """,
            ),
        )
    }

    @Test
    fun `numbers - Int overflow in a product, a Long product, a negative remainder, floorDiv and mod, coerceIn, roundToInt both ways, abs, pow, hypot, toByte and toShort wrapping, Char arithmetic and codes, truncation`() {
        assertEquals(
            numbersProbe(),
            probe(
                """
                import kotlin.math.abs
                import kotlin.math.hypot
                import kotlin.math.pow
                import kotlin.math.roundToInt

                fun probe(): String {
                    val over = 100_000 * 100_000
                    val longMul = 100_000L * 100_000L
                    val negMod = -7 % 3
                    val fdiv = (-7).floorDiv(2)
                    val m = (-7).mod(3)
                    val clamp = 15.coerceIn(0, 10)
                    val r = 2.5.roundToInt()
                    val r2 = (-2.5).roundToInt()
                    val a = abs(-9)
                    val p = 2.0.pow(10).toInt()
                    val h = hypot(3.0, 4.0)
                    val b = 300.toByte()
                    val s = 70000.toShort()
                    val c = 'A' + 2
                    val code = 'z'.code
                    val back = 98.toChar()
                    val trunc = (-3.9).toInt()
                    return "" + over + "|" + longMul + "|" + negMod + fdiv + m + clamp + r + r2 + a + p + h + "|" + b + s + c + code + back + trunc
                }
                """,
            ),
        )
    }

    @Test
    fun `objects and companions - an object's state across calls held as its interface, a companion const and private counter, a nested object`() {
        assertEquals(
            objectsCompanionsProbe(),
            probe(
                """
                interface Shape {
                    fun area(): Double
                }

                object UnitSquare : Shape {
                    var measured = 0

                    override fun area(): Double {
                        measured++
                        return 1.0
                    }
                }

                class Registry {
                    companion object {
                        const val PREFIX = "id-"
                        private var next = 0

                        fun issue(): String = PREFIX + (next++)
                    }

                    object Defaults {
                        val size = 3
                    }
                }

                fun probe(): String {
                    val shapes: List<Shape> = listOf(UnitSquare, UnitSquare)
                    val total = shapes.sumOf { it.area() }
                    val ids = listOf(Registry.issue(), Registry.issue())
                    return "" + total + UnitSquare.measured + ids + Registry.Defaults.size + Registry.PREFIX
                }
                """,
            ),
        )
    }

    @Test
    fun `companion extensions - an extension function on a companion object reading and writing the companion's members`() {
        assertEquals(
            companionExtensionsProbe(),
            probe(
                """
                class Counter {
                    companion object {
                        var created = 0
                    }
                }

                fun Counter.Companion.bump(): Int {
                    created++
                    return created
                }

                fun Counter.Companion.describe(): String = "made " + created

                fun probe(): String {
                    Counter.bump()
                    Counter.bump()
                    return Counter.describe() + "|" + Counter.bump()
                }
                """,
            ),
        )
    }

    @Test
    fun `the ninth batch's edges - an elvis evaluating its right side only when needed, an exception's cause, binarySearch by comparison, enumValues, buildSet, a map's and a list's += and -=, ranges and progressions printed`() {
        assertEquals(
            batchEdgesProbe(),
            probe(
                """
                enum class Dir { N, E, S, W }

                var sideCalls = 0

                fun side(): Int {
                    sideCalls++
                    return 5
                }

                fun probe(): String {
                    val present: Int? = 3
                    val a = present ?: side()
                    val absent: Int? = null
                    val b = absent ?: side()
                    val cause = IllegalStateException("outer", IllegalArgumentException("inner")).cause?.message
                    val found = listOf(1, 3, 5, 7).binarySearch { it.compareTo(5) }
                    val missing = listOf(1, 3, 5, 7).binarySearch(4)
                    val dirs = enumValues<Dir>().joinToString("")
                    val set =
                        buildSet {
                            add(2)
                            add(1)
                            add(2)
                        }
                    val m = mutableMapOf("a" to 1)
                    m += "b" to 2
                    m += mapOf("c" to 3)
                    m -= "a"
                    val xs = mutableListOf(1, 2, 3, 4)
                    xs -= 2
                    xs -= listOf(3)
                    xs += listOf(9, 8)
                    val ranges = "" + (1..4) + " " + (10 downTo 1 step 3) + " " + (0 until 3) + " " + ('a'..'c') + " " + (1..10 step 4)
                    val empty = (5..1).toString()
                    return "" + a + b + sideCalls + "|" + cause + found + missing + dirs + set + "|" + m + xs + "|" + ranges + "|" + empty
                }
                """,
            ),
        )
    }

    @Test
    fun `sealed classes - data classes and an object under a sealed class, exhaustive when as an expression, recursion over the tree, copy with a named argument, destructuring, equality in a set`() {
        assertEquals(
            sealedClassesProbe(),
            probe(
                """
                sealed class Expr {
                    data class Num(val v: Int) : Expr()

                    data class Add(val l: Expr, val r: Expr) : Expr()

                    data class Mul(val l: Expr, val r: Expr) : Expr()

                    object Zero : Expr()
                }

                fun eval(e: Expr): Int =
                    when (e) {
                        is Expr.Num -> e.v
                        is Expr.Add -> eval(e.l) + eval(e.r)
                        is Expr.Mul -> eval(e.l) * eval(e.r)
                        Expr.Zero -> 0
                    }

                fun show(e: Expr): String =
                    when (e) {
                        is Expr.Num -> "" + e.v
                        is Expr.Add -> "(" + show(e.l) + "+" + show(e.r) + ")"
                        is Expr.Mul -> show(e.l) + "*" + show(e.r)
                        Expr.Zero -> "0"
                    }

                fun probe(): String {
                    val e = Expr.Add(Expr.Num(2), Expr.Mul(Expr.Num(3), Expr.Num(4)))
                    val copy = e.copy(r = Expr.Zero)
                    val (left, right) = e
                    val set = setOf(Expr.Num(1), Expr.Num(1), Expr.Num(2)).size
                    return "" + eval(e) + show(e) + "|" + eval(copy) + show(copy) + "|" + left + (right is Expr.Mul) + set + (Expr.Num(5) == Expr.Num(5))
                }
                """,
            ),
        )
    }

    @Test
    fun `scope functions and builders - apply building an object, with answering a value, run on a null, also, buildString with joinTo, joinTo into a StringBuilder with a prefix`() {
        assertEquals(
            scopeBuildersProbe(),
            probe(
                """
                class Config {
                    var host = "localhost"
                    var port = 80
                    val tags = mutableListOf<String>()

                    override fun toString(): String = host + ":" + port + tags
                }

                fun probe(): String {
                    val cfg =
                        Config().apply {
                            host = "example.org"
                            port = 8080
                            tags += "a"
                        }
                    val summary = with(cfg) { host.length + port }
                    val maybe: Config? = null
                    val r = maybe?.run { port } ?: -1
                    val seen = mutableListOf<String>()
                    val v = "value".also { seen.add(it) }.length
                    val s =
                        buildString {
                            append("[")
                            listOf(1, 2, 3).joinTo(this, separator = ";")
                            append("]")
                        }
                    val sb = StringBuilder("x")
                    listOf("p", "q").joinTo(sb, prefix = "<", postfix = ">")
                    return "" + cfg + summary + r + seen + v + s + sb
                }
                """,
            ),
        )
    }

    @Test
    fun `interfaces - a property with a default getter, a generic interface implemented twice, an interface extending another, is-checks against interfaces and a star-projected generic interface`() {
        assertEquals(
            interfacesProbe(),
            probe(
                """
                interface Named {
                    val name: String
                    val display: String get() = "<" + name + ">"
                }

                interface Repo<T> {
                    fun all(): List<T>

                    fun count(): Int = all().size
                }

                interface Entity : Named {
                    val id: Int
                }

                class User(override val id: Int, override val name: String) : Entity

                class UserRepo : Repo<User> {
                    override fun all(): List<User> = listOf(User(1, "ann"), User(2, "bob"))
                }

                class NameRepo : Repo<String> {
                    override fun all(): List<String> = listOf("x")
                }

                fun describeAny(x: Any): String =
                    (if (x is Entity) "E" + x.id else "") + (if (x is Named) x.display else "") + (if (x is Repo<*>) "R" + x.count() else "")

                fun probe(): String {
                    val repo = UserRepo()
                    val names = repo.all().joinToString(",") { it.display }
                    return names + "|" + repo.count() + NameRepo().count() + "|" + describeAny(User(9, "z")) + describeAny(repo) + describeAny("s")
                }
                """,
            ),
        )
    }
}
