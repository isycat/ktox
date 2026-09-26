package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * The lua face of CppCollectionEdgeOpsTest: `elementAt`, `single`, `partition`, `listOfNotNull`, a lambda whose whole body is a comparison, and an `if` expression joining a String and a String?, EXECUTED under LuaJ. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class LuaCollectionEdgeOpsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-collection-edge-ops").toFile()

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

    private fun elementAtProbe(): String {
        val items = listOf("a", "b", "c")
        val inRange = items.elementAt(1)
        var outOfRange = "?"
        try {
            outOfRange = items.elementAt(5)
        } catch (e: IndexOutOfBoundsException) {
            outOfRange = "ioobe"
        }
        val orNull = items.elementAtOrNull(5)
        val orElse = items.elementAtOrElse(5) { "e" + it }
        return inRange + "|" + outOfRange + "|" + orNull + "|" + orElse
    }

    private fun singleOf(items: List<Int>): String {
        try {
            return "" + items.single()
        } catch (e: NoSuchElementException) {
            return "nsee"
        } catch (e: IllegalArgumentException) {
            return "iae"
        }
    }

    private fun singleOver(items: List<Int>): String {
        try {
            return "" + items.single { it > 1 }
        } catch (e: NoSuchElementException) {
            return "nsee"
        } catch (e: IllegalArgumentException) {
            return "iae"
        }
    }

    private fun singleProbe(): String =
        singleOf(listOf(7)) + "|" + singleOf(listOf()) + "|" + singleOf(listOf(1, 2)) + "|" +
            listOf(7).singleOrNull() + "|" + listOf<Int>().singleOrNull() + "|" + listOf(1, 2).singleOrNull() + "|" +
            singleOver(listOf(1, 2)) + "|" + singleOver(listOf(1)) + "|" + singleOver(listOf(2, 3)) + "|" +
            listOf(1, 2).singleOrNull { it > 1 } + "|" + listOf(2, 3).singleOrNull { it > 1 }

    private fun partitionProbe(): String {
        val (evens, odds) = listOf(1, 2, 3, 4, 5).partition { it % 2 == 0 }
        return evens.joinToString(",") + "|" + odds.joinToString(",")
    }

    private fun listOfNotNullProbe(): String {
        val maybe: Int? = null
        val sure: Int? = 5
        return listOfNotNull(1, null, 3).joinToString(",") + "|" + listOfNotNull(maybe, sure).joinToString(",") + "|" +
            setOfNotNull(1, null, 1, 3).joinToString(",") + "|" + listOfNotNull("a", null).joinToString(",")
    }

    private fun countComparisonProbe(): String {
        val items: List<Int?> = listOf(1, null, 3, null)
        return "" + items.count { it == null } + "|" + items.count { it != null }
    }

    private fun label(x: String?): String = if (x == null) "-" else x

    private fun ifExpressionProbe(): String = label(null) + "|" + label("v")

    @Test
    fun `elementAt answers the element and throws past the end`() {
        assertEquals(
            elementAtProbe(),
            probe(
                """
                fun probe(): String {
                    val items = listOf("a", "b", "c")
                    val inRange = items.elementAt(1)
                    var outOfRange = "?"
                    try {
                        outOfRange = items.elementAt(5)
                    } catch (e: IndexOutOfBoundsException) {
                        outOfRange = "ioobe"
                    }
                    val orNull = items.elementAtOrNull(5)
                    val orElse = items.elementAtOrElse(5) { "e" + it }
                    return inRange + "|" + outOfRange + "|" + orNull + "|" + orElse
                }
                """,
            ),
        )
    }

    @Test
    fun `single answers the only element and throws two different ways`() {
        assertEquals(
            singleProbe(),
            probe(
                """
                fun singleOf(items: List<Int>): String {
                    try {
                        return "" + items.single()
                    } catch (e: NoSuchElementException) {
                        return "nsee"
                    } catch (e: IllegalArgumentException) {
                        return "iae"
                    }
                }

                fun singleOver(items: List<Int>): String {
                    try {
                        return "" + items.single { it > 1 }
                    } catch (e: NoSuchElementException) {
                        return "nsee"
                    } catch (e: IllegalArgumentException) {
                        return "iae"
                    }
                }

                fun probe(): String =
                    singleOf(listOf(7)) + "|" + singleOf(listOf()) + "|" + singleOf(listOf(1, 2)) + "|" +
                        listOf(7).singleOrNull() + "|" + listOf<Int>().singleOrNull() + "|" + listOf(1, 2).singleOrNull() + "|" +
                        singleOver(listOf(1, 2)) + "|" + singleOver(listOf(1)) + "|" + singleOver(listOf(2, 3)) + "|" +
                        listOf(1, 2).singleOrNull { it > 1 } + "|" + listOf(2, 3).singleOrNull { it > 1 }
                """,
            ),
        )
    }

    @Test
    fun `partition splits by the predicate`() {
        assertEquals(
            partitionProbe(),
            probe(
                """
                fun probe(): String {
                    val (evens, odds) = listOf(1, 2, 3, 4, 5).partition { it % 2 == 0 }
                    return evens.joinToString(",") + "|" + odds.joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `listOfNotNull and setOfNotNull drop the nulls`() {
        assertEquals(
            listOfNotNullProbe(),
            probe(
                """
                fun probe(): String {
                    val maybe: Int? = null
                    val sure: Int? = 5
                    return listOfNotNull(1, null, 3).joinToString(",") + "|" + listOfNotNull(maybe, sure).joinToString(",") + "|" +
                        setOfNotNull(1, null, 1, 3).joinToString(",") + "|" + listOfNotNull("a", null).joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `a lambda whose whole body is a comparison answers it`() {
        assertEquals(
            countComparisonProbe(),
            probe(
                """
                fun probe(): String {
                    val items: List<Int?> = listOf(1, null, 3, null)
                    return "" + items.count { it == null } + "|" + items.count { it != null }
                }
                """,
            ),
        )
    }

    @Test
    fun `an if expression joins a String and a String?`() {
        assertEquals(
            ifExpressionProbe(),
            probe(
                """
                fun label(x: String?): String = if (x == null) "-" else x

                fun probe(): String = label(null) + "|" + label("v")
                """,
            ),
        )
    }
}
