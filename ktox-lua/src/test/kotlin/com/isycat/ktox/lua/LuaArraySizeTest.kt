package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An array's SIZE contract — how `copyOf(n)` pads, and what a negative size throws — EXECUTED under LuaJ.
 *
 * `copyOf(n)` padded a longer copy with `0` whatever the array held: the emitter passed no fill, and the runtime's
 * default is 0. So `booleanArrayOf(true).copyOf(2)[1]` printed `0` where Kotlin prints `false`. Kotlin pads with the
 * ELEMENT's default, which the receiver's array type decides.
 *
 * A negative size answered where Kotlin throws, or threw the wrong type. `copyOf(-1)` answered an EMPTY array, and
 * every sized factory threw IllegalArgumentException — right for `List(n) { … }`, whose ArrayList checks its capacity,
 * and wrong for an array, which Kotlin/JVM reports as NegativeArraySizeException.
 *
 * Not pinned here: an `Array<T>` padded past its end. A lua table cannot hold a trailing nil and keep its length, so
 * the pad is the `false` placeholder `arrayOfNulls` already uses (docs/known-limitations.md).
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class LuaArraySizeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-array-size").toFile()

    private fun runProbe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        return runCatching { globals.get("probe").call().tojstring() }.getOrElse { "!! ${it.message}\n\n$lua" }
    }

    @Test
    fun `copyOf pads with the element default`() {
        val a = intArrayOf(1, 2, 3)
        val padded = a.copyOf(5)
        val flags = booleanArrayOf(true).copyOf(2)
        val kotlin = "" + padded[3] + padded[4] + padded.size + "," + a.copyOf(2).size + "," + flags[1] + flags.size
        val lua =
            runProbe(
                """
                fun probe(): String {
                    val a = intArrayOf(1, 2, 3)
                    val padded = a.copyOf(5)
                    val flags = booleanArrayOf(true).copyOf(2)
                    return "" + padded[3] + padded[4] + padded.size + "," + a.copyOf(2).size + "," + flags[1] + flags.size
                }
                """,
            )
        assertEquals(kotlin, lua)
    }

    @Test
    fun `a negative size is the exception Kotlin throws for that call`() {
        val kotlin =
            sizeFace { intArrayOf(1).copyOf(-1).size } + "/" + sizeFace { IntArray(-1).size } + "/" +
                sizeFace { IntArray(-1) { it }.size } + "/" + sizeFace { Array(-1) { "" }.size } + "/" +
                sizeFace { arrayOfNulls<String>(-1).size } + "/" + sizeFace { List(-1) { it }.size } + "/" +
                sizeFace { MutableList(-1) { it }.size }
        val lua =
            runProbe(
                """
                fun sizeFace(block: () -> Int): String =
                    try {
                        "" + block()
                    } catch (e: NegativeArraySizeException) {
                        "NegativeArraySizeException"
                    } catch (e: IllegalArgumentException) {
                        "IllegalArgumentException"
                    } catch (e: Exception) {
                        "Exception"
                    }

                fun probe(): String =
                    sizeFace { intArrayOf(1).copyOf(-1).size } + "/" + sizeFace { IntArray(-1).size } + "/" +
                        sizeFace { IntArray(-1) { it }.size } + "/" + sizeFace { Array(-1) { "" }.size } + "/" +
                        sizeFace { arrayOfNulls<String>(-1).size } + "/" + sizeFace { List(-1) { it }.size } + "/" +
                        sizeFace { MutableList(-1) { it }.size }
                """,
            )
        assertEquals(kotlin, lua)
    }

    /** The probe's `sizeFace` chain, answered by this JVM's Kotlin. */
    private fun sizeFace(block: () -> Int): String =
        try {
            "" + block()
        } catch (e: NegativeArraySizeException) {
            "NegativeArraySizeException"
        } catch (e: IllegalArgumentException) {
            "IllegalArgumentException"
        } catch (e: Exception) {
            "Exception"
        }
}
