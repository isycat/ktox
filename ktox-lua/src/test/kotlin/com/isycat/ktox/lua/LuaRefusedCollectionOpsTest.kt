package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The collection operations JS used to REFUSE, EXECUTED under LuaJ.
 *
 * The twin of JsRefusedCollectionOpsTest, where the gap was: `elementAt`, `elementAtOrNull`, `elementAtOrElse`,
 * `single`, `singleOrNull`, `partition`, `zip` and `flatten` had no JS lowering at all and were refused at transpile
 * time. Lua has had them all along - which is a claim until something executes it, and the two backends have to
 * agree on the shapes, the throws and their types.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaRefusedCollectionOpsTest {
    private val N: String = System.lineSeparator()

    private val tempDir: File = Files.createTempDirectory("ktox-lua-refused-ops").toFile()

    private fun probe(body: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val source = "fun probe(): String {" + N + body.trimIndent() + N + "}" + N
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
