package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * Standard-library edges where lua silently differed from Kotlin, EXECUTED under LuaJ. `listOf(Int.MAX_VALUE, 1).sum()`
 * answered 2147483648 (Kotlin wraps: Int.MIN_VALUE) and `"abc".substring(0, 5)` answered "abc" (Kotlin throws
 * StringIndexOutOfBoundsException). The other cases run here for parity with C++, where they were gaps. Every
 * expected value is what the same Kotlin answers in this JVM.
 */
class LuaStdlibEdgeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-stdlib-edge").toFile()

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

    @Test
    fun `an Int sum wraps at 32 bits`() {
        val expected = run {
            val wrapped = listOf(Int.MAX_VALUE, 1).sum()
            val wrappedOf = listOf(1, 2).sumOf { it * Int.MAX_VALUE }
            val doubles = listOf(1.5, 2.5).sum()
            val longs = listOf(1L, 2L).sum()
            val plain = listOf(1, 2, 3).sum()
            "${wrapped}|${wrappedOf}|${doubles}|${longs}|${plain}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val wrapped = listOf(Int.MAX_VALUE, 1).sum()
                    val wrappedOf = listOf(1, 2).sumOf { it * Int.MAX_VALUE }
                    val doubles = listOf(1.5, 2.5).sum()
                    val longs = listOf(1L, 2L).sum()
                    val plain = listOf(1, 2, 3).sum()
                    return "${'$'}{wrapped}|${'$'}{wrappedOf}|${'$'}{doubles}|${'$'}{longs}|${'$'}{plain}"
                }
                """,
            ),
        )
    }

    @Test
    fun `an exception's message is the String it was given, or null`() {
        val expected = run {
            val given = try { throw IllegalStateException("boom") } catch (e: Exception) { e.message ?: "-" }
            val none = try { throw IllegalStateException() } catch (e: Exception) { e.message ?: "-" }
            val length = try { throw IllegalArgumentException("four") } catch (e: Exception) { e.message?.length ?: -1 }
            val isNull = try { throw RuntimeException() } catch (e: Exception) { e.message == null }
            "${given}|${none}|${length}|${isNull}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val given = try { throw IllegalStateException("boom") } catch (e: Exception) { e.message ?: "-" }
                    val none = try { throw IllegalStateException() } catch (e: Exception) { e.message ?: "-" }
                    val length = try { throw IllegalArgumentException("four") } catch (e: Exception) { e.message?.length ?: -1 }
                    val isNull = try { throw RuntimeException() } catch (e: Exception) { e.message == null }
                    return "${'$'}{given}|${'$'}{none}|${'$'}{length}|${'$'}{isNull}"
                }
                """,
            ),
        )
    }

    @Test
    fun `substring past the end throws`() {
        val expected = run {
            val past = try { "abc".substring(0, 5) } catch (e: IndexOutOfBoundsException) { "ioobe" }
            val start = try { "abc".substring(4) } catch (e: IndexOutOfBoundsException) { "ioobe" }
            val reversed = try { "abc".substring(2, 1) } catch (e: IndexOutOfBoundsException) { "ioobe" }
            val message = try { "abc".substring(0, 5) } catch (e: IndexOutOfBoundsException) { val m = e.message ?: "-"; if (m.contains("length 3")) "names the length" else m }
            val inside = "abc".substring(1, 2) + "/" + "abc".substring(1) + "/" + "abc".substring(3) + "/" + "abc".substring(0, 0)
            "${past}|${start}|${reversed}|${message}|${inside}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val past = try { "abc".substring(0, 5) } catch (e: IndexOutOfBoundsException) { "ioobe" }
                    val start = try { "abc".substring(4) } catch (e: IndexOutOfBoundsException) { "ioobe" }
                    val reversed = try { "abc".substring(2, 1) } catch (e: IndexOutOfBoundsException) { "ioobe" }
                    val message = try { "abc".substring(0, 5) } catch (e: IndexOutOfBoundsException) { val m = e.message ?: "-"; if (m.contains("length 3")) "names the length" else m }
                    val inside = "abc".substring(1, 2) + "/" + "abc".substring(1) + "/" + "abc".substring(3) + "/" + "abc".substring(0, 0)
                    return "${'$'}{past}|${'$'}{start}|${'$'}{reversed}|${'$'}{message}|${'$'}{inside}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a map entry's key and value read as Kotlin reads them`() {
        val expected = run {
            val m = mapOf("b" to 2, "a" to 1)
            val joined = m.entries.joinToString(",") { it.key + "=" + it.value }
            val firstKey = m.entries.first().key
            val total = m.entries.sumOf { it.value }
            var walked = ""
            for (entry in m.entries) walked += entry.key + entry.value
            val mutable = mutableMapOf("x" to 10)
            val valueOfX = mutable.entries.first().value
            "${joined}|${firstKey}|${total}|${walked}|${valueOfX}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val m = mapOf("b" to 2, "a" to 1)
                    val joined = m.entries.joinToString(",") { it.key + "=" + it.value }
                    val firstKey = m.entries.first().key
                    val total = m.entries.sumOf { it.value }
                    var walked = ""
                    for (entry in m.entries) walked += entry.key + entry.value
                    val mutable = mutableMapOf("x" to 10)
                    val valueOfX = mutable.entries.first().value
                    return "${'$'}{joined}|${'$'}{firstKey}|${'$'}{total}|${'$'}{walked}|${'$'}{valueOfX}"
                }
                """,
            ),
        )
    }

    @Test
    fun `windowed, chunked, associateWith and takeLast`() {
        val expected = run {
            val windows = listOf(1, 2, 3, 4).windowed(2).joinToString(";") { it.joinToString(",") }
            val stepped = listOf(1, 2, 3, 4).windowed(3, 2).joinToString(";") { it.joinToString(",") }
            val chunks = listOf(1, 2, 3, 4, 5).chunked(2).joinToString(";") { it.joinToString(",") }
            val assoc = listOf("k", "kk").associateWith { it.length }.entries.joinToString(",") { it.key + "=" + it.value }
            val tail = "hello".takeLast(2) + "/" + "hi".takeLast(5) + "/" + listOf(1, 2, 3).takeLast(2).joinToString(",")
            "${windows}|${stepped}|${chunks}|${assoc}|${tail}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val windows = listOf(1, 2, 3, 4).windowed(2).joinToString(";") { it.joinToString(",") }
                    val stepped = listOf(1, 2, 3, 4).windowed(3, 2).joinToString(";") { it.joinToString(",") }
                    val chunks = listOf(1, 2, 3, 4, 5).chunked(2).joinToString(";") { it.joinToString(",") }
                    val assoc = listOf("k", "kk").associateWith { it.length }.entries.joinToString(",") { it.key + "=" + it.value }
                    val tail = "hello".takeLast(2) + "/" + "hi".takeLast(5) + "/" + listOf(1, 2, 3).takeLast(2).joinToString(",")
                    return "${'$'}{windows}|${'$'}{stepped}|${'$'}{chunks}|${'$'}{assoc}|${'$'}{tail}"
                }
                """,
            ),
        )
    }

    @Test
    fun `first and last on an empty container throw`() {
        val expected = run {
            val first = try { listOf<Int>().first().toString() } catch (e: NoSuchElementException) { "nsee" }
            val last = try { listOf<Int>().last().toString() } catch (e: NoSuchElementException) { "nsee" }
            val firstEntry = try { mapOf<String, Int>().entries.first().key } catch (e: NoSuchElementException) { "nsee" }
            val ok = listOf(1, 2).first() + listOf(1, 2).last()
            "${first}|${last}|${firstEntry}|${ok}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val first = try { listOf<Int>().first().toString() } catch (e: NoSuchElementException) { "nsee" }
                    val last = try { listOf<Int>().last().toString() } catch (e: NoSuchElementException) { "nsee" }
                    val firstEntry = try { mapOf<String, Int>().entries.first().key } catch (e: NoSuchElementException) { "nsee" }
                    val ok = listOf(1, 2).first() + listOf(1, 2).last()
                    return "${'$'}{first}|${'$'}{last}|${'$'}{firstEntry}|${'$'}{ok}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a number's toString and a String's toInt honour the radix`() {
        val expected = run {
            val hex = 255.toString(16) + "|" + 5.toString(2) + "|" + (-10).toString(16) + "|" + 3000000000L.toString(16) + "|" + 0.toString(36) + "|" + 35.toString(36)
            val parsed = "" + "ff".toInt(16) + "|" + "-1010".toInt(2) + "|" + "z".toIntOrNull(36) + "|" + "7fffffff".toLong(16) + "|" + "g".toIntOrNull(16) + "|" + "FF".toInt(16)
            val bad = try { 5.toString(40) } catch (e: IllegalArgumentException) { "iae" }
            val badParse = try { "12".toInt(1).toString() } catch (e: IllegalArgumentException) { "iae" }
            "${hex}|${parsed}|${bad}|${badParse}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val hex = 255.toString(16) + "|" + 5.toString(2) + "|" + (-10).toString(16) + "|" + 3000000000L.toString(16) + "|" + 0.toString(36) + "|" + 35.toString(36)
                    val parsed = "" + "ff".toInt(16) + "|" + "-1010".toInt(2) + "|" + "z".toIntOrNull(36) + "|" + "7fffffff".toLong(16) + "|" + "g".toIntOrNull(16) + "|" + "FF".toInt(16)
                    val bad = try { 5.toString(40) } catch (e: IllegalArgumentException) { "iae" }
                    val badParse = try { "12".toInt(1).toString() } catch (e: IllegalArgumentException) { "iae" }
                    return "${'$'}{hex}|${'$'}{parsed}|${'$'}{bad}|${'$'}{badParse}"
                }
                """,
            ),
        )
    }

    @Test
    fun `contentToString prints an array as the list it is`() {
        val expected = run {
            val ints = intArrayOf(3, 1, 2).contentToString()
            val strs = arrayOf("a", "b").contentToString()
            val empty = intArrayOf().contentToString()
            val nested = arrayOf(intArrayOf(1), intArrayOf()).contentDeepToString()
            "${ints}|${strs}|${empty}|${nested}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val ints = intArrayOf(3, 1, 2).contentToString()
                    val strs = arrayOf("a", "b").contentToString()
                    val empty = intArrayOf().contentToString()
                    val nested = arrayOf(intArrayOf(1), intArrayOf()).contentDeepToString()
                    return "${'$'}{ints}|${'$'}{strs}|${'$'}{empty}|${'$'}{nested}"
                }
                """,
            ),
        )
    }
}
