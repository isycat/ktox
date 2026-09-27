package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * The lua face of CppLanguageShapes4Test: a fourth set of everyday Kotlin shapes (inner class, captured-var object literal, function-typed values, for-loop destructuring, nested collections, set algebra, own get/set/contains/iterator operators, a generic interface, a third string batch, when with several conditions, labelled returns, enum entry bodies, a vararg before named parameters, comparators with thenBy, companion invoke, lateinit and lazy), EXECUTED under LuaJ. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class LuaLanguageShapes4Test {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-language-shapes-4").toFile()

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

    private class Outer(val tag: String) {
        private val secret = 5

        inner class Inner(val n: Int) {
            fun label(): String = tag + n + secret

            fun outerTag(): String = this@Outer.tag.uppercase()
        }

        fun make(): Inner = Inner(7)
    }

    private fun innerClassProbe(): String {
        val outer = Outer("t")
        val other = outer.Inner(2)
        return outer.make().label() + "|" + other.label() + "|" + other.outerTag()
    }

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
        val second = counter.next()
        return "" + first + "|" + second + "|" + counter.next()
    }

    private fun twice(n: Int): Int = n * 2

    private fun applyAll(xs: List<Int>, f: (Int) -> Int, keep: (Int) -> Boolean): List<Int> = xs.map(f).filter(keep)

    private fun functionValuesProbe(): String {
        val f: (Int) -> Int = ::twice
        val g = { n: Int -> n + 1 }
        val isEven: (Int) -> Boolean = { it % 2 == 0 }
        val xs = listOf(3, 1, 2)
        val key: (Int) -> Int = { -it }
        return applyAll(xs, f, isEven).joinToString(",") + "|" + xs.map(g).joinToString(",") + "|" + xs.filter(isEven).size + "|" + xs.sortedBy(key).joinToString(",") + "|" + xs.any(isEven) + xs.count(isEven) + xs.first(isEven)
    }

    private fun forDestructuringProbe(): String {
        val sb = StringBuilder()
        for ((i, v) in listOf("a", "b").withIndex()) sb.append(i).append(v)
        for ((k, v) in mapOf("x" to 1, "y" to 2)) sb.append(k).append(v)
        for ((a, b) in listOf(1 to "p", 2 to "q")) sb.append(a).append(b)
        for (i in listOf(4, 5).indices) sb.append(i)
        return sb.toString()
    }

    private fun nestedCollectionsProbe(): String {
        val groups = mutableMapOf<String, MutableList<Int>>()
        for (n in listOf(1, 2, 3, 4, 5)) groups.getOrPut(if (n % 2 == 0) "even" else "odd") { mutableListOf() }.add(n)
        val counts = mutableMapOf<Char, Int>()
        for (c in "banana") counts[c] = (counts[c] ?: 0) + 1
        val pairs = listOf("a" to 3, "b" to 1, "c" to 2)
        val m = pairs.toMap()
        val best = pairs.maxByOrNull { it.second }
        val worst = pairs.minByOrNull { it.second }
        val avg = listOf(1, 2, 3, 4).average()
        val limited = (1..10).toList().joinToString(", ", "[", "]", 3, "...")
        return groups.entries.joinToString(";") { it.key + "=" + it.value.joinToString("") } + "|" + counts.entries.joinToString(",") { "" + it.key + it.value } + "|" + m["b"] + m.size + "|" + best?.first + worst?.first + "|" + avg + "|" + limited + "|" + m.toList().sortedBy { it.second }.joinToString("") { it.first }
    }

    private fun setAlgebraProbe(): String {
        val a = setOf(1, 2, 3)
        val b = setOf(3, 4)
        val u = a union b
        val i = a intersect b
        val d = a subtract b
        val plus = a + 9
        val minus = a - 1
        val list = listOf(1, 2, 2, 3) - listOf(2)
        return u.sorted().joinToString("") + "|" + i.joinToString("") + "|" + d.sorted().joinToString("") + "|" + plus.size + minus.size + "|" + list.joinToString("") + "|" + a.containsAll(listOf(1, 3)) + (5 in a) + "|" + (listOf(1, 2) + listOf(3)).joinToString("")
    }

    private class Grid(val w: Int, val h: Int) {
        private val cells = IntArray(w * h)

        operator fun get(x: Int, y: Int): Int = cells[y * w + x]

        operator fun set(x: Int, y: Int, v: Int) {
            cells[y * w + x] = v
        }

        operator fun contains(p: Pair<Int, Int>): Boolean = p.first in 0 until w && p.second in 0 until h

        operator fun iterator(): Iterator<Int> = cells.toList().iterator()
    }

    private fun operatorsProbe(): String {
        val g = Grid(3, 2)
        g[1, 0] = 5
        g[2, 1] = 7
        var sum = 0
        for (v in g) sum += v
        return "" + g[1, 0] + g[0, 0] + "|" + ((1 to 1) in g) + ((3 to 0) in g) + ((0 to 2) !in g) + "|" + sum
    }

    private interface Repo<T> {
        fun get(id: Int): T?

        fun all(): List<T>

        fun count(): Int = all().size
    }

    private class Names(private val items: List<String>) : Repo<String> {
        override fun get(id: Int): String? = items.getOrNull(id)

        override fun all(): List<String> = items
    }

    private fun <T> describe(repo: Repo<T>): String = "" + repo.count() + ":" + repo.all().joinToString("+") + ":" + (repo.get(9) ?: "none")

    private fun iteratorsProbe(): String {
        val xs = mutableListOf(1, 2, 3, 4, 5, 6)
        val iter = xs.iterator()
        var seen = ""
        while (iter.hasNext()) {
            val v = iter.next()
            if (v % 2 == 0) iter.remove() else seen += v
        }
        val letters = setOf("a", "b", "c")
        val si = letters.iterator()
        var joined = ""
        while (si.hasNext()) joined += si.next()
        val m = mapOf("x" to 1, "y" to 2)
        val mi = m.iterator()
        var entries = ""
        while (mi.hasNext()) {
            val e = mi.next()
            entries += e.key + "=" + e.value + ";"
        }
        return seen + "|" + xs.joinToString(",") + "|" + joined + "|" + entries
    }

    private class Holder {
        lateinit var name: String

        fun describe(): String =
            try {
                name
            } catch (e: UninitializedPropertyAccessException) {
                e.message ?: "?"
            }
    }

    private fun lateinitReadProbe(): String {
        val h = Holder()
        val before = h.describe()
        h.name = "ann"
        val outside =
            try {
                Holder().name
            } catch (e: UninitializedPropertyAccessException) {
                "none"
            }
        return before + "|" + h.describe() + "|" + h.name.length + "|" + outside
    }

    private fun genericInterfaceProbe(): String {
        val repo: Repo<String> = Names(listOf("ann", "bo"))
        return describe(repo) + "|" + repo.get(1) + "|" + Names(emptyList()).count()
    }

    private fun stringBatchProbe(): String {
        val s = "key=value; other=42"
        val digits = s.filter { it.isDigit() }
        val parts = s.split("; ").map { it.substringBefore("=") to it.substringAfter("=") }
        val idx = "" + s.indexOf("=") + s.lastIndexOf("=") + s.indexOf("zz") + s.startsWith("key") + s.endsWith("42") + s.contains("other")
        val chars = "abcdef".chunked(2).joinToString("-") + "|" + "abcdef".windowed(3).joinToString(",") + "|" + "hello".toCharArray().reversed().joinToString("") + "|" + "a1b2".count { it.isLetter() }
        val padded = "7".padEnd(3, '.') + "|" + "x".padStart(3) + "|" + "Hello World".lowercase().replace(" ", "_") + "|" + "a,b;c".split(",", ";").size + "|" + "  ".isBlank() + "".isEmpty() + "|" + "abc".compareTo("abd").coerceIn(-1, 1)
        return digits + "|" + parts.joinToString(",") { it.first + ":" + it.second } + "|" + idx + "|" + chars + "|" + padded
    }

    private fun classify(n: Int, tags: List<Int>): String =
        when (n) {
            1, 2 -> "tiny"
            in 3..5 -> "small"
            in tags -> "tagged"
            !in 0..100 -> "huge"
            else -> "other"
        }

    private fun whenProbe(): String {
        val tags = listOf(42, 77)
        val kinds = listOf(1, 4, 42, 500, 50).joinToString(",") { classify(it, tags) }
        val v = 7
        val parity = when { v % 2 == 0 -> "even"; v > 5 -> "big odd"; else -> "odd" }
        val grade =
            when (val score = v * 10) {
                in 90..100 -> "A" + score
                in 70..89 -> "B" + score
                else -> "C" + score
            }
        return kinds + "|" + parity + "|" + grade
    }

    private fun labelledReturnsProbe(): String {
        val sb = StringBuilder()
        listOf(1, 2, 3, 4).forEach {
            if (it == 2) return@forEach
            sb.append(it)
        }
        val mapped = listOf(1, 2, 3).map { n ->
            if (n == 2) return@map 0
            n * 10
        }
        var found = -1
        run loop@{
            listOf(5, 6, 7).forEach { n ->
                if (n == 6) {
                    found = n
                    return@loop
                }
            }
        }
        fun firstNegative(xs: List<Int>): Int {
            xs.forEach { if (it < 0) return it }
            return 0
        }
        return sb.toString() + "|" + mapped.joinToString(",") + "|" + found + "|" + firstNegative(listOf(1, -2, -3)) + firstNegative(listOf(1))
    }

    private enum class Op(val symbol: String) {
        ADD("+") {
            override fun apply(a: Int, b: Int): Int = a + b
        },
        MUL("*") {
            override fun apply(a: Int, b: Int): Int = a * b
        };

        abstract fun apply(a: Int, b: Int): Int

        fun describe(a: Int, b: Int): String = "" + a + symbol + b + "=" + apply(a, b)
    }

    private fun enumBodiesProbe(): String = Op.ADD.describe(2, 3) + "|" + Op.MUL.describe(2, 3) + "|" + Op.entries.joinToString(",") { it.symbol } + "|" + Op.valueOf("MUL").apply(4, 5)

    private fun join(vararg xs: Int, sep: String = ",", wrap: Boolean = false): String {
        val body = xs.joinToString(sep)
        return if (wrap) "[" + body + "]" else body
    }

    private fun varargTailProbe(): String = join(1, 2, 3) + "|" + join(1, 2, sep = "-") + "|" + join(9, wrap = true) + "|" + join(sep = ";", wrap = true) + "|" + join(*intArrayOf(4, 5), sep = "+")

    private data class Emp(val name: String, val dept: String, val age: Int)

    private fun comparatorsProbe(): String {
        val emps = listOf(Emp("bo", "ops", 30), Emp("al", "dev", 25), Emp("cy", "dev", 30), Emp("di", "ops", 25))
        val byDeptThenAge = emps.sortedWith(compareBy<Emp> { it.dept }.thenBy { it.age }).joinToString(",") { it.name }
        val byAgeDescThenName = emps.sortedWith(compareByDescending<Emp> { it.age }.thenBy { it.name }).joinToString(",") { it.name }
        val reversed = emps.sortedWith(compareBy<Emp> { it.name }.reversed()).joinToString(",") { it.name }
        val byTwo = emps.sortedWith(compareBy({ it.dept }, { it.name })).joinToString(",") { it.name }
        return byDeptThenAge + "|" + byAgeDescThenName + "|" + reversed + "|" + byTwo
    }

    private class Money private constructor(val cents: Int) {
        companion object {
            operator fun invoke(euros: Int): Money = Money(euros * 100)

            fun zero(): Money = Money(0)
        }

        override fun toString(): String = "" + cents + "c"
    }

    private fun companionInvokeProbe(): String = "" + Money(3) + "|" + Money.zero() + "|" + Money(1).cents

    private class Config {
        lateinit var name: String
        var loads = 0
        val expensive: Int by lazy {
            loads += 1
            21 * 2
        }

        fun ready(): Boolean = this::name.isInitialized
    }

    private fun lateinitLazyProbe(): String {
        val c = Config()
        val before = c.ready()
        c.name = "cfg"
        val a = c.expensive
        val b = c.expensive
        return "" + before + c.ready() + "|" + c.name + "|" + a + b + "|" + c.loads
    }

    @Test
    fun `an inner class reads its outer, and is built from outside`() {
        assertEquals(
            innerClassProbe(),
            probe(
                """
                class Outer(val tag: String) {
                    private val secret = 5

                    inner class Inner(val n: Int) {
                        fun label(): String = tag + n + secret

                        fun outerTag(): String = this@Outer.tag.uppercase()
                    }

                    fun make(): Inner = Inner(7)
                }

                fun probe(): String {
                    val outer = Outer("t")
                    val other = outer.Inner(2)
                    return outer.make().label() + "|" + other.label() + "|" + other.outerTag()
                }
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
                    val second = counter.next()
                    return "" + first + "|" + second + "|" + counter.next()
                }
                """,
            ),
        )
    }

    @Test
    fun `function-typed values handed to map, filter, sortedBy and friends`() {
        assertEquals(
            functionValuesProbe(),
            probe(
                """
                fun twice(n: Int): Int = n * 2

                fun applyAll(xs: List<Int>, f: (Int) -> Int, keep: (Int) -> Boolean): List<Int> = xs.map(f).filter(keep)

                fun probe(): String {
                    val f: (Int) -> Int = ::twice
                    val g = { n: Int -> n + 1 }
                    val isEven: (Int) -> Boolean = { it % 2 == 0 }
                    val xs = listOf(3, 1, 2)
                    val key: (Int) -> Int = { -it }
                    return applyAll(xs, f, isEven).joinToString(",") + "|" + xs.map(g).joinToString(",") + "|" + xs.filter(isEven).size + "|" + xs.sortedBy(key).joinToString(",") + "|" + xs.any(isEven) + xs.count(isEven) + xs.first(isEven)
                }
                """,
            ),
        )
    }

    @Test
    fun `destructuring in for loops`() {
        assertEquals(
            forDestructuringProbe(),
            probe(
                """
                fun probe(): String {
                    val sb = StringBuilder()
                    for ((i, v) in listOf("a", "b").withIndex()) sb.append(i).append(v)
                    for ((k, v) in mapOf("x" to 1, "y" to 2)) sb.append(k).append(v)
                    for ((a, b) in listOf(1 to "p", 2 to "q")) sb.append(a).append(b)
                    for (i in listOf(4, 5).indices) sb.append(i)
                    return sb.toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `nested collections - getOrPut, counting, toMap, maxByOrNull, average, a limited joinToString`() {
        assertEquals(
            nestedCollectionsProbe(),
            probe(
                """
                fun probe(): String {
                    val groups = mutableMapOf<String, MutableList<Int>>()
                    for (n in listOf(1, 2, 3, 4, 5)) groups.getOrPut(if (n % 2 == 0) "even" else "odd") { mutableListOf() }.add(n)
                    val counts = mutableMapOf<Char, Int>()
                    for (c in "banana") counts[c] = (counts[c] ?: 0) + 1
                    val pairs = listOf("a" to 3, "b" to 1, "c" to 2)
                    val m = pairs.toMap()
                    val best = pairs.maxByOrNull { it.second }
                    val worst = pairs.minByOrNull { it.second }
                    val avg = listOf(1, 2, 3, 4).average()
                    val limited = (1..10).toList().joinToString(", ", "[", "]", 3, "...")
                    return groups.entries.joinToString(";") { it.key + "=" + it.value.joinToString("") } + "|" + counts.entries.joinToString(",") { "" + it.key + it.value } + "|" + m["b"] + m.size + "|" + best?.first + worst?.first + "|" + avg + "|" + limited + "|" + m.toList().sortedBy { it.second }.joinToString("") { it.first }
                }
                """,
            ),
        )
    }

    @Test
    fun `set algebra and list arithmetic`() {
        assertEquals(
            setAlgebraProbe(),
            probe(
                """
                fun probe(): String {
                    val a = setOf(1, 2, 3)
                    val b = setOf(3, 4)
                    val u = a union b
                    val i = a intersect b
                    val d = a subtract b
                    val plus = a + 9
                    val minus = a - 1
                    val list = listOf(1, 2, 2, 3) - listOf(2)
                    return u.sorted().joinToString("") + "|" + i.joinToString("") + "|" + d.sorted().joinToString("") + "|" + plus.size + minus.size + "|" + list.joinToString("") + "|" + a.containsAll(listOf(1, 3)) + (5 in a) + "|" + (listOf(1, 2) + listOf(3)).joinToString("")
                }
                """,
            ),
        )
    }

    @Test
    fun `a class with its own get, set, contains and iterator operators`() {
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

                    operator fun contains(p: Pair<Int, Int>): Boolean = p.first in 0 until w && p.second in 0 until h

                    operator fun iterator(): Iterator<Int> = cells.toList().iterator()
                }

                fun probe(): String {
                    val g = Grid(3, 2)
                    g[1, 0] = 5
                    g[2, 1] = 7
                    var sum = 0
                    for (v in g) sum += v
                    return "" + g[1, 0] + g[0, 0] + "|" + ((1 to 1) in g) + ((3 to 0) in g) + ((0 to 2) !in g) + "|" + sum
                }
                """,
            ),
        )
    }

    @Test
    fun `explicit iterators over a list, a set and a map, and removal through a mutable iterator`() {
        assertEquals(
            iteratorsProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = mutableListOf(1, 2, 3, 4, 5, 6)
                    val iter = xs.iterator()
                    var seen = ""
                    while (iter.hasNext()) {
                        val v = iter.next()
                        if (v % 2 == 0) iter.remove() else seen += v
                    }
                    val letters = setOf("a", "b", "c")
                    val si = letters.iterator()
                    var joined = ""
                    while (si.hasNext()) joined += si.next()
                    val m = mapOf("x" to 1, "y" to 2)
                    val mi = m.iterator()
                    var entries = ""
                    while (mi.hasNext()) {
                        val e = mi.next()
                        entries += e.key + "=" + e.value + ";"
                    }
                    return seen + "|" + xs.joinToString(",") + "|" + joined + "|" + entries
                }
                """,
            ),
        )
    }

    @Test
    fun `a lateinit read before its assignment throws`() {
        assertEquals(
            lateinitReadProbe(),
            probe(
                """
                class Holder {
                    lateinit var name: String

                    fun describe(): String =
                        try {
                            name
                        } catch (e: UninitializedPropertyAccessException) {
                            e.message ?: "?"
                        }
                }

                fun probe(): String {
                    val h = Holder()
                    val before = h.describe()
                    h.name = "ann"
                    val outside =
                        try {
                            Holder().name
                        } catch (e: UninitializedPropertyAccessException) {
                            "none"
                        }
                    return before + "|" + h.describe() + "|" + h.name.length + "|" + outside
                }
                """,
            ),
        )
    }

    @Test
    fun `a generic interface with a default, implemented and passed generically`() {
        assertEquals(
            genericInterfaceProbe(),
            probe(
                """
                interface Repo<T> {
                    fun get(id: Int): T?

                    fun all(): List<T>

                    fun count(): Int = all().size
                }

                class Names(private val items: List<String>) : Repo<String> {
                    override fun get(id: Int): String? = items.getOrNull(id)

                    override fun all(): List<String> = items
                }

                fun <T> describe(repo: Repo<T>): String = "" + repo.count() + ":" + repo.all().joinToString("+") + ":" + (repo.get(9) ?: "none")

                fun probe(): String {
                    val repo: Repo<String> = Names(listOf("ann", "bo"))
                    return describe(repo) + "|" + repo.get(1) + "|" + Names(emptyList()).count()
                }
                """,
            ),
        )
    }

    @Test
    fun `a third batch of string operations`() {
        assertEquals(
            stringBatchProbe(),
            probe(
                """
                fun probe(): String {
                    val s = "key=value; other=42"
                    val digits = s.filter { it.isDigit() }
                    val parts = s.split("; ").map { it.substringBefore("=") to it.substringAfter("=") }
                    val idx = "" + s.indexOf("=") + s.lastIndexOf("=") + s.indexOf("zz") + s.startsWith("key") + s.endsWith("42") + s.contains("other")
                    val chars = "abcdef".chunked(2).joinToString("-") + "|" + "abcdef".windowed(3).joinToString(",") + "|" + "hello".toCharArray().reversed().joinToString("") + "|" + "a1b2".count { it.isLetter() }
                    val padded = "7".padEnd(3, '.') + "|" + "x".padStart(3) + "|" + "Hello World".lowercase().replace(" ", "_") + "|" + "a,b;c".split(",", ";").size + "|" + "  ".isBlank() + "".isEmpty() + "|" + "abc".compareTo("abd").coerceIn(-1, 1)
                    return digits + "|" + parts.joinToString(",") { it.first + ":" + it.second } + "|" + idx + "|" + chars + "|" + padded
                }
                """,
            ),
        )
    }

    @Test
    fun `when with several conditions per branch, a subject binding, and no subject`() {
        assertEquals(
            whenProbe(),
            probe(
                """
                fun classify(n: Int, tags: List<Int>): String =
                    when (n) {
                        1, 2 -> "tiny"
                        in 3..5 -> "small"
                        in tags -> "tagged"
                        !in 0..100 -> "huge"
                        else -> "other"
                    }

                fun probe(): String {
                    val tags = listOf(42, 77)
                    val kinds = listOf(1, 4, 42, 500, 50).joinToString(",") { classify(it, tags) }
                    val v = 7
                    val parity = when { v % 2 == 0 -> "even"; v > 5 -> "big odd"; else -> "odd" }
                    val grade =
                        when (val score = v * 10) {
                            in 90..100 -> "A" + score
                            in 70..89 -> "B" + score
                            else -> "C" + score
                        }
                    return kinds + "|" + parity + "|" + grade
                }
                """,
            ),
        )
    }

    @Test
    fun `labelled returns from lambdas and a non-local return`() {
        assertEquals(
            labelledReturnsProbe(),
            probe(
                """
                fun probe(): String {
                    val sb = StringBuilder()
                    listOf(1, 2, 3, 4).forEach {
                        if (it == 2) return@forEach
                        sb.append(it)
                    }
                    val mapped = listOf(1, 2, 3).map { n ->
                        if (n == 2) return@map 0
                        n * 10
                    }
                    var found = -1
                    run loop@{
                        listOf(5, 6, 7).forEach { n ->
                            if (n == 6) {
                                found = n
                                return@loop
                            }
                        }
                    }
                    fun firstNegative(xs: List<Int>): Int {
                        xs.forEach { if (it < 0) return it }
                        return 0
                    }
                    return sb.toString() + "|" + mapped.joinToString(",") + "|" + found + "|" + firstNegative(listOf(1, -2, -3)) + firstNegative(listOf(1))
                }
                """,
            ),
        )
    }

    @Test
    fun `enum entries with bodies, an abstract member and entries`() {
        assertEquals(
            enumBodiesProbe(),
            probe(
                """
                enum class Op(val symbol: String) {
                    ADD("+") {
                        override fun apply(a: Int, b: Int): Int = a + b
                    },
                    MUL("*") {
                        override fun apply(a: Int, b: Int): Int = a * b
                    };

                    abstract fun apply(a: Int, b: Int): Int

                    fun describe(a: Int, b: Int): String = "" + a + symbol + b + "=" + apply(a, b)
                }

                fun probe(): String = Op.ADD.describe(2, 3) + "|" + Op.MUL.describe(2, 3) + "|" + Op.entries.joinToString(",") { it.symbol } + "|" + Op.valueOf("MUL").apply(4, 5)
                """,
            ),
        )
    }

    @Test
    fun `a vararg before named parameters`() {
        assertEquals(
            varargTailProbe(),
            probe(
                """
                fun join(vararg xs: Int, sep: String = ",", wrap: Boolean = false): String {
                    val body = xs.joinToString(sep)
                    return if (wrap) "[" + body + "]" else body
                }

                fun probe(): String = join(1, 2, 3) + "|" + join(1, 2, sep = "-") + "|" + join(9, wrap = true) + "|" + join(sep = ";", wrap = true) + "|" + join(*intArrayOf(4, 5), sep = "+")
                """,
            ),
        )
    }

    @Test
    fun `comparators with thenBy, descending, reversed and two selectors`() {
        assertEquals(
            comparatorsProbe(),
            probe(
                """
                data class Emp(val name: String, val dept: String, val age: Int)

                fun probe(): String {
                    val emps = listOf(Emp("bo", "ops", 30), Emp("al", "dev", 25), Emp("cy", "dev", 30), Emp("di", "ops", 25))
                    val byDeptThenAge = emps.sortedWith(compareBy<Emp> { it.dept }.thenBy { it.age }).joinToString(",") { it.name }
                    val byAgeDescThenName = emps.sortedWith(compareByDescending<Emp> { it.age }.thenBy { it.name }).joinToString(",") { it.name }
                    val reversed = emps.sortedWith(compareBy<Emp> { it.name }.reversed()).joinToString(",") { it.name }
                    val byTwo = emps.sortedWith(compareBy({ it.dept }, { it.name })).joinToString(",") { it.name }
                    return byDeptThenAge + "|" + byAgeDescThenName + "|" + reversed + "|" + byTwo
                }
                """,
            ),
        )
    }

    @Test
    fun `a companion invoke factory over a private constructor`() {
        assertEquals(
            companionInvokeProbe(),
            probe(
                """
                class Money private constructor(val cents: Int) {
                    companion object {
                        operator fun invoke(euros: Int): Money = Money(euros * 100)

                        fun zero(): Money = Money(0)
                    }

                    override fun toString(): String = "" + cents + "c"
                }

                fun probe(): String = "" + Money(3) + "|" + Money.zero() + "|" + Money(1).cents
                """,
            ),
        )
    }

    @Test
    fun `lateinit with isInitialized, and a lazy that runs once`() {
        assertEquals(
            lateinitLazyProbe(),
            probe(
                """
                class Config {
                    lateinit var name: String
                    var loads = 0
                    val expensive: Int by lazy {
                        loads += 1
                        21 * 2
                    }

                    fun ready(): Boolean = this::name.isInitialized
                }

                fun probe(): String {
                    val c = Config()
                    val before = c.ready()
                    c.name = "cfg"
                    val a = c.expensive
                    val b = c.expensive
                    return "" + before + c.ready() + "|" + c.name + "|" + a + b + "|" + c.loads
                }
                """,
            ),
        )
    }
}
