package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A list compares its ELEMENTS the way Kotlin does.
 *
 * EXECUTED, because every wrong answer here is a plausible one: `includes`, `indexOf` and a `Set`
 * all compare with SameValueZero, which is identity for anything that is not a primitive — so a
 * list of data-class instances said it did not hold a value equal to one it holds, and `distinct()`
 * kept both copies. The comparer was emitted beside the class the whole time.
 */
class JsElementEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-element-equality").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val lib = KtoxJsRuntime.all
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "element-equality.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `contains finds an equal instance`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2)).contains(P(1)).toString()
            """,
            "true",
        )
    }

    @Test
    fun `contains still answers false for a value not held`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2)).contains(P(3)).toString()
            """,
            "false",
        )
    }

    @Test
    fun `the in operator agrees with contains`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = (P(1) in listOf(P(1))).toString()
            """,
            "true",
        )
    }

    @Test
    fun `indexOf finds the first equal instance`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2), P(1)).indexOf(P(1)).toString()
            """,
            "0",
        )
    }

    @Test
    fun `lastIndexOf finds the last`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2), P(1)).lastIndexOf(P(1)).toString()
            """,
            "2",
        )
    }

    @Test
    fun `distinct collapses equal instances`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(1), P(2)).distinct().size.toString()
            """,
            "2",
        )
    }

    @Test
    fun `a class with no declared equality keeps identity, as Kotlin does`() {
        assertProbe(
            """
                class Handle(val a: Int)

                fun probe(): String = listOf(Handle(1)).contains(Handle(1)).toString()
            """,
            "false",
        )
    }

    @Test
    fun `a list of scalars is unaffected`() {
        assertProbe(
            """
                fun probe(): String =
                    listOf(1, 2).contains(2).toString() + "/" + listOf(1, 1, 2).distinct().size.toString()
            """,
            "true/2",
        )
    }

    @Test
    fun `a set collapses equal instances at construction`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val literal = setOf(P(1), P(1), P(2)).size
                    val converted = listOf(P(1), P(1)).toSet().size
                    val copied = HashSet(listOf(P(1), P(1))).size
                    return "${'$'}literal/${'$'}converted/${'$'}copied"
                }
            """,
            "2/1/1",
        )
    }

    @Test
    fun `set membership finds an equal instance in both spellings`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val s = setOf(P(1), P(2))
                    return "${'$'}{s.contains(P(1))}/${'$'}{P(2) in s}/${'$'}{P(3) in s}"
                }
            """,
            "true/true/false",
        )
    }

    @Test
    fun `a map keyed on records reads and merges as one entry`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val read = mapOf(P(1) to "x")[P(1)]
                    val hasKey = mapOf(P(1) to "x").containsKey(P(1))
                    val merged = mapOf(P(1) to "x", P(1) to "y")
                    return "${'$'}read/${'$'}hasKey/${'$'}{merged.size}/${'$'}{merged[P(1)]}"
                }
            """,
            "x/true/1/y",
        )
    }

    @Test
    fun `an indexed write lands on the existing structural key`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val m = mutableMapOf<P, Int>()
                    m[P(1)] = 1
                    m[P(1)] = 2
                    return "${'$'}{m.size}:${'$'}{m[P(1)]}"
                }
            """,
            "1:2",
        )
    }

    @Test
    fun `map member contracts answer the previous value for a structural key`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val m = mutableMapOf(P(1) to 1)
                    val put = m.put(P(1), 2)
                    val absent = m.putIfAbsent(P(1), 3)
                    val cached = m.getOrPut(P(1)) { 9 }
                    val removed = m.remove(P(1))
                    return "${'$'}put/${'$'}absent/${'$'}cached/${'$'}removed/${'$'}{m.size}"
                }
            """,
            "1/2/2/2/0",
        )
    }

    @Test
    fun `map lookups with defaults find the structural key`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun missing(m: Map<P, Int>): String {
                    try {
                        return m.getValue(P(2)).toString()
                    } catch (e: Exception) {
                        return "threw"
                    }
                }

                fun probe(): String {
                    val m = mapOf(P(1) to 7)
                    val orDefault = m.getOrDefault(P(1), 0)
                    val orElse = m.getOrElse(P(1)) { 0 }
                    val value = m.getValue(P(1))
                    return "${'$'}orDefault/${'$'}orElse/${'$'}value/${'$'}{missing(m)}"
                }
            """,
            "7/7/7/threw",
        )
    }

    @Test
    fun `builders collapse structural keys`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val grouped = listOf(P(1), P(1), P(2)).groupBy { it }
                    val associated = listOf("a", "b").associateBy { P(it.length) }
                    val paired = listOf(P(1) to "x", P(1) to "y").toMap()
                    return "${'$'}{grouped.size}/${'$'}{grouped[P(1)]?.size}/${'$'}{associated.size}/" +
                        "${'$'}{paired.size}/${'$'}{paired[P(1)]}"
                }
            """,
            "2/2/1/1/y",
        )
    }

    @Test
    fun `set algebra compares by value in both spellings`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val dotted = listOf(P(1), P(2)).intersect(listOf(P(2), P(3))).size
                    val infixed = (setOf(P(1), P(2)) intersect setOf(P(2), P(3))).size
                    val united = (setOf(P(1)) union setOf(P(1))).size
                    val subtracted = (setOf(P(1), P(2)) subtract setOf(P(2))).size
                    return "${'$'}dotted/${'$'}infixed/${'$'}united/${'$'}subtracted"
                }
            """,
            "1/1/1/1",
        )
    }

    @Test
    fun `set plus and minus operators compare by value`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val plus = (setOf(P(1)) + P(1)).size
                    val minus = (setOf(P(1), P(2)) - P(1)).size
                    val listMinus = (listOf(P(1)) - listOf(P(1))).size
                    return "${'$'}plus/${'$'}minus/${'$'}listMinus"
                }
            """,
            "1/1/0",
        )
    }

    @Test
    fun `mutable set augmented assignment dedupes and deletes by value`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val s = mutableSetOf(P(1))
                    s += P(1)
                    val afterAdd = s.size
                    s -= P(1)
                    return "${'$'}afterAdd/${'$'}{s.size}"
                }
            """,
            "1/0",
        )
    }

    @Test
    fun `mutable map augmented assignment lands on the structural key`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val m = mutableMapOf(P(1) to 1)
                    m += P(1) to 2
                    val merged = "${'$'}{m.size}:${'$'}{m[P(1)]}"
                    m -= P(1)
                    return "${'$'}merged/${'$'}{m.size}"
                }
            """,
            "1:2/0",
        )
    }

    @Test
    fun `mutable set add answers Kotlin's Boolean and never double-inserts`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val s = mutableSetOf<P>()
                    val first = s.add(P(1))
                    val second = s.add(P(1))
                    val bulk = s.addAll(listOf(P(1), P(2)))
                    return "${'$'}first/${'$'}second/${'$'}bulk/${'$'}{s.size}"
                }
            """,
            "true/false/true/2",
        )
    }

    @Test
    fun `set removals find the equal member`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val s = mutableSetOf(P(1), P(2), P(3))
                    val removed = s.remove(P(1))
                    val removedAll = s.removeAll(listOf(P(2)))
                    val retained = s.retainAll(listOf(P(9)))
                    return "${'$'}removed/${'$'}removedAll/${'$'}retained/${'$'}{s.size}"
                }
            """,
            "true/true/true/0",
        )
    }

    @Test
    fun `containsAll finds equal instances on both container shapes`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val list = listOf(P(1), P(2)).containsAll(listOf(P(1)))
                    val set = setOf(P(1), P(2)).containsAll(listOf(P(2), P(9)))
                    return "${'$'}list/${'$'}set"
                }
            """,
            "true/false",
        )
    }

    @Test
    fun `distinctBy collapses structural selector keys`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String = listOf("a", "b", "cc").distinctBy { P(it.length) }.size.toString()
            """,
            "2",
        )
    }

    @Test
    fun `when-in matches by value and a Set range does not throw`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun list(p: P): String = when (p) { in listOf(P(1)) -> "hit"; else -> "miss" }

                fun set(p: P): String = when (p) { in setOf(P(2)) -> "hit"; else -> "miss" }

                fun probe(): String = list(P(1)) + "/" + set(P(2)) + "/" + set(P(3))
            """,
            "hit/hit/miss",
        )
    }

    @Test
    fun `collection equality sees record members inside sets and maps`() {
        assertProbe(
            """
                data class P(val a: Int)

                fun probe(): String {
                    val sets = setOf(P(1)) == setOf(P(1))
                    val maps = mapOf(P(1) to "x") == mapOf(P(1) to "x")
                    val differs = setOf(P(1)) == setOf(P(2))
                    return "${'$'}sets/${'$'}maps/${'$'}differs"
                }
            """,
            "true/true/false",
        )
    }

    @Test
    fun `a class with no declared equality keeps identity through set and map paths`() {
        assertProbe(
            """
                class Handle(val a: Int)

                fun probe(): String {
                    val setSize = setOf(Handle(1), Handle(1)).size
                    val contains = Handle(2) in setOf(Handle(2))
                    val mapMiss = mapOf(Handle(1) to "x")[Handle(1)] == null
                    return "${'$'}setSize/${'$'}contains/${'$'}mapMiss"
                }
            """,
            "2/false/true",
        )
    }

    @Test
    fun `scalar-keyed sets and maps are unaffected`() {
        assertProbe(
            """
                fun probe(): String {
                    val s = setOf(1, 1, 2)
                    val m = mutableMapOf("a" to 1)
                    m["a"] = 2
                    return "${'$'}{s.size}/${'$'}{2 in s}/${'$'}{m.size}/${'$'}{m["a"]}"
                }
            """,
            "2/true/1/2",
        )
    }
}
