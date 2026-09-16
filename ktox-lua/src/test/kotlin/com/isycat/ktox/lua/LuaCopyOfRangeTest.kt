package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's `copyOfRange` BOUNDS, EXECUTED under LuaJ.
 *
 * `ktox_copyOfRange` delegated to `ktox_subList`, on the reading that an array's copyOfRange is subList's contract on
 * an array. Kotlin/JVM says otherwise: it checks the END first (IndexOutOfBoundsException), then the ORDER
 * (IllegalArgumentException), and only then a negative START, which it reports as an ArrayIndexOutOfBoundsException.
 * So `copyOfRange(-1, -2)` is the IllegalArgumentException where subList's order made it the other one, and a clause
 * naming ArrayIndexOutOfBoundsException did not take `copyOfRange(-1, 2)`.
 *
 * Each expected value is what the same Kotlin answers in this JVM; the chain names the subtype before its supertype so
 * both halves agree on which one was thrown.
 */
class LuaCopyOfRangeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-copyofrange").toFile()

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
    fun `copyOfRange checks its end, then its order, then a negative start`() {
        val a = intArrayOf(1, 2, 3)
        val kotlin =
            rangeFace { a.copyOfRange(1, 3).size } + "/" + rangeFace { a.copyOfRange(0, 9).size } + "/" +
                rangeFace { a.copyOfRange(3, 1).size } + "/" + rangeFace { a.copyOfRange(-1, 2).size } + "/" +
                rangeFace { a.copyOfRange(-1, -2).size }
        val lua =
            runProbe(
                """
                fun rangeFace(block: () -> Int): String =
                    try {
                        "" + block()
                    } catch (e: ArrayIndexOutOfBoundsException) {
                        "ArrayIndexOutOfBoundsException"
                    } catch (e: IndexOutOfBoundsException) {
                        "IndexOutOfBoundsException"
                    } catch (e: IllegalArgumentException) {
                        "IllegalArgumentException"
                    } catch (e: Exception) {
                        "Exception"
                    }

                fun probe(): String {
                    val a = intArrayOf(1, 2, 3)
                    return rangeFace { a.copyOfRange(1, 3).size } + "/" + rangeFace { a.copyOfRange(0, 9).size } + "/" +
                        rangeFace { a.copyOfRange(3, 1).size } + "/" + rangeFace { a.copyOfRange(-1, 2).size } + "/" +
                        rangeFace { a.copyOfRange(-1, -2).size }
                }
                """,
            )
        assertEquals(kotlin, lua)
    }

    /** The probe's `rangeFace` chain, answered by this JVM's Kotlin. */
    private fun rangeFace(block: () -> Int): String =
        try {
            "" + block()
        } catch (e: ArrayIndexOutOfBoundsException) {
            "ArrayIndexOutOfBoundsException"
        } catch (e: IndexOutOfBoundsException) {
            "IndexOutOfBoundsException"
        } catch (e: IllegalArgumentException) {
            "IllegalArgumentException"
        } catch (e: Exception) {
            "Exception"
        }
}
