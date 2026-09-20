package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A collection HOLDS a null, EXECUTED under LuaJ.
 *
 * A lua table cannot hold a nil: the slot is simply absent, `#` stops at it and `pairs` never sees the key. So every
 * Kotlin collection with a nullable element type was silently WRONG - `listOf("a", null, "b")` had one element,
 * `mutableListOf<String?>().add(null)` stored nothing and the next add took its place, and a map entry with a null
 * value was not in the map at all. Nothing threw; the data was just gone.
 *
 * A null element is a value of its own now (the KTOX_NULL sentinel), which the runtime puts in on the way into a slot
 * and takes out on the way to anything that reads one. Js/CppNullElementTest run the same shapes, which those two
 * have always held.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaNullElementTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-null-element").toFile()

    private fun probe(body: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val source = "fun probe(): String {\n" + body.trimIndent() + "\n}\n"
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message}" }
    }

    @Test
    fun `a list literal keeps its null elements`() {
        val xs = listOf("a", null, "b")
        assertEquals(
            "${xs.size}|${xs.joinToString()}|${xs[1]}|${xs.contains(null)}|${xs.indexOf(null)}|$xs",
            probe(
                """
                val xs = listOf("a", null, "b")
                return "${'$'}{xs.size}|${'$'}{xs.joinToString()}|${'$'}{xs[1]}|${'$'}{xs.contains(null)}|" +
                    "${'$'}{xs.indexOf(null)}|${'$'}xs"
                """,
            ),
        )
    }

    @Test
    fun `a list of nothing but nulls has its length`() {
        val xs = listOf<String?>(null, null, null)
        assertEquals(
            "${xs.size}|${xs.count { it == null }}|${xs.isEmpty()}|${xs.last()}",
            probe(
                """
                val xs = listOf<String?>(null, null, null)
                return "${'$'}{xs.size}|${'$'}{xs.count { it == null }}|${'$'}{xs.isEmpty()}|${'$'}{xs.last()}"
                """,
            ),
        )
    }

    @Test
    fun `a mutable list stores a null where it was put`() {
        val xs = mutableListOf<String?>()
        xs.add(null)
        xs.add("z")
        xs.add(0, "head")
        val removed = xs.remove(null)
        assertEquals(
            "${xs.size}|${xs.joinToString()}|$removed|${xs[0]}",
            probe(
                """
                val xs = mutableListOf<String?>()
                xs.add(null)
                xs.add("z")
                xs.add(0, "head")
                val removed = xs.remove(null)
                return "${'$'}{xs.size}|${'$'}{xs.joinToString()}|${'$'}removed|${'$'}{xs[0]}"
                """,
            ),
        )
    }

    @Test
    fun `an array of nulls reads null in every slot`() {
        val slots = arrayOfNulls<String>(3)
        slots[1] = "one"
        val grown = arrayOf("a").copyOf(3)
        assertEquals(
            "${slots.size}|${slots[0] == null}|${slots[1]}|${grown[2] == null}|${slots.joinToString()}",
            probe(
                """
                val slots = arrayOfNulls<String>(3)
                slots[1] = "one"
                val grown = arrayOf("a").copyOf(3)
                return "${'$'}{slots.size}|${'$'}{slots[0] == null}|${'$'}{slots[1]}|${'$'}{grown[2] == null}|" +
                    "${'$'}{slots.joinToString()}"
                """,
            ),
        )
    }

    @Test
    fun `a map holds an entry whose value is null`() {
        val m = mapOf<String, String?>("k" to null, "j" to "v")
        assertEquals(
            "${m.size}|${m.containsKey("k")}|${m["k"]}|${m.keys.sorted().joinToString()}|" +
                "${m.values.count { it == null }}|${m.entries.count { it.value == null }}",
            probe(
                """
                val m = mapOf<String, String?>("k" to null, "j" to "v")
                return "${'$'}{m.size}|${'$'}{m.containsKey("k")}|${'$'}{m["k"]}|" +
                    "${'$'}{m.keys.sorted().joinToString()}|${'$'}{m.values.count { it == null }}|" +
                    "${'$'}{m.entries.count { it.value == null }}"
                """,
            ),
        )
    }

    @Test
    fun `a mutable map keeps a key put with a null value`() {
        val m = mutableMapOf<String, String?>()
        m["k"] = null
        m["j"] = "v"
        val gone = m.remove("k")
        assertEquals(
            "${m.size}|$gone|${m.containsKey("k")}|${m["j"]}",
            probe(
                """
                val m = mutableMapOf<String, String?>()
                m["k"] = null
                m["j"] = "v"
                val gone = m.remove("k")
                return "${'$'}{m.size}|${'$'}gone|${'$'}{m.containsKey("k")}|${'$'}{m["j"]}"
                """,
            ),
        )
    }

    @Test
    fun `a lambda sees the null the collection holds`() {
        val xs = listOf("a", null, "bb")
        assertEquals(
            "${xs.map { it?.length }.joinToString()}|${xs.filterNotNull().joinToString()}|" +
                "${xs.mapNotNull { it }.size}|${xs.filter { it == null }.size}|${xs.any { it == null }}",
            probe(
                """
                val xs = listOf("a", null, "bb")
                return "${'$'}{xs.map { it?.length }.joinToString()}|${'$'}{xs.filterNotNull().joinToString()}|" +
                    "${'$'}{xs.mapNotNull { it }.size}|${'$'}{xs.filter { it == null }.size}|" +
                    "${'$'}{xs.any { it == null }}"
                """,
            ),
        )
    }

    @Test
    fun `a lambda may answer null into a new collection`() {
        val xs = listOf(1, 2, 3)
        val mapped = xs.map { if (it == 2) null else "n$it" }
        assertEquals(
            "${mapped.size}|${mapped.joinToString()}|${mapped[1] == null}",
            probe(
                """
                val xs = listOf(1, 2, 3)
                val mapped = xs.map { if (it == 2) null else "n${'$'}it" }
                return "${'$'}{mapped.size}|${'$'}{mapped.joinToString()}|${'$'}{mapped[1] == null}"
                """,
            ),
        )
    }

    @Test
    fun `a for loop reads the null element`() {
        val xs = listOf("a", null, "b")
        var seen = ""
        for (x in xs) seen += if (x == null) "-" else x
        assertEquals(
            seen,
            probe(
                """
                val xs = listOf("a", null, "b")
                var seen = ""
                for (x in xs) seen += if (x == null) "-" else x
                return seen
                """,
            ),
        )
    }

    @Test
    fun `a set holds one null`() {
        val s = setOf("a", null, "a", null)
        assertEquals(
            "${s.size}|${s.contains(null)}|${s.filterNotNull().size}",
            probe(
                """
                val s = setOf("a", null, "a", null)
                return "${'$'}{s.size}|${'$'}{s.contains(null)}|${'$'}{s.filterNotNull().size}"
                """,
            ),
        )
    }

    @Test
    fun `listOfNotNull drops the nulls it is given`() {
        val a: String? = null
        val xs = listOfNotNull("x", a, "y")
        assertEquals(
            "${xs.size}|${xs.joinToString()}",
            probe(
                """
                val a: String? = null
                val xs = listOfNotNull("x", a, "y")
                return "${'$'}{xs.size}|${'$'}{xs.joinToString()}"
                """,
            ),
        )
    }

    @Test
    fun `two lists of nulls are equal`() {
        val a = listOf<String?>("x", null)
        val b = listOf<String?>("x", null)
        assertEquals(
            "${a == b}|${a == listOf<String?>("x")}",
            probe(
                """
                val a = listOf<String?>("x", null)
                val b = listOf<String?>("x", null)
                return "${'$'}{a == b}|${'$'}{a == listOf<String?>("x")}"
                """,
            ),
        )
    }

    @Test
    fun `the ordering and slicing ops carry the null along`() {
        val xs = listOf("a", null, "b", null)
        assertEquals(
            "${xs.reversed().joinToString()}|${xs.take(3).joinToString()}|${xs.drop(1).joinToString()}|" +
                "${xs.distinct().size}|${xs.toSet().size}|${xs.chunked(2).size}|${xs.chunked(2)[0].joinToString()}",
            probe(
                """
                val xs = listOf("a", null, "b", null)
                return "${'$'}{xs.reversed().joinToString()}|${'$'}{xs.take(3).joinToString()}|" +
                    "${'$'}{xs.drop(1).joinToString()}|${'$'}{xs.distinct().size}|${'$'}{xs.toSet().size}|" +
                    "${'$'}{xs.chunked(2).size}|${'$'}{xs.chunked(2)[0].joinToString()}"
                """,
            ),
        )
    }

    @Test
    fun `the element accessors answer the null they hold`() {
        val xs = listOf("a", null, "b")
        assertEquals(
            "${xs.first()}|${xs.last()}|${xs.getOrNull(1) == null}|${xs.elementAt(1) == null}|" +
                "${xs.first { it == null } == null}|${xs.indexOfFirst { it == null }}|" +
                "${xs.single { it == null } == null}|${xs.elementAtOrNull(1) == null}|" +
                "${xs.getOrElse(1) { "d" }}|${xs.lastOrNull { it == null } == null}",
            probe(
                """
                val xs = listOf("a", null, "b")
                return "${'$'}{xs.first()}|${'$'}{xs.last()}|${'$'}{xs.getOrNull(1) == null}|" +
                    "${'$'}{xs.elementAt(1) == null}|${'$'}{xs.first { it == null } == null}|" +
                    "${'$'}{xs.indexOfFirst { it == null }}|${'$'}{xs.single { it == null } == null}|" +
                    "${'$'}{xs.elementAtOrNull(1) == null}|${'$'}{xs.getOrElse(1) { "d" }}|" +
                    "${'$'}{xs.lastOrNull { it == null } == null}"
                """,
            ),
        )
    }

    @Test
    fun `a fold and a grouping see every element`() {
        val xs = listOf("a", null, "bb")
        assertEquals(
            "${xs.fold(0) { acc, it -> acc + (it?.length ?: 0) }}|${xs.groupBy { it == null }.size}|" +
                "${xs.groupBy { it == null }[true]?.size}|${xs.partition { it == null }.first.size}|" +
                "${xs.count { it == null }}|${xs.sumOf { it?.length ?: 0 }}",
            probe(
                """
                val xs = listOf("a", null, "bb")
                return "${'$'}{xs.fold(0) { acc, it -> acc + (it?.length ?: 0) }}|" +
                    "${'$'}{xs.groupBy { it == null }.size}|${'$'}{xs.groupBy { it == null }[true]?.size}|" +
                    "${'$'}{xs.partition { it == null }.first.size}|${'$'}{xs.count { it == null }}|" +
                    "${'$'}{xs.sumOf { it?.length ?: 0 }}"
                """,
            ),
        )
    }

    @Test
    fun `a map built from a lambda keeps its null values`() {
        val xs = listOf("a", "b")
        val m = xs.associateWith { if (it == "a") null else "v" }
        assertEquals(
            "${m.size}|${m["a"]}|${m["b"]}|${m.mapValues { it.value ?: "-" }.values.joinToString()}|" +
                "${m.filterValues { it == null }.size}|${m.keys.joinToString()}",
            probe(
                """
                val xs = listOf("a", "b")
                val m = xs.associateWith { if (it == "a") null else "v" }
                return "${'$'}{m.size}|${'$'}{m["a"]}|${'$'}{m["b"]}|" +
                    "${'$'}{m.mapValues { it.value ?: "-" }.values.joinToString()}|" +
                    "${'$'}{m.filterValues { it == null }.size}|${'$'}{m.keys.joinToString()}"
                """,
            ),
        )
    }

    @Test
    fun `a map is walked entry by entry`() {
        val m = mapOf<String, String?>("a" to null, "b" to "v")
        val seen = StringBuilder()
        for ((k, v) in m) seen.append(k).append("=").append(v ?: "-").append(";")
        m.forEach { (k, v) -> seen.append(k).append(v ?: "-") }
        assertEquals(
            "$seen|${m.entries.joinToString { "${it.key}${it.value ?: "-"}" }}|${m.toList().size}",
            probe(
                """
                val m = mapOf<String, String?>("a" to null, "b" to "v")
                var seen = ""
                for ((k, v) in m) seen += k + "=" + (v ?: "-") + ";"
                m.forEach { (k, v) -> seen += k + (v ?: "-") }
                return "${'$'}seen|${'$'}{m.entries.joinToString { it.key + (it.value ?: "-") }}|" +
                    "${'$'}{m.toList().size}"
                """,
            ),
        )
    }

    @Test
    fun `the keyed map faces tell an absent key from a null value`() {
        val m = mutableMapOf<String, String?>("a" to null)
        val putBack = m.put("a", null)
        assertEquals(
            "${m.containsKey("a")}|${m.containsKey("z")}|${m.getValue("a")}|${m.getOrDefault("a", "d")}|" +
                "${m.getOrElse("a") { "e" }}|$putBack|${m.size}",
            probe(
                """
                val m = mutableMapOf<String, String?>("a" to null)
                val putBack = m.put("a", null)
                return "${'$'}{m.containsKey("a")}|${'$'}{m.containsKey("z")}|${'$'}{m.getValue("a")}|" +
                    "${'$'}{m.getOrDefault("a", "d")}|${'$'}{m.getOrElse("a") { "e" }}|${'$'}putBack|" +
                    "${'$'}{m.size}"
                """,
            ),
        )
    }

    @Test
    fun `a list is mutated around its nulls`() {
        val xs = mutableListOf<String?>("a", null, "b")
        xs[1] = "mid"
        xs[0] = null
        val taken = xs.removeAt(2)
        xs.add(null)
        assertEquals(
            "${xs.size}|${xs.joinToString()}|$taken|${xs[0]}|${xs.indexOf(null)}",
            probe(
                """
                val xs = mutableListOf<String?>("a", null, "b")
                xs[1] = "mid"
                xs[0] = null
                val taken = xs.removeAt(2)
                xs.add(null)
                return "${'$'}{xs.size}|${'$'}{xs.joinToString()}|${'$'}taken|${'$'}{xs[0]}|" +
                    "${'$'}{xs.indexOf(null)}"
                """,
            ),
        )
    }

    @Test
    fun `a null element survives the plus and minus operators`() {
        val xs = listOf<String?>("a", null)
        val more = xs + null
        val fewer = xs - null
        assertEquals(
            "${more.size}|${more.joinToString()}|${fewer.size}|${fewer.joinToString()}|" +
                "${(xs + listOf<String?>(null)).size}",
            probe(
                """
                val xs = listOf<String?>("a", null)
                val more = xs + null
                val fewer = xs - null
                return "${'$'}{more.size}|${'$'}{more.joinToString()}|${'$'}{fewer.size}|" +
                    "${'$'}{fewer.joinToString()}|${'$'}{(xs + listOf<String?>(null)).size}"
                """,
            ),
        )
    }

    @Test
    fun `an index and a zip pair up with the nulls`() {
        val xs = listOf("a", null, "b")
        val ys = listOf(1, 2, 3)
        assertEquals(
            "${xs.withIndex().joinToString { "${it.index}${it.value ?: "-"}" }}|" +
                "${xs.zip(ys).joinToString { "${it.first ?: "-"}${it.second}" }}|" +
                "${xs.mapIndexed { i, v -> "$i${v ?: "-"}" }.joinToString()}|" +
                "${xs.zipWithNext().size}",
            probe(
                """
                val xs = listOf("a", null, "b")
                val ys = listOf(1, 2, 3)
                return "${'$'}{xs.withIndex().joinToString { "${'$'}{it.index}${'$'}{it.value ?: "-"}" }}|" +
                    "${'$'}{xs.zip(ys).joinToString { "${'$'}{it.first ?: "-"}${'$'}{it.second}" }}|" +
                    "${'$'}{xs.mapIndexed { i, v -> "${'$'}i${'$'}{v ?: "-"}" }.joinToString()}|" +
                    "${'$'}{xs.zipWithNext().size}"
                """,
            ),
        )
    }

    @Test
    fun `a flat map flattens lists that hold nulls`() {
        val xs = listOf("a", "b")
        val flat = xs.flatMap { listOf(it, null) }
        assertEquals(
            "${flat.size}|${flat.joinToString()}|${listOf(listOf<String?>(null), listOf("x")).flatten().size}",
            probe(
                """
                val xs = listOf("a", "b")
                val flat = xs.flatMap { listOf(it, null) }
                return "${'$'}{flat.size}|${'$'}{flat.joinToString()}|" +
                    "${'$'}{listOf(listOf<String?>(null), listOf("x")).flatten().size}"
                """,
            ),
        )
    }
}
