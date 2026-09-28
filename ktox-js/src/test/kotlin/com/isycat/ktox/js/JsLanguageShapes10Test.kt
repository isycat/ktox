package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The js face of CppLanguageShapes10Test: a tenth set of Kotlin shapes, EXECUTED on V8. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class JsLanguageShapes10Test {
    private val tempDir: File = Files.createTempDirectory("ktox-js-shapes10").toFile()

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

    private class Box(val n: Int) {
        operator fun unaryMinus(): Box = Box(-n)

        operator fun unaryPlus(): Box = Box(n + 100)

        operator fun not(): Boolean = n == 0
    }

    private data class Pt(val x: Int, val y: Int)

    private operator fun Pt.unaryMinus(): Pt = Pt(-x, -y)

    private fun unaryOperatorsProbe(): String {
        val b = Box(3)
        val zero = Box(0)
        val d = 2.5
        val l = 7L
        val f = 1.5f
        val x = 4
        val m = mapOf("a" to 1)
        val xs = listOf(3, 1, 2)
        val objects = listOf<Any>((-b).n, (+b).n, !zero, !b, (-Box(5)).n, !Box(0), -Pt(1, 2))
        val negations = listOf<Any>(- -d, - -l, - -f, - -x, -(-d), - +d)
        val mapped = listOf<Any>(!m.containsKey("z"), !m.containsKey("a"), -xs.lastIndex, -xs.maxOf { it }, !xs.isEmpty())
        return objects.joinToString(",") + "|" + negations.joinToString(",") + "|" + mapped.joinToString(",")
    }

    private class Version(val major: Int, val minor: Int) : Comparable<Version> {
        override fun compareTo(other: Version): Int = if (major != other.major) major - other.major else minor - other.minor

        override fun toString(): String = "" + major + "." + minor
    }

    private fun maxMinOfProbe(): String {
        val xs = listOf(3, 9, 4)
        val words = listOf("pear", "fig", "banana")
        val hi = xs.maxOf { it * 2 }
        val lo = xs.minOf { it - 1 }
        val longest = words.maxOf { it.length }
        val shortest = words.minOf { it.length }
        val none = emptyList<Int>().maxOfOrNull { it }
        val some = xs.minOfOrNull { it * 10 }
        val word = maxOf("kiwi", "apple")
        val first = minOf("kiwi", "apple", "zebra")
        val newest = maxOf(Version(1, 2), Version(1, 10), Version(0, 99))
        val oldest = minOf(Version(2, 0), Version(1, 5))
        val numbers = maxOf(3, 8) + minOf(2.5, 1.5)
        return listOf<Any?>(hi, lo, longest, shortest, none, some, word, first, newest, oldest, numbers).joinToString(",")
    }

    private data class V(val x: Int, val y: Int)

    private operator fun V.plus(o: V): V = V(x + o.x, y + o.y)

    private operator fun V.minus(o: V): V = V(x - o.x, y - o.y)

    private operator fun V.times(k: Int): V = V(x * k, y * k)

    private operator fun V.unaryMinus(): V = V(-x, -y)

    private operator fun V.not(): Boolean = x == 0 && y == 0

    private operator fun V.get(i: Int): Int = if (i == 0) x else y

    private operator fun V.contains(n: Int): Boolean = x == n || y == n

    private operator fun V.compareTo(o: V): Int = (x + y) - (o.x + o.y)

    private operator fun V.invoke(k: Int): Int = x * k + y

    private operator fun V.inc(): V = V(x + 1, y + 1)

    private operator fun V.rangeTo(o: V): List<V> = listOf(this, o)

    private operator fun String.unaryMinus(): String = reversed()

    private class Bag(val items: MutableList<Int>)

    private operator fun Bag.plusAssign(n: Int) {
        items.add(n)
    }

    private operator fun Bag.set(i: Int, v: Int) {
        items[i] = v
    }

    private operator fun Bag.get(i: Int): Int = items[i]

    private fun extensionOperatorsProbe(): String {
        val a = V(1, 2)
        val b = V(3, 4)
        var c = a
        c++
        val bag = Bag(mutableListOf(1))
        bag += 5
        bag[0] = 9
        val arithmetic = listOf<Any>(a + b, b - a, a * 3, -a, !V(0, 0), !a, -"abc", -(a + b))
        val access = listOf<Any>(a[0], a[1], 2 in a, 7 in a, 7 !in a, (a < b), (a > b), a(10), c, (a..b).size, bag.items, bag[1])
        return arithmetic.joinToString(",") + "|" + access.joinToString(",")
    }

    private object Counter {
        var built = 0
    }

    private val TOP by lazy { Counter.built++; listOf("focus", "cheer") }

    private class Move(val name: String) {
        fun kinds(): Int = SHARPENERS.size

        companion object {
            val SHARPENERS by lazy { Counter.built++; listOf("focus", "cheer", "focus") }

            fun count(): Int = SHARPENERS.size
        }
    }

    private object Registry {
        val kinds by lazy { Counter.built++; listOf("cheer") }

        fun describe(): String = "" + kinds.size
    }

    private fun lazyStaticsProbe(): String {
        val before = Counter.built
        val a = Move("x").kinds()
        val b = Move.count()
        val c = Move.SHARPENERS.size
        val d = Registry.describe() + Registry.kinds.size
        val e = TOP.size + TOP.size
        return "" + before + "|" + a + b + c + "|" + d + "|" + e + "|" + Counter.built
    }

    private class Gate(val default: Int) {
        val new = default + 1

        var register = 0

        fun delete(): Int = new * 2

        infix fun and(other: Gate): Gate = Gate(default + other.default)

        operator fun not(): Boolean = default == 0

        fun union(): String = "u" + default
    }

    private interface Switch {
        fun or(other: Int): Int
    }

    private class Lever(val base: Int) : Switch {
        override fun or(other: Int): Int = base + other
    }

    private fun keywordMembersProbe(): String {
        val g = Gate(2)
        val h = g and Gate(3)
        g.register = 7
        g.register += 1
        val s: Switch = Lever(4)
        return "" + g.default + g.new + g.delete() + h.default + !g + !Gate(0) + g.not() + g.union() + g.register + s.or(5)
    }

    private open class Condition

    private class Focus : Condition()

    private class Cheer : Condition()

    private class Laser : Condition()

    private class PsychUp {
        fun copies(kind: KClass<*>): Boolean = SHARPENERS.contains(kind)

        companion object {
            val SHARPENERS = listOf(Focus::class, Cheer::class, Laser::class)
        }
    }

    private fun classLiteralsProbe(): String {
        val p = PsychUp()
        val names = PsychUp.SHARPENERS.map { it.simpleName ?: "?" }
        val same = Focus::class == Focus::class
        val differ = Focus::class == Cheer::class
        val stages = mapOf(Focus::class to 2, Cheer::class to 1)
        return "" + names + same + differ + p.copies(Cheer::class) + p.copies(Condition::class) + stages[Cheer::class] + stages.size
    }

    @Test
    fun `unary operators - a member not, unaryMinus and unaryPlus, an extension unaryMinus, double negations of a Double, a Long, a Float and an Int, negated mapped calls`() {
        assertEquals(
            unaryOperatorsProbe(),
            probe(
                """
                class Box(val n: Int) {
                    operator fun unaryMinus(): Box = Box(-n)

                    operator fun unaryPlus(): Box = Box(n + 100)

                    operator fun not(): Boolean = n == 0
                }

                data class Pt(val x: Int, val y: Int)

                operator fun Pt.unaryMinus(): Pt = Pt(-x, -y)

                fun probe(): String {
                    val b = Box(3)
                    val zero = Box(0)
                    val d = 2.5
                    val l = 7L
                    val f = 1.5f
                    val x = 4
                    val m = mapOf("a" to 1)
                    val xs = listOf(3, 1, 2)
                    val objects = listOf<Any>((-b).n, (+b).n, !zero, !b, (-Box(5)).n, !Box(0), -Pt(1, 2))
                    val negations = listOf<Any>(- -d, - -l, - -f, - -x, -(-d), - +d)
                    val mapped = listOf<Any>(!m.containsKey("z"), !m.containsKey("a"), -xs.lastIndex, -xs.maxOf { it }, !xs.isEmpty())
                    return objects.joinToString(",") + "|" + negations.joinToString(",") + "|" + mapped.joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `maxOf and minOf - a collection's by a selector and OrNull, beside the comparisons package's over Strings, a Comparable class and numbers`() {
        assertEquals(
            maxMinOfProbe(),
            probe(
                """
                class Version(val major: Int, val minor: Int) : Comparable<Version> {
                    override fun compareTo(other: Version): Int = if (major != other.major) major - other.major else minor - other.minor

                    override fun toString(): String = "" + major + "." + minor
                }

                fun probe(): String {
                    val xs = listOf(3, 9, 4)
                    val words = listOf("pear", "fig", "banana")
                    val hi = xs.maxOf { it * 2 }
                    val lo = xs.minOf { it - 1 }
                    val longest = words.maxOf { it.length }
                    val shortest = words.minOf { it.length }
                    val none = emptyList<Int>().maxOfOrNull { it }
                    val some = xs.minOfOrNull { it * 10 }
                    val word = maxOf("kiwi", "apple")
                    val first = minOf("kiwi", "apple", "zebra")
                    val newest = maxOf(Version(1, 2), Version(1, 10), Version(0, 99))
                    val oldest = minOf(Version(2, 0), Version(1, 5))
                    val numbers = maxOf(3, 8) + minOf(2.5, 1.5)
                    return listOf<Any?>(hi, lo, longest, shortest, none, some, word, first, newest, oldest, numbers).joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `extension operators - arithmetic, unary, not, get and set, contains, compareTo, invoke, inc, rangeTo and plusAssign declared as extensions`() {
        assertEquals(
            extensionOperatorsProbe(),
            probe(
                """
                data class V(val x: Int, val y: Int)

                operator fun V.plus(o: V): V = V(x + o.x, y + o.y)

                operator fun V.minus(o: V): V = V(x - o.x, y - o.y)

                operator fun V.times(k: Int): V = V(x * k, y * k)

                operator fun V.unaryMinus(): V = V(-x, -y)

                operator fun V.not(): Boolean = x == 0 && y == 0

                operator fun V.get(i: Int): Int = if (i == 0) x else y

                operator fun V.contains(n: Int): Boolean = x == n || y == n

                operator fun V.compareTo(o: V): Int = (x + y) - (o.x + o.y)

                operator fun V.invoke(k: Int): Int = x * k + y

                operator fun V.inc(): V = V(x + 1, y + 1)

                operator fun V.rangeTo(o: V): List<V> = listOf(this, o)

                operator fun String.unaryMinus(): String = reversed()

                class Bag(val items: MutableList<Int>)

                operator fun Bag.plusAssign(n: Int) {
                    items.add(n)
                }

                operator fun Bag.set(i: Int, v: Int) {
                    items[i] = v
                }

                operator fun Bag.get(i: Int): Int = items[i]

                fun probe(): String {
                    val a = V(1, 2)
                    val b = V(3, 4)
                    var c = a
                    c++
                    val bag = Bag(mutableListOf(1))
                    bag += 5
                    bag[0] = 9
                    val arithmetic = listOf<Any>(a + b, b - a, a * 3, -a, !V(0, 0), !a, -"abc", -(a + b))
                    val access = listOf<Any>(a[0], a[1], 2 in a, 7 in a, 7 !in a, (a < b), (a > b), a(10), c, (a..b).size, bag.items, bag[1])
                    return arithmetic.joinToString(",") + "|" + access.joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `lazy statics - a companion's, an object's and a top-level val by lazy, read from methods, from outside and through an instance`() {
        assertEquals(
            lazyStaticsProbe(),
            probe(
                """
                object Counter {
                    var built = 0
                }

                val TOP by lazy { Counter.built++; listOf("focus", "cheer") }

                class Move(val name: String) {
                    fun kinds(): Int = SHARPENERS.size

                    companion object {
                        val SHARPENERS by lazy { Counter.built++; listOf("focus", "cheer", "focus") }

                        fun count(): Int = SHARPENERS.size
                    }
                }

                object Registry {
                    val kinds by lazy { Counter.built++; listOf("cheer") }

                    fun describe(): String = "" + kinds.size
                }

                fun probe(): String {
                    val before = Counter.built
                    val a = Move("x").kinds()
                    val b = Move.count()
                    val c = Move.SHARPENERS.size
                    val d = Registry.describe() + Registry.kinds.size
                    val e = TOP.size + TOP.size
                    return "" + before + "|" + a + b + c + "|" + d + "|" + e + "|" + Counter.built
                }
                """,
            ),
        )
    }

    @Test
    fun `members named with a target's keywords - default, new, delete, and, not, union, register - declared, read, called, infix and as operators`() {
        assertEquals(
            keywordMembersProbe(),
            probe(
                """
                class Gate(val default: Int) {
                    val new = default + 1

                    var register = 0

                    fun delete(): Int = new * 2

                    infix fun and(other: Gate): Gate = Gate(default + other.default)

                    operator fun not(): Boolean = default == 0

                    fun union(): String = "u" + default
                }

                interface Switch {
                    fun or(other: Int): Int
                }

                class Lever(val base: Int) : Switch {
                    override fun or(other: Int): Int = base + other
                }

                fun probe(): String {
                    val g = Gate(2)
                    val h = g and Gate(3)
                    g.register = 7
                    g.register += 1
                    val s: Switch = Lever(4)
                    return "" + g.default + g.new + g.delete() + h.default + !g + !Gate(0) + g.not() + g.union() + g.register + s.or(5)
                }
                """,
            ),
        )
    }

    @Test
    fun `class literals - a list of them from a companion, equality, contains, their simple names, a map keyed by them`() {
        assertEquals(
            classLiteralsProbe(),
            probe(
                """
                import kotlin.reflect.KClass

                open class Condition

                class Focus : Condition()

                class Cheer : Condition()

                class Laser : Condition()

                class PsychUp {
                    fun copies(kind: KClass<*>): Boolean = SHARPENERS.contains(kind)

                    companion object {
                        val SHARPENERS = listOf(Focus::class, Cheer::class, Laser::class)
                    }
                }

                fun probe(): String {
                    val p = PsychUp()
                    val names = PsychUp.SHARPENERS.map { it.simpleName ?: "?" }
                    val same = Focus::class == Focus::class
                    val differ = Focus::class == Cheer::class
                    val stages = mapOf(Focus::class to 2, Cheer::class to 1)
                    return "" + names + same + differ + p.copies(Cheer::class) + p.copies(Condition::class) + stages[Cheer::class] + stages.size
                }
                """,
            ),
        )
    }
}
