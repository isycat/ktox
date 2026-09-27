package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * The lua face of CppLanguageShapes2Test: a second set of everyday Kotlin shapes (destructuring lambda, closures, operators, data class, interface default + delegation, inner class, anonymous object, let/elvis run, when with ranges and is, string ops, comparators, folds, hashCode, generic bound, tailrec), EXECUTED under LuaJ. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class LuaLanguageShapes2Test {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-language-shapes-2").toFile()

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

    private fun destructuringLambdaProbe(): String {
        val pairs = listOf(1 to "a", 2 to "b")
        return pairs.joinToString(",") { (n, s) -> "" + n + s } + "|" + mapOf("x" to 1).map { (k, v) -> k + v }.joinToString(",")
    }

    private fun closureProbe(): String {
        var count = 0
        fun bump(by: Int): Int {
            count += by
            return count
        }
        val add = { n: Int -> count += n }
        bump(2)
        add(3)
        listOf(1, 2).forEach { count += it }
        return "" + count + "|" + bump(0)
    }

    private class Vec(val x: Int, val y: Int) : Comparable<Vec> {
        operator fun plus(o: Vec): Vec = Vec(x + o.x, y + o.y)
        operator fun times(k: Int): Vec = Vec(x * k, y * k)
        operator fun unaryMinus(): Vec = Vec(-x, -y)
        operator fun get(i: Int): Int = if (i == 0) x else y
        operator fun invoke(): String = "" + x + "/" + y
        override fun compareTo(other: Vec): Int = (x * x + y * y) - (other.x * other.x + other.y * other.y)
    }

    private fun operatorProbe(): String {
        val v = Vec(1, 2) + Vec(3, 4) * 2
        val w = -v
        return v() + "|" + w[0] + "|" + w[1] + "|" + (Vec(1, 1) < Vec(2, 2)) + "|" + (Vec(3, 0) >= Vec(0, 3))
    }

    private data class Item(val name: String, val qty: Int = 1)

    private fun dataClassProbe(): String {
        val a = Item("pen")
        val b = a.copy(qty = 3)
        val (n, q) = b
        return "" + a + "|" + b + "|" + (a == Item("pen", 1)) + "|" + (a == b) + "|" + n + q + "|" + (a.hashCode() == Item("pen").hashCode())
    }

    private interface Greeter {
        val name: String

        fun greet(): String = "hi " + name

        fun shout(): String
    }

    private class Loud(override val name: String) : Greeter {
        override fun shout(): String = greet().uppercase()
    }

    private class Wrapped(inner: Greeter) : Greeter by inner

    private fun interfaceProbe(): String {
        val loud = Loud("bo")
        val wrapped = Wrapped(loud)
        return loud.greet() + "|" + loud.shout() + "|" + wrapped.greet() + "|" + wrapped.shout() + "|" + wrapped.name
    }

    private class Outer(val tag: String) {
        inner class Inner(val n: Int) {
            fun label(): String = tag + n
        }

        fun make(): Inner = Inner(7)
    }

    private fun innerProbe(): String = Outer("t").make().label() + "|" + Outer("u").Inner(2).label()

    private interface Counter {
        fun next(): Int
    }

    private fun anonymousObjectProbe(): String {
        var base = 10
        val counter =
            object : Counter {
                var calls = 0

                override fun next(): Int {
                    calls += 1
                    return base + calls
                }
            }
        val first = counter.next()
        base = 20
        return "" + first + "|" + counter.next() + "|" + counter.calls
    }

    private fun describe(x: Int?): String = x?.let { "n" + it } ?: run { "none" }

    private fun letRunProbe(): String = describe(3) + "|" + describe(null) + "|" + (null as String?)?.length.toString()

    private fun classify(x: Any): String =
        when (x) {
            in 1..9 -> "digit"
            is Int -> "int"
            is String -> if (x.length > 3) "long" else "short"
            else -> "other"
        }

    private fun whenProbe(): String = classify(5) + "|" + classify(42) + "|" + classify("hello") + "|" + classify("hi") + "|" + classify(2.5)

    private fun stringOpsProbe(): String {
        val s = "  Hello, World  "
        val t = s.trim()
        return t.padStart(14, '.') + "|" + t.padEnd(14, '-') + "|" + t.split(", ").joinToString("+") + "|" + t.replace("l", "L") + "|" +
            t.startsWith("He") + t.endsWith("d") + "|" + t.substringBefore(",") + "|" + t.substringAfter(", ") + "|" + "ab".repeat(3) + "|" +
            t.uppercase() + "|" + t.lowercase() + "|" + t.indexOf("World") + "|" + t.contains("lo,") + "|" + "a,b,,c".split(",").size + "|" +
            "line1\nline2".lines().size + "|" + t.reversed() + "|" + t.take(3) + t.drop(12) + "|" + t.first() + t.last() + "|" + "x".compareTo("y")
    }

    private fun comparatorProbe(): String {
        val items = listOf(Item("b", 2), Item("a", 2), Item("c", 1))
        val ordered = items.sortedWith(compareBy({ it.qty }, { it.name })).joinToString(",") { it.name }
        val desc = items.sortedByDescending { it.name }.joinToString(",") { it.name }
        val most = items.maxByOrNull { it.qty }?.name
        val least = items.minByOrNull { it.name }?.name
        return ordered + "|" + desc + "|" + most + "|" + least + "|" + items.sumOf { it.qty } + "|" + items.count { it.qty > 1 }
    }

    private fun foldProbe(): String {
        val xs = listOf(1, 2, 3, 4)
        return "" + xs.fold(10) { acc, x -> acc + x } + "|" + xs.reduce { acc, x -> acc * x } + "|" + xs.runningFold(0) { acc, x -> acc + x }.joinToString(",") + "|" +
            xs.foldIndexed(0) { i, acc, x -> acc + i * x } + "|" + xs.reduceRight { x, acc -> x - acc } + "|" + xs.scan(1) { acc, x -> acc * x }.joinToString(",")
    }

    private data class Hashed(val name: String, val qty: Int)

    private fun hashProbe(): String =
        "" + "pen".hashCode() + "|" + 42.hashCode() + "|" + true.hashCode() + "|" + 'x'.hashCode() + "|" + 12345678901L.hashCode() + "|" +
            2.5.hashCode() + "|" + listOf(1, 2).hashCode() + "|" + Hashed("pen", 3).hashCode() + "|" + (1 to "a").hashCode() + "|" +
            setOf(3, 4).hashCode() + "|" + mapOf("k" to 1).hashCode() + "|" + (Hashed("a", 1).hashCode() == Hashed("a", 1).hashCode())

    private fun <T : Comparable<T>> largest(items: List<T>): T {
        var best = items[0]
        for (item in items) if (item > best) best = item
        return best
    }

    private fun genericBoundProbe(): String = "" + largest(listOf(3, 9, 4)) + "|" + largest(listOf("pear", "apple", "zoo")) + "|" + largest(listOf(1.5, 0.5))

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    private fun tailrecProbe(): String = "" + gcd(48, 18) + "|" + gcd(7, 13) + "|" + gcd(100, 75)

    @Test
    fun `a lambda destructures its parameter`() {
        assertEquals(
            destructuringLambdaProbe(),
            probe(
                """
                fun probe(): String {
                    val pairs = listOf(1 to "a", 2 to "b")
                    return pairs.joinToString(",") { (n, s) -> "" + n + s } + "|" + mapOf("x" to 1).map { (k, v) -> k + v }.joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `a local function and a closure mutate a captured var`() {
        assertEquals(
            closureProbe(),
            probe(
                """
                fun probe(): String {
                    var count = 0
                    fun bump(by: Int): Int {
                        count += by
                        return count
                    }
                    val add = { n: Int -> count += n }
                    bump(2)
                    add(3)
                    listOf(1, 2).forEach { count += it }
                    return "" + count + "|" + bump(0)
                }
                """,
            ),
        )
    }

    @Test
    fun `operators overload on a class`() {
        assertEquals(
            operatorProbe(),
            probe(
                """
                class Vec(val x: Int, val y: Int) : Comparable<Vec> {
                    operator fun plus(o: Vec): Vec = Vec(x + o.x, y + o.y)
                    operator fun times(k: Int): Vec = Vec(x * k, y * k)
                    operator fun unaryMinus(): Vec = Vec(-x, -y)
                    operator fun get(i: Int): Int = if (i == 0) x else y
                    operator fun invoke(): String = "" + x + "/" + y
                    override fun compareTo(other: Vec): Int = (x * x + y * y) - (other.x * other.x + other.y * other.y)
                }

                fun probe(): String {
                    val v = Vec(1, 2) + Vec(3, 4) * 2
                    val w = -v
                    return v() + "|" + w[0] + "|" + w[1] + "|" + (Vec(1, 1) < Vec(2, 2)) + "|" + (Vec(3, 0) >= Vec(0, 3))
                }
                """,
            ),
        )
    }

    @Test
    fun `a data class copies, compares, prints and destructures`() {
        assertEquals(
            dataClassProbe(),
            probe(
                """
                data class Item(val name: String, val qty: Int = 1)

                fun probe(): String {
                    val a = Item("pen")
                    val b = a.copy(qty = 3)
                    val (n, q) = b
                    return "" + a + "|" + b + "|" + (a == Item("pen", 1)) + "|" + (a == b) + "|" + n + q + "|" + (a.hashCode() == Item("pen").hashCode())
                }
                """,
            ),
        )
    }

    @Test
    fun `an interface default and a delegation by`() {
        assertEquals(
            interfaceProbe(),
            probe(
                """
                interface Greeter {
                    val name: String

                    fun greet(): String = "hi " + name

                    fun shout(): String
                }

                class Loud(override val name: String) : Greeter {
                    override fun shout(): String = greet().uppercase()
                }

                class Wrapped(inner: Greeter) : Greeter by inner

                fun probe(): String {
                    val loud = Loud("bo")
                    val wrapped = Wrapped(loud)
                    return loud.greet() + "|" + loud.shout() + "|" + wrapped.greet() + "|" + wrapped.shout() + "|" + wrapped.name
                }
                """,
            ),
        )
    }

    @Test
    fun `an inner class reads its outer`() {
        assertEquals(
            innerProbe(),
            probe(
                """
                class Outer(val tag: String) {
                    inner class Inner(val n: Int) {
                        fun label(): String = tag + n
                    }

                    fun make(): Inner = Inner(7)
                }

                fun probe(): String = Outer("t").make().label() + "|" + Outer("u").Inner(2).label()
                """,
            ),
        )
    }

    @Test
    fun `an anonymous object keeps state and sees a captured var`() {
        assertEquals(
            anonymousObjectProbe(),
            probe(
                """
                interface Counter {
                    fun next(): Int
                }

                fun probe(): String {
                    var base = 10
                    val counter =
                        object : Counter {
                            var calls = 0

                            override fun next(): Int {
                                calls += 1
                                return base + calls
                            }
                        }
                    val first = counter.next()
                    base = 20
                    return "" + first + "|" + counter.next() + "|" + counter.calls
                }
                """,
            ),
        )
    }

    @Test
    fun `let with an elvis run answers either branch`() {
        assertEquals(
            letRunProbe(),
            probe(
                """
                fun describe(x: Int?): String = x?.let { "n" + it } ?: run { "none" }

                fun probe(): String = describe(3) + "|" + describe(null) + "|" + (null as String?)?.length.toString()
                """,
            ),
        )
    }

    @Test
    fun `when mixes ranges and type checks`() {
        assertEquals(
            whenProbe(),
            probe(
                """
                fun classify(x: Any): String =
                    when (x) {
                        in 1..9 -> "digit"
                        is Int -> "int"
                        is String -> if (x.length > 3) "long" else "short"
                        else -> "other"
                    }

                fun probe(): String = classify(5) + "|" + classify(42) + "|" + classify("hello") + "|" + classify("hi") + "|" + classify(2.5)
                """,
            ),
        )
    }

    @Test
    fun `a batch of string operations`() {
        assertEquals(
            stringOpsProbe(),
            probe(
                """
                fun probe(): String {
                    val s = "  Hello, World  "
                    val t = s.trim()
                    return t.padStart(14, '.') + "|" + t.padEnd(14, '-') + "|" + t.split(", ").joinToString("+") + "|" + t.replace("l", "L") + "|" +
                        t.startsWith("He") + t.endsWith("d") + "|" + t.substringBefore(",") + "|" + t.substringAfter(", ") + "|" + "ab".repeat(3) + "|" +
                        t.uppercase() + "|" + t.lowercase() + "|" + t.indexOf("World") + "|" + t.contains("lo,") + "|" + "a,b,,c".split(",").size + "|" +
                        "line1\nline2".lines().size + "|" + t.reversed() + "|" + t.take(3) + t.drop(12) + "|" + t.first() + t.last() + "|" + "x".compareTo("y")
                }
                """,
            ),
        )
    }

    @Test
    fun `comparators, max, min, sum and count`() {
        assertEquals(
            comparatorProbe(),
            probe(
                """
                data class Item(val name: String, val qty: Int = 1)

                fun probe(): String {
                    val items = listOf(Item("b", 2), Item("a", 2), Item("c", 1))
                    val ordered = items.sortedWith(compareBy({ it.qty }, { it.name })).joinToString(",") { it.name }
                    val desc = items.sortedByDescending { it.name }.joinToString(",") { it.name }
                    val most = items.maxByOrNull { it.qty }?.name
                    val least = items.minByOrNull { it.name }?.name
                    return ordered + "|" + desc + "|" + most + "|" + least + "|" + items.sumOf { it.qty } + "|" + items.count { it.qty > 1 }
                }
                """,
            ),
        )
    }

    @Test
    fun `fold, reduce, runningFold, foldIndexed, reduceRight and scan`() {
        assertEquals(
            foldProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = listOf(1, 2, 3, 4)
                    return "" + xs.fold(10) { acc, x -> acc + x } + "|" + xs.reduce { acc, x -> acc * x } + "|" + xs.runningFold(0) { acc, x -> acc + x }.joinToString(",") + "|" +
                        xs.foldIndexed(0) { i, acc, x -> acc + i * x } + "|" + xs.reduceRight { x, acc -> x - acc } + "|" + xs.scan(1) { acc, x -> acc * x }.joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `hashCode answers Java's values`() {
        assertEquals(
            hashProbe(),
            probe(
                """
                data class Hashed(val name: String, val qty: Int)

                fun probe(): String =
                    "" + "pen".hashCode() + "|" + 42.hashCode() + "|" + true.hashCode() + "|" + 'x'.hashCode() + "|" + 12345678901L.hashCode() + "|" +
                        2.5.hashCode() + "|" + listOf(1, 2).hashCode() + "|" + Hashed("pen", 3).hashCode() + "|" + (1 to "a").hashCode() + "|" +
                        setOf(3, 4).hashCode() + "|" + mapOf("k" to 1).hashCode() + "|" + (Hashed("a", 1).hashCode() == Hashed("a", 1).hashCode())
                """,
            ),
        )
    }

    @Test
    fun `a generic function with a Comparable bound`() {
        assertEquals(
            genericBoundProbe(),
            probe(
                """
                fun <T : Comparable<T>> largest(items: List<T>): T {
                    var best = items[0]
                    for (item in items) if (item > best) best = item
                    return best
                }

                fun probe(): String = "" + largest(listOf(3, 9, 4)) + "|" + largest(listOf("pear", "apple", "zoo")) + "|" + largest(listOf(1.5, 0.5))
                """,
            ),
        )
    }

    @Test
    fun `a tail-recursive function`() {
        assertEquals(
            tailrecProbe(),
            probe(
                """
                tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

                fun probe(): String = "" + gcd(48, 18) + "|" + gcd(7, 13) + "|" + gcd(100, 75)
                """,
            ),
        )
    }
}
