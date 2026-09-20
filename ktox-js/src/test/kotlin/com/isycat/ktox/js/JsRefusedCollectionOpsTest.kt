package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The collection operations JS used to REFUSE, EXECUTED on V8.
 *
 * `elementAt`, `elementAtOrNull`, `elementAtOrElse`, `single`, `singleOrNull`, `partition`, `zip` and `flatten` had
 * no JS lowering at all: ktox refused them at transpile time, so ordinary Kotlin that lua and the JVM both run did
 * not transpile to panorama. Loud, and a wall rather than a bug - but a wall in front of valid Kotlin.
 *
 * LuaRefusedCollectionOpsTest runs the same shapes, which lua has always had.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsRefusedCollectionOpsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-refused-ops").toFile()

    private fun probe(body: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val source = "fun probe(): String {\n" + body.trimIndent() + "\n}\n"
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result =
            V8TestEngine.run(
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    js,
                    "console.log(String(probe()));",
                    "",
                ).joinToString(System.lineSeparator()),
            )
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output}"
    }

    @Test
    fun `elementAt answers the element and throws past the end`() {
        val xs = listOf("a", "b", "c")
        val caught =
            try {
                xs.elementAt(9)
                "no throw"
            } catch (e: IndexOutOfBoundsException) {
                "threw"
            }
        assertEquals(
            "${xs.elementAt(1)}|${xs.elementAtOrNull(9)}|${xs.elementAtOrElse(9) { "d$it" }}|$caught",
            probe(
                """
                val xs = listOf("a", "b", "c")
                val caught = try {
                    xs.elementAt(9)
                    "no throw"
                } catch (e: IndexOutOfBoundsException) {
                    "threw"
                }
                return "${'$'}{xs.elementAt(1)}|${'$'}{xs.elementAtOrNull(9)}|" +
                    "${'$'}{xs.elementAtOrElse(9) { "d${'$'}it" }}|${'$'}caught"
                """,
            ),
        )
    }

    @Test
    fun `single answers the one element and names how it failed`() {
        val one = listOf("only")
        val many = listOf("a", "b")
        val empty = listOf<String>()
        val onEmpty =
            try {
                empty.single()
                "no throw"
            } catch (e: NoSuchElementException) {
                "empty"
            }
        val onMany =
            try {
                many.single()
                "no throw"
            } catch (e: IllegalArgumentException) {
                "many"
            }
        assertEquals(
            "${one.single()}|$onEmpty|$onMany|${many.singleOrNull()}|${one.singleOrNull()}|" +
                "${many.single { it == "b" }}|${many.singleOrNull { it == "z" }}",
            probe(
                """
                val one = listOf("only")
                val many = listOf("a", "b")
                val empty = listOf<String>()
                val onEmpty = try {
                    empty.single()
                    "no throw"
                } catch (e: NoSuchElementException) {
                    "empty"
                }
                val onMany = try {
                    many.single()
                    "no throw"
                } catch (e: IllegalArgumentException) {
                    "many"
                }
                return "${'$'}{one.single()}|${'$'}onEmpty|${'$'}onMany|${'$'}{many.singleOrNull()}|" +
                    "${'$'}{one.singleOrNull()}|${'$'}{many.single { it == "b" }}|" +
                    "${'$'}{many.singleOrNull { it == "z" }}"
                """,
            ),
        )
    }

    @Test
    fun `partition splits into the matches and the rest`() {
        val xs = listOf(1, 2, 3, 4)
        val (even, odd) = xs.partition { it % 2 == 0 }
        assertEquals(
            "${even.joinToString()}|${odd.joinToString()}|${xs.partition { it > 9 }.first.size}",
            probe(
                """
                val xs = listOf(1, 2, 3, 4)
                val (even, odd) = xs.partition { it % 2 == 0 }
                return "${'$'}{even.joinToString()}|${'$'}{odd.joinToString()}|" +
                    "${'$'}{xs.partition { it > 9 }.first.size}"
                """,
            ),
        )
    }

    @Test
    fun `zip pairs up to the shorter of the two`() {
        val names = listOf("a", "b", "c")
        val counts = listOf(1, 2)
        assertEquals(
            "${names.zip(counts).size}|${names.zip(counts).joinToString { "${it.first}${it.second}" }}|" +
                "${names.zip(counts) { n, c -> "$n$c" }.joinToString()}",
            probe(
                """
                val names = listOf("a", "b", "c")
                val counts = listOf(1, 2)
                return "${'$'}{names.zip(counts).size}|" +
                    "${'$'}{names.zip(counts).joinToString { "${'$'}{it.first}${'$'}{it.second}" }}|" +
                    "${'$'}{names.zip(counts) { n, c -> "${'$'}n${'$'}c" }.joinToString()}"
                """,
            ),
        )
    }

    @Test
    fun `flatten joins one level`() {
        val xss = listOf(listOf(1, 2), listOf(3), listOf())
        assertEquals(
            "${xss.flatten().size}|${xss.flatten().joinToString()}",
            probe(
                """
                val xss = listOf(listOf(1, 2), listOf(3), listOf())
                return "${'$'}{xss.flatten().size}|${'$'}{xss.flatten().joinToString()}"
                """,
            ),
        )
    }
}
