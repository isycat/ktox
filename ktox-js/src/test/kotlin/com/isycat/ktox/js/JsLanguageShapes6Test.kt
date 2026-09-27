package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.reflect.KProperty
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The js face of CppLanguageShapes6Test: a sixth set of everyday Kotlin shapes (arrays, regular expressions, strings and characters, delegation, bounded generics, closures, comparable data classes, maps keyed by data classes, interface defaults, try/finally, windows and folds, comparators, sets and list mutation, matrices), EXECUTED on V8. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class JsLanguageShapes6Test {
    private val tempDir: File = Files.createTempDirectory("ktox-js-shapes6").toFile()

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

    private fun arraysProbe(): String {
        val a = IntArray(4) { it * it }
        val names = arrayOf("b", "c", "a")
        names.sort()
        val grid = Array(2) { IntArray(3) { 0 } }
        grid[1][2] = 7
        var total = 0
        for (i in a.indices) total += a[i]
        val sorted = intArrayOf(3, 1, 2).sortedArray()
        return "" + a.size + "," + total + "," + a.contentToString() + "|" + names.joinToString("") + "," + names.size + "|" + grid[1][2] + grid[0][0] + grid.size + "|" + sorted.contentToString() + "," + a.last() + a.first() + "," + (5 in a)
    }

    private fun regexProbe(): String {
        val re = Regex("([a-z]+)-(\\d+)")
        val m = re.find("item-42 and box-7")
        val all = re.findAll("item-42 and box-7").map { it.groupValues[2] }.toList()
        val whole = Regex("\\d+").matchEntire("123") != null
        val partial = Regex("\\d+").matchEntire("12a") == null
        val replaced = "a1b22c333".replace(Regex("\\d+")) { it.value.length.toString() }
        val parts = "one, two;three".split(Regex("[,;]\\s*"))
        val has = Regex("^b").containsMatchIn("box")
        return "" + m?.groupValues?.get(1) + m?.value + "|" + all + "|" + whole + partial + "|" + replaced + "|" + parts + "|" + has + Regex("x").matches("x") + "x1".matches(Regex("x\\d"))
    }

    private fun stringsProbe(): String {
        val s = "Hello, World"
        val padded = "7".padStart(3, '0') + "|" + "ab".padEnd(4, '.') + "|"
        val f = "%d-%s".format(5, "x") + "|" + "%05d".format(42) + "|" + "%3d|%-3d|".format(7, 7)
        val lines = "a\nb\nc".lines().size
        val pre = "prefix_name".removePrefix("prefix_") + "name.txt".removeSuffix(".txt")
        val last = "a.b.c".substringBeforeLast('.') + "," + "a.b.c".substringAfterLast('.')
        val eq = "ABC".equals("abc", ignoreCase = true)
        val letters = s.count { it.isLetter() }
        val onlyL = s.filter { it == 'l' }
        val chars = "dcba".toCharArray().sorted().joinToString("")
        val idx = s.indexOf("o", 5)
        val cap = "word".replaceFirstChar { it.uppercase() }
        return padded + f + lines + "|" + pre + "|" + last + "|" + eq + letters + onlyL + "|" + chars + idx + cap + "|" + s.lowercase() + s.uppercase().reversed() + "|" + "ab".repeat(3) + s.length
    }

    private fun charsProbe(): String {
        val c = 'a' + 2
        val d = 'z' - 'a'
        var run = ""
        for (ch in 'a'..'e') run += ch
        val code = 'A'.code
        val back = (code + 1).toChar()
        val n = '7'.digitToInt() + '3'.digitToInt()
        val kinds = "" + 'x'.isLetter() + '9'.isDigit() + 'Q'.isUpperCase() + ' '.isWhitespace()
        val cmp = ('b' > 'a') && ('a' < 'b')
        val inStr = 'l' in "hello"
        val up = 'q'.uppercaseChar()
        return "" + c + d + "|" + run + "|" + code + back + n + "|" + kinds + cmp + inStr + up + "|" + 'a'.compareTo('c') + ('c' - 1)
    }

    private interface Repo {
        fun load(id: Int): String

        fun save(
            id: Int,
            v: String,
        ): Boolean

        fun describe(): String = "repo"
    }

    private class MemRepo : Repo {
        private val data = mutableMapOf<Int, String>()

        override fun load(id: Int): String = data[id] ?: "?"

        override fun save(
            id: Int,
            v: String,
        ): Boolean {
            data[id] = v
            return true
        }
    }

    private class Logged(private val base: Repo) : Repo by base {
        val log = mutableListOf<String>()

        override fun save(
            id: Int,
            v: String,
        ): Boolean {
            log.add("save" + id)
            return base.save(id, v)
        }

        override fun describe(): String = "logged:" + base.describe()
    }

    private fun delegationProbe(): String {
        val r = Logged(MemRepo())
        r.save(1, "a")
        r.save(2, "b")
        return r.load(1) + r.load(3) + "|" + r.log + "|" + r.describe()
    }

    private class Counted(private var value: Int) {
        var reads = 0

        operator fun getValue(
            thisRef: Any?,
            property: KProperty<*>,
        ): Int {
            reads += 1
            return value
        }

        operator fun setValue(
            thisRef: Any?,
            property: KProperty<*>,
            v: Int,
        ) {
            value = v
        }
    }

    private class Holder {
        val counted = Counted(10)
        var x: Int by counted
        val heavy: String by lazy { "built" + x }
        val name: String by lazy { "n" }
    }

    private fun propertyDelegationProbe(): String {
        val h = Holder()
        val a = h.x
        h.x = 5
        val b = h.x
        return "" + a + b + h.counted.reads + "|" + h.heavy + h.heavy + "|" + h.name
    }

    private fun <T : Comparable<T>> List<T>.topN(n: Int): List<T> = sortedDescending().take(n)

    private class Box<T : Number>(val items: List<T>) {
        fun total(): Double = items.sumOf { it.toDouble() }

        fun <R> mapAll(f: (T) -> R): List<R> = items.map(f)
    }

    private fun <T> swap(p: Pair<T, T>): Pair<T, T> = Pair(p.second, p.first)

    private fun <T> firstOr(
        xs: List<T>,
        fallback: T,
    ): T = if (xs.isEmpty()) fallback else xs[0]

    private fun <T, R : Comparable<R>> maxOfBy(
        xs: List<T>,
        key: (T) -> R,
    ): T? = xs.maxByOrNull(key)

    private fun boundedGenericsProbe(): String {
        val top = listOf(3, 9, 1, 7).topN(2)
        val box = Box(listOf(1, 2, 3))
        val strs = box.mapAll { "<" + it + ">" }
        val sw = swap(Pair("a", "b"))
        val f = firstOr(listOf<String>(), "none") + firstOr(listOf("x"), "none")
        val longest = maxOfBy(listOf("aa", "b", "ccc")) { it.length }
        return "" + top + "|" + box.total() + strs + "|" + sw.first + sw.second + "|" + f + "|" + longest + listOf("bb", "a").topN(1)
    }

    private fun counter(): () -> Int {
        var n = 0
        return {
            n += 1
            n
        }
    }

    private tailrec fun gcd(
        a: Int,
        b: Int,
    ): Int = if (b == 0) a else gcd(b, a % b)

    private fun isEven(x: Int): Boolean = x % 2 == 0

    private fun twice(f: (Int) -> Int): (Int) -> Int = { f(f(it)) }

    private fun closuresProbe(): String {
        val c = counter()
        c()
        c()
        fun local(x: Int): Int = if (x <= 1) 1 else x * local(x - 1)
        var acc = ""
        listOf(1, 2, 3).forEach { acc += it * 2 }
        val evens = listOf(1, 2, 3, 4).filter(::isEven)
        val add3 = { x: Int -> x + 3 }
        val plus6 = twice(add3)
        val fns = listOf<(Int) -> Int>({ it + 1 }, { it * 10 })
        return "" + c() + "|" + gcd(48, 18) + local(5) + "|" + acc + evens + "|" + plus6(1) + fns.map { it(2) } + "|" + listOf("a", "bb").map(String::length)
    }

    private data class Version(
        val major: Int,
        val minor: Int,
    ) : Comparable<Version> {
        override fun compareTo(other: Version): Int = compareValuesBy(this, other, { it.major }, { it.minor })

        override fun toString(): String = "" + major + "." + minor
    }

    private fun comparableProbe(): String {
        val vs = listOf(Version(1, 2), Version(0, 9), Version(1, 0))
        val sorted = vs.sorted()
        val desc = vs.sortedDescending()
        val mx = vs.max()
        val mn = vs.minOrNull()
        val cmp = Version(1, 0) < Version(1, 2)
        val between = Version(1, 1) in Version(1, 0)..Version(1, 2)
        val clamped = 15.coerceIn(1, 10)
        val biggest = maxOf(Version(2, 0), Version(1, 9))
        return "" + sorted + "|" + desc + "|" + mx + mn + "|" + cmp + between + "|" + clamped + biggest + "|" + vs.sortedWith(compareBy({ it.minor }, { it.major }))
    }

    private data class Pos(
        val x: Int,
        val y: Int,
    )

    private fun mapsProbe(): String {
        val counts = mutableMapOf<Pos, Int>()
        for (p in listOf(Pos(0, 0), Pos(1, 1), Pos(0, 0))) counts[p] = (counts[p] ?: 0) + 1
        val names = mutableMapOf<String, MutableList<Int>>()
        names.getOrPut("a") { mutableListOf() }.add(1)
        names.getOrPut("a") { mutableListOf() }.add(2)
        val doubled = counts.mapValues { it.value * 2 }
        val big = counts.filterKeys { it.x == 0 }
        val order = mapOf("b" to 2, "a" to 3, "c" to 1).entries.sortedByDescending { it.value }.map { it.key }
        val merged = mapOf("k" to 1) + mapOf("j" to 2)
        val less = merged - "k"
        val sum = merged.values.sum()
        val keys = merged.keys.sorted()
        var walk = ""
        for ((k, v) in mapOf("p" to 1, "q" to 2)) walk += k + v
        return "" + counts[Pos(0, 0)] + counts.size + "|" + names["a"] + "|" + doubled[Pos(1, 1)] + big.size + "|" + order + "|" + merged.size + less + sum + keys + "|" + walk + counts.containsKey(Pos(9, 9)) + (Pos(1, 1) in counts)
    }

    private interface Greeter {
        fun greet(): String = "hi"
    }

    private interface Namer {
        fun greet(): String = "name"

        fun tag(): String = "N"
    }

    private class Both : Greeter, Namer {
        override fun greet(): String = super<Greeter>.greet() + "+" + super<Namer>.greet()
    }

    private abstract class Report {
        protected abstract fun body(): String

        open fun title(): String = "report"

        fun render(): String = title() + ":" + body() + ":" + footer()

        private fun footer(): String = "end"
    }

    private class Sales : Report() {
        override fun body(): String = "sales"

        override fun title(): String = "S-" + super.title()
    }

    private open class Base {
        open fun who(): String = "base"

        fun call(): String = who()
    }

    private class Derived : Base() {
        override fun who(): String = "derived+" + super.who()
    }

    private fun defaultsAndSuperProbe(): String = Both().greet() + Both().tag() + "|" + Sales().render() + "|" + Derived().call() + Base().call()

    private class AppError(
        message: String,
        cause: Throwable? = null,
    ) : Exception(message, cause)

    private fun risky(
        n: Int,
        log: MutableList<String>,
    ): Int {
        try {
            log.add("try" + n)
            if (n == 0) throw IllegalArgumentException("zero")
            return n * 2
        } catch (e: IllegalArgumentException) {
            log.add("catch:" + e.message)
            return -1
        } finally {
            log.add("finally" + n)
        }
    }

    private fun wrap(): String =
        try {
            try {
                throw IllegalStateException("inner")
            } finally {
            }
        } catch (e: IllegalStateException) {
            try {
                throw AppError("outer", e)
            } catch (a: AppError) {
                a.message + "<-" + (a.cause?.message ?: "none")
            }
        }

    private fun order(): String {
        val log = mutableListOf<String>()
        val r =
            try {
                log.add("a")
                1
            } finally {
                log.add("b")
            }
        return "" + r + log
    }

    private fun finallyProbe(): String {
        val log = mutableListOf<String>()
        val a = risky(3, log)
        val b = risky(0, log)
        val c =
            try {
                (null as String?) ?: throw AppError("elvis")
            } catch (e: AppError) {
                e.message
            }
        return "" + a + b + "|" + log + "|" + wrap() + "|" + order() + "|" + c
    }

    private fun windowsProbe(): String {
        val xs = listOf(1, 2, 3, 4, 5)
        val w2 = xs.windowed(2)
        val w3 = xs.windowed(3, 2, partialWindows = true)
        val ch = xs.chunked(2)
        val zn = xs.zipWithNext { a, b -> b - a }
        val fmi = listOf("ab", "c").flatMapIndexed { i, s -> s.map { "" + i + it } }
        val rf = xs.runningFold(0) { acc, x -> acc + x }
        val rr = xs.runningReduce { acc, x -> acc * x }
        val fr = xs.foldRight("") { x, acc -> acc + x }
        val (ev, od) = xs.partition { it % 2 == 0 }
        val aw = listOf("a", "bb").associateWith { it.length }
        val tw = xs.takeWhile { it < 3 } + xs.dropWhile { it < 4 }
        val sm = xs.sumOf { it * it }
        val sc = xs.scan(1) { acc, x -> acc * x }
        return "" + w2 + "|" + w3 + "|" + ch + zn + "|" + fmi + "|" + rf + rr + "|" + fr + ev + od + "|" + aw + tw + sm + "|" + sc.last() + xs.reduce { a, b -> a + b }
    }

    private data class Emp(
        val name: String,
        val age: Int,
        val dept: String,
    )

    private fun comparatorsProbe(): String {
        val es = listOf(Emp("bo", 30, "y"), Emp("al", 25, "x"), Emp("cy", 30, "x"))
        val byAge =
            object : Comparator<Emp> {
                override fun compare(
                    a: Emp,
                    b: Emp,
                ): Int = a.age - b.age
            }
        val lam = Comparator<Emp> { a, b -> a.name.compareTo(b.name) }
        val chain = compareBy<Emp> { it.dept }.thenByDescending { it.age }.thenBy { it.name }
        val s1 = es.sortedWith(byAge).map { it.name }
        val s2 = es.sortedWith(lam.reversed()).map { it.name }
        val s3 = es.sortedWith(chain).map { it.name }
        val oldest = es.maxWithOrNull(byAge)?.name
        val youngest = es.minWithOrNull(compareBy { it.age })?.name
        val sortedNames = es.map { it.name }.sortedWith(naturalOrder<String>().reversed())
        return "" + s1 + s2 + "|" + s3 + "|" + oldest + youngest + "|" + sortedNames + "|" + listOf(3, 1, 2).sortedWith(reverseOrder())
    }

    private fun setsProbe(): String {
        val a = setOf(1, 2, 3)
        val b = setOf(3, 4)
        val u = a union b
        val i = a intersect b
        val d = a subtract b
        val all = a.containsAll(listOf(1, 2))
        val ms = a.toMutableSet()
        ms.retainAll(listOf(2, 3, 9))
        ms.add(2)
        val ml = mutableListOf(5, 6, 7, 8)
        ml.removeAll { it % 2 == 0 }
        ml.add(0, 1)
        ml[1] = 55
        ml.removeAt(ml.size - 1)
        ml.addAll(listOf(9, 9))
        val idx = "" + ml.indexOf(9) + ml.lastIndexOf(9) + ml.indexOf(42)
        val sub = listOf(1, 2, 3, 4).subList(1, 3)
        val rev = mutableListOf(1, 2, 3)
        rev.reverse()
        val filled = MutableList(3) { 0 }
        filled.fill(4)
        val swapped = mutableListOf("a", "b", "c")
        val t = swapped[0]
        swapped[0] = swapped[2]
        swapped[2] = t
        return "" + u + i + d + all + "|" + ms.sorted() + "|" + ml + idx + "|" + sub + rev + filled + swapped + "|" + (a - 1) + (a + 7).size + listOf(1, 2, 2).toSet().size
    }

    private fun transpose(m: List<List<Int>>): List<List<Int>> = List(m[0].size) { c -> List(m.size) { r -> m[r][c] } }

    private fun matricesProbe(): String {
        val m = listOf(listOf(1, 2, 3), listOf(4, 5, 6))
        val t = transpose(m)
        val grid = Array(3) { IntArray(3) { 0 } }
        for (i in 0 until 3) for (j in 0 until 3) grid[i][j] = i * 3 + j
        var diag = 0
        for (i in grid.indices) diag += grid[i][i]
        var evens = ""
        for (i in 0 until 10 step 3) evens += i
        var down = ""
        for (i in 5 downTo 1 step 2) down += i
        var rev = ""
        for (i in m.indices.reversed()) rev += m[i].last()
        var skipped = 0
        rows@ for (row in m) {
            for (v in row) {
                if (v == 2) continue@rows
                skipped += v
            }
        }
        val flat = m.flatten()
        val sums = m.map { it.sum() }
        val col = m.map { it[1] }
        return "" + t + "|" + diag + grid[2].contentToString() + "|" + evens + down + rev + "|" + skipped + flat + sums + col + m.lastIndex + m[0].indices.last
    }

    @Test
    fun `arrays - IntArray, Array of String, a 2D grid, sort and contentToString`() {
        assertEquals(
            arraysProbe(),
            probe(
                """
                fun probe(): String {
                    val a = IntArray(4) { it * it }
                    val names = arrayOf("b", "c", "a")
                    names.sort()
                    val grid = Array(2) { IntArray(3) { 0 } }
                    grid[1][2] = 7
                    var total = 0
                    for (i in a.indices) total += a[i]
                    val sorted = intArrayOf(3, 1, 2).sortedArray()
                    return "" + a.size + "," + total + "," + a.contentToString() + "|" + names.joinToString("") + "," + names.size + "|" + grid[1][2] + grid[0][0] + grid.size + "|" + sorted.contentToString() + "," + a.last() + a.first() + "," + (5 in a)
                }
                """,
            ),
        )
    }

    @Test
    fun `regular expressions - find, findAll, matchEntire, replace with a lambda, split and containsMatchIn`() {
        assertEquals(
            regexProbe(),
            probe(
                """
                fun probe(): String {
                    val re = Regex("([a-z]+)-(\\d+)")
                    val m = re.find("item-42 and box-7")
                    val all = re.findAll("item-42 and box-7").map { it.groupValues[2] }.toList()
                    val whole = Regex("\\d+").matchEntire("123") != null
                    val partial = Regex("\\d+").matchEntire("12a") == null
                    val replaced = "a1b22c333".replace(Regex("\\d+")) { it.value.length.toString() }
                    val parts = "one, two;three".split(Regex("[,;]\\s*"))
                    val has = Regex("^b").containsMatchIn("box")
                    return "" + m?.groupValues?.get(1) + m?.value + "|" + all + "|" + whole + partial + "|" + replaced + "|" + parts + "|" + has + Regex("x").matches("x") + "x1".matches(Regex("x\\d"))
                }
                """,
            ),
        )
    }

    @Test
    fun `strings - padding, format, lines, prefixes, substringBeforeLast, ignoreCase, filter and count, sorted chars, indexOf from`() {
        assertEquals(
            stringsProbe(),
            probe(
                """
                fun probe(): String {
                    val s = "Hello, World"
                    val padded = "7".padStart(3, '0') + "|" + "ab".padEnd(4, '.') + "|"
                    val f = "%d-%s".format(5, "x") + "|" + "%05d".format(42) + "|" + "%3d|%-3d|".format(7, 7)
                    val lines = "a\nb\nc".lines().size
                    val pre = "prefix_name".removePrefix("prefix_") + "name.txt".removeSuffix(".txt")
                    val last = "a.b.c".substringBeforeLast('.') + "," + "a.b.c".substringAfterLast('.')
                    val eq = "ABC".equals("abc", ignoreCase = true)
                    val letters = s.count { it.isLetter() }
                    val onlyL = s.filter { it == 'l' }
                    val chars = "dcba".toCharArray().sorted().joinToString("")
                    val idx = s.indexOf("o", 5)
                    val cap = "word".replaceFirstChar { it.uppercase() }
                    return padded + f + lines + "|" + pre + "|" + last + "|" + eq + letters + onlyL + "|" + chars + idx + cap + "|" + s.lowercase() + s.uppercase().reversed() + "|" + "ab".repeat(3) + s.length
                }
                """,
            ),
        )
    }

    @Test
    fun `characters - arithmetic, ranges, code and toChar, digitToInt, kinds, comparisons and membership`() {
        assertEquals(
            charsProbe(),
            probe(
                """
                fun probe(): String {
                    val c = 'a' + 2
                    val d = 'z' - 'a'
                    var run = ""
                    for (ch in 'a'..'e') run += ch
                    val code = 'A'.code
                    val back = (code + 1).toChar()
                    val n = '7'.digitToInt() + '3'.digitToInt()
                    val kinds = "" + 'x'.isLetter() + '9'.isDigit() + 'Q'.isUpperCase() + ' '.isWhitespace()
                    val cmp = ('b' > 'a') && ('a' < 'b')
                    val inStr = 'l' in "hello"
                    val up = 'q'.uppercaseChar()
                    return "" + c + d + "|" + run + "|" + code + back + n + "|" + kinds + cmp + inStr + up + "|" + 'a'.compareTo('c') + ('c' - 1)
                }
                """,
            ),
        )
    }

    @Test
    fun `interface delegation - a class implements an interface by a delegate and overrides some of it`() {
        assertEquals(
            delegationProbe(),
            probe(
                """
                interface Repo {
                    fun load(id: Int): String
                    fun save(id: Int, v: String): Boolean
                    fun describe(): String = "repo"
                }

                class MemRepo : Repo {
                    private val data = mutableMapOf<Int, String>()
                    override fun load(id: Int): String = data[id] ?: "?"
                    override fun save(id: Int, v: String): Boolean {
                        data[id] = v
                        return true
                    }
                }

                class Logged(private val base: Repo) : Repo by base {
                    val log = mutableListOf<String>()
                    override fun save(id: Int, v: String): Boolean {
                        log.add("save" + id)
                        return base.save(id, v)
                    }
                    override fun describe(): String = "logged:" + base.describe()
                }

                fun probe(): String {
                    val r = Logged(MemRepo())
                    r.save(1, "a")
                    r.save(2, "b")
                    return r.load(1) + r.load(3) + "|" + r.log + "|" + r.describe()
                }
                """,
            ),
        )
    }

    @Test
    fun `property delegation - a custom getValue and setValue delegate, and lazy`() {
        assertEquals(
            propertyDelegationProbe(),
            probe(
                """
                import kotlin.reflect.KProperty

                class Counted(private var value: Int) {
                    var reads = 0
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): Int {
                        reads += 1
                        return value
                    }
                    operator fun setValue(thisRef: Any?, property: KProperty<*>, v: Int) {
                        value = v
                    }
                }

                class Holder {
                    val counted = Counted(10)
                    var x: Int by counted
                    val heavy: String by lazy { "built" + x }
                    val name: String by lazy { "n" }
                }

                fun probe(): String {
                    val h = Holder()
                    val a = h.x
                    h.x = 5
                    val b = h.x
                    return "" + a + b + h.counted.reads + "|" + h.heavy + h.heavy + "|" + h.name
                }
                """,
            ),
        )
    }

    @Test
    fun `bounded generics - a Comparable bound on an extension, a Number bound on a class, a generic member, swap and maxBy`() {
        assertEquals(
            boundedGenericsProbe(),
            probe(
                """
                fun <T : Comparable<T>> List<T>.topN(n: Int): List<T> = sortedDescending().take(n)

                class Box<T : Number>(val items: List<T>) {
                    fun total(): Double = items.sumOf { it.toDouble() }
                    fun <R> mapAll(f: (T) -> R): List<R> = items.map(f)
                }

                fun <T> swap(p: Pair<T, T>): Pair<T, T> = Pair(p.second, p.first)

                fun <T> firstOr(xs: List<T>, fallback: T): T = if (xs.isEmpty()) fallback else xs[0]

                fun <T, R : Comparable<R>> maxOfBy(xs: List<T>, key: (T) -> R): T? = xs.maxByOrNull(key)

                fun probe(): String {
                    val top = listOf(3, 9, 1, 7).topN(2)
                    val box = Box(listOf(1, 2, 3))
                    val strs = box.mapAll { "<" + it + ">" }
                    val sw = swap(Pair("a", "b"))
                    val f = firstOr(listOf<String>(), "none") + firstOr(listOf("x"), "none")
                    val longest = maxOfBy(listOf("aa", "b", "ccc")) { it.length }
                    return "" + top + "|" + box.total() + strs + "|" + sw.first + sw.second + "|" + f + "|" + longest + listOf("bb", "a").topN(1)
                }
                """,
            ),
        )
    }

    @Test
    fun `closures and local functions - a counter closure, tailrec, a recursive local, function references and composition`() {
        assertEquals(
            closuresProbe(),
            probe(
                """
                fun counter(): () -> Int {
                    var n = 0
                    return {
                        n += 1
                        n
                    }
                }

                tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

                fun isEven(x: Int): Boolean = x % 2 == 0

                fun twice(f: (Int) -> Int): (Int) -> Int = { f(f(it)) }

                fun probe(): String {
                    val c = counter()
                    c()
                    c()
                    fun local(x: Int): Int = if (x <= 1) 1 else x * local(x - 1)
                    var acc = ""
                    listOf(1, 2, 3).forEach { acc += it * 2 }
                    val evens = listOf(1, 2, 3, 4).filter(::isEven)
                    val add3 = { x: Int -> x + 3 }
                    val plus6 = twice(add3)
                    val fns = listOf<(Int) -> Int>({ it + 1 }, { it * 10 })
                    return "" + c() + "|" + gcd(48, 18) + local(5) + "|" + acc + evens + "|" + plus6(1) + fns.map { it(2) } + "|" + listOf("a", "bb").map(String::length)
                }
                """,
            ),
        )
    }

    @Test
    fun `comparable data classes - sorted, max, comparisons, a range of them, coerceIn and maxOf`() {
        assertEquals(
            comparableProbe(),
            probe(
                """
                data class Version(val major: Int, val minor: Int) : Comparable<Version> {
                    override fun compareTo(other: Version): Int = compareValuesBy(this, other, { it.major }, { it.minor })
                    override fun toString(): String = "" + major + "." + minor
                }

                fun probe(): String {
                    val vs = listOf(Version(1, 2), Version(0, 9), Version(1, 0))
                    val sorted = vs.sorted()
                    val desc = vs.sortedDescending()
                    val mx = vs.max()
                    val mn = vs.minOrNull()
                    val cmp = Version(1, 0) < Version(1, 2)
                    val between = Version(1, 1) in Version(1, 0)..Version(1, 2)
                    val clamped = 15.coerceIn(1, 10)
                    val biggest = maxOf(Version(2, 0), Version(1, 9))
                    return "" + sorted + "|" + desc + "|" + mx + mn + "|" + cmp + between + "|" + clamped + biggest + "|" + vs.sortedWith(compareBy({ it.minor }, { it.major }))
                }
                """,
            ),
        )
    }

    @Test
    fun `maps keyed by data classes - counting, getOrPut, mapValues, filterKeys, sorted entries, plus and minus, destructured walk`() {
        assertEquals(
            mapsProbe(),
            probe(
                """
                data class Pos(val x: Int, val y: Int)

                fun probe(): String {
                    val counts = mutableMapOf<Pos, Int>()
                    for (p in listOf(Pos(0, 0), Pos(1, 1), Pos(0, 0))) counts[p] = (counts[p] ?: 0) + 1
                    val names = mutableMapOf<String, MutableList<Int>>()
                    names.getOrPut("a") { mutableListOf() }.add(1)
                    names.getOrPut("a") { mutableListOf() }.add(2)
                    val doubled = counts.mapValues { it.value * 2 }
                    val big = counts.filterKeys { it.x == 0 }
                    val order = mapOf("b" to 2, "a" to 3, "c" to 1).entries.sortedByDescending { it.value }.map { it.key }
                    val merged = mapOf("k" to 1) + mapOf("j" to 2)
                    val less = merged - "k"
                    val sum = merged.values.sum()
                    val keys = merged.keys.sorted()
                    var walk = ""
                    for ((k, v) in mapOf("p" to 1, "q" to 2)) walk += k + v
                    return "" + counts[Pos(0, 0)] + counts.size + "|" + names["a"] + "|" + doubled[Pos(1, 1)] + big.size + "|" + order + "|" + merged.size + less + sum + keys + "|" + walk + counts.containsKey(Pos(9, 9)) + (Pos(1, 1) in counts)
                }
                """,
            ),
        )
    }

    @Test
    fun `interface defaults with super calls, an abstract template method with protected and private members, and super in an override`() {
        assertEquals(
            defaultsAndSuperProbe(),
            probe(
                """
                interface Greeter {
                    fun greet(): String = "hi"
                }

                interface Namer {
                    fun greet(): String = "name"
                    fun tag(): String = "N"
                }

                class Both : Greeter, Namer {
                    override fun greet(): String = super<Greeter>.greet() + "+" + super<Namer>.greet()
                }

                abstract class Report {
                    protected abstract fun body(): String
                    open fun title(): String = "report"
                    fun render(): String = title() + ":" + body() + ":" + footer()
                    private fun footer(): String = "end"
                }

                class Sales : Report() {
                    override fun body(): String = "sales"
                    override fun title(): String = "S-" + super.title()
                }

                open class Base {
                    open fun who(): String = "base"
                    fun call(): String = who()
                }

                class Derived : Base() {
                    override fun who(): String = "derived+" + super.who()
                }

                fun probe(): String = Both().greet() + Both().tag() + "|" + Sales().render() + "|" + Derived().call() + Base().call()
                """,
            ),
        )
    }

    @Test
    fun `try, catch and finally - ordering with returns, a rethrow with a cause, try as an expression, throw in an elvis`() {
        assertEquals(
            finallyProbe(),
            probe(
                """
                class AppError(message: String, cause: Throwable? = null) : Exception(message, cause)

                fun risky(n: Int, log: MutableList<String>): Int {
                    try {
                        log.add("try" + n)
                        if (n == 0) throw IllegalArgumentException("zero")
                        return n * 2
                    } catch (e: IllegalArgumentException) {
                        log.add("catch:" + e.message)
                        return -1
                    } finally {
                        log.add("finally" + n)
                    }
                }

                fun wrap(): String =
                    try {
                        try {
                            throw IllegalStateException("inner")
                        } finally {
                        }
                    } catch (e: IllegalStateException) {
                        try {
                            throw AppError("outer", e)
                        } catch (a: AppError) {
                            a.message + "<-" + (a.cause?.message ?: "none")
                        }
                    }

                fun order(): String {
                    val log = mutableListOf<String>()
                    val r =
                        try {
                            log.add("a")
                            1
                        } finally {
                            log.add("b")
                        }
                    return "" + r + log
                }

                fun probe(): String {
                    val log = mutableListOf<String>()
                    val a = risky(3, log)
                    val b = risky(0, log)
                    val c =
                        try {
                            (null as String?) ?: throw AppError("elvis")
                        } catch (e: AppError) {
                            e.message
                        }
                    return "" + a + b + "|" + log + "|" + wrap() + "|" + order() + "|" + c
                }
                """,
            ),
        )
    }

    @Test
    fun `windows and folds - windowed, chunked, zipWithNext, flatMapIndexed, runningFold, runningReduce, foldRight, partition, associateWith, scan`() {
        assertEquals(
            windowsProbe(),
            probe(
                """
                fun probe(): String {
                    val xs = listOf(1, 2, 3, 4, 5)
                    val w2 = xs.windowed(2)
                    val w3 = xs.windowed(3, 2, partialWindows = true)
                    val ch = xs.chunked(2)
                    val zn = xs.zipWithNext { a, b -> b - a }
                    val fmi = listOf("ab", "c").flatMapIndexed { i, s -> s.map { "" + i + it } }
                    val rf = xs.runningFold(0) { acc, x -> acc + x }
                    val rr = xs.runningReduce { acc, x -> acc * x }
                    val fr = xs.foldRight("") { x, acc -> acc + x }
                    val (ev, od) = xs.partition { it % 2 == 0 }
                    val aw = listOf("a", "bb").associateWith { it.length }
                    val tw = xs.takeWhile { it < 3 } + xs.dropWhile { it < 4 }
                    val sm = xs.sumOf { it * it }
                    val sc = xs.scan(1) { acc, x -> acc * x }
                    return "" + w2 + "|" + w3 + "|" + ch + zn + "|" + fmi + "|" + rf + rr + "|" + fr + ev + od + "|" + aw + tw + sm + "|" + sc.last() + xs.reduce { a, b -> a + b }
                }
                """,
            ),
        )
    }

    @Test
    fun `comparators - an object, a lambda, compareBy chains, reversed, maxWith and minWith, naturalOrder and reverseOrder`() {
        assertEquals(
            comparatorsProbe(),
            probe(
                """
                data class Emp(val name: String, val age: Int, val dept: String)

                fun probe(): String {
                    val es = listOf(Emp("bo", 30, "y"), Emp("al", 25, "x"), Emp("cy", 30, "x"))
                    val byAge = object : Comparator<Emp> {
                        override fun compare(a: Emp, b: Emp): Int = a.age - b.age
                    }
                    val lam = Comparator<Emp> { a, b -> a.name.compareTo(b.name) }
                    val chain = compareBy<Emp> { it.dept }.thenByDescending { it.age }.thenBy { it.name }
                    val s1 = es.sortedWith(byAge).map { it.name }
                    val s2 = es.sortedWith(lam.reversed()).map { it.name }
                    val s3 = es.sortedWith(chain).map { it.name }
                    val oldest = es.maxWithOrNull(byAge)?.name
                    val youngest = es.minWithOrNull(compareBy { it.age })?.name
                    val sortedNames = es.map { it.name }.sortedWith(naturalOrder<String>().reversed())
                    return "" + s1 + s2 + "|" + s3 + "|" + oldest + youngest + "|" + sortedNames + "|" + listOf(3, 1, 2).sortedWith(reverseOrder())
                }
                """,
            ),
        )
    }

    @Test
    fun `sets and list mutation - union, intersect, subtract, retainAll, removeAll, add at, set, removeAt, indexOf, subList, reverse, fill, swap`() {
        assertEquals(
            setsProbe(),
            probe(
                """
                fun probe(): String {
                    val a = setOf(1, 2, 3)
                    val b = setOf(3, 4)
                    val u = a union b
                    val i = a intersect b
                    val d = a subtract b
                    val all = a.containsAll(listOf(1, 2))
                    val ms = a.toMutableSet()
                    ms.retainAll(listOf(2, 3, 9))
                    ms.add(2)
                    val ml = mutableListOf(5, 6, 7, 8)
                    ml.removeAll { it % 2 == 0 }
                    ml.add(0, 1)
                    ml[1] = 55
                    ml.removeAt(ml.size - 1)
                    ml.addAll(listOf(9, 9))
                    val idx = "" + ml.indexOf(9) + ml.lastIndexOf(9) + ml.indexOf(42)
                    val sub = listOf(1, 2, 3, 4).subList(1, 3)
                    val rev = mutableListOf(1, 2, 3)
                    rev.reverse()
                    val filled = MutableList(3) { 0 }
                    filled.fill(4)
                    val swapped = mutableListOf("a", "b", "c")
                    val t = swapped[0]
                    swapped[0] = swapped[2]
                    swapped[2] = t
                    return "" + u + i + d + all + "|" + ms.sorted() + "|" + ml + idx + "|" + sub + rev + filled + swapped + "|" + (a - 1) + (a + 7).size + listOf(1, 2, 2).toSet().size
                }
                """,
            ),
        )
    }

    @Test
    fun `matrices and loops - transpose, a 2D IntArray, stepped and downward ranges, reversed indices, a labelled continue, flatten`() {
        assertEquals(
            matricesProbe(),
            probe(
                """
                fun transpose(m: List<List<Int>>): List<List<Int>> = List(m[0].size) { c -> List(m.size) { r -> m[r][c] } }

                fun probe(): String {
                    val m = listOf(listOf(1, 2, 3), listOf(4, 5, 6))
                    val t = transpose(m)
                    val grid = Array(3) { IntArray(3) { 0 } }
                    for (i in 0 until 3) for (j in 0 until 3) grid[i][j] = i * 3 + j
                    var diag = 0
                    for (i in grid.indices) diag += grid[i][i]
                    var evens = ""
                    for (i in 0 until 10 step 3) evens += i
                    var down = ""
                    for (i in 5 downTo 1 step 2) down += i
                    var rev = ""
                    for (i in m.indices.reversed()) rev += m[i].last()
                    var skipped = 0
                    rows@ for (row in m) {
                        for (v in row) {
                            if (v == 2) continue@rows
                            skipped += v
                        }
                    }
                    val flat = m.flatten()
                    val sums = m.map { it.sum() }
                    val col = m.map { it[1] }
                    return "" + t + "|" + diag + grid[2].contentToString() + "|" + evens + down + rev + "|" + skipped + flat + sums + col + m.lastIndex + m[0].indices.last
                }
                """,
            ),
        )
    }
}
