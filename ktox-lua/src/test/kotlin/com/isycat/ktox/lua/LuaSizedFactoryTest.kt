package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's SIZED factories — `IntArray(n)`, `IntArray(n) { … }`, `Array(n) { … }`, `List(n) { … }`,
 * `MutableList(n) { … }` — EXECUTED under LuaJ.
 *
 * This emitter rendered them only on the CONSTRUCTOR path, and core routes every stdlib-eligible call to the FUNCTION
 * path, which is where these land now that core stamps them eligible. So the rendering was unreachable: `IntArray(3)`
 * went out verbatim, and so did `List(3) { it }`, as `List(3, function(it) … end)` — each a call to a global no lua
 * runtime defines, which loads and then fails the first time it runs. No test ran one, so nothing said so.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class LuaSizedFactoryTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-sized-factory").toFile()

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
    fun `a sized primitive array is filled with its element default`() {
        val ints = IntArray(3)
        val flags = BooleanArray(2)
        val doubles = DoubleArray(1)
        val kotlin = "" + ints[2] + ints.size + "," + flags[1] + flags.size + "," + (doubles[0] == 0.0)
        val lua =
            runProbe(
                """
                fun probe(): String {
                    val ints = IntArray(3)
                    val flags = BooleanArray(2)
                    val doubles = DoubleArray(1)
                    return "" + ints[2] + ints.size + "," + flags[1] + flags.size + "," + (doubles[0] == 0.0)
                }
                """,
            )
        assertEquals(kotlin, lua)
    }

    @Test
    fun `an initializer receives each index`() {
        val squares = IntArray(3) { it * it }
        val names = Array(2) { "x$it" }
        val kotlin = "" + squares[0] + squares[1] + squares[2] + squares.size + "," + names[0] + names[1] + names.size
        val lua =
            runProbe(
                """
                fun probe(): String {
                    val squares = IntArray(3) { it * it }
                    val names = Array(2) { "x${'$'}it" }
                    return "" + squares[0] + squares[1] + squares[2] + squares.size + "," + names[0] + names[1] + names.size
                }
                """,
            )
        assertEquals(kotlin, lua)
    }

    @Test
    fun `List and MutableList build from an initializer`() {
        val xs = List(3) { it + 1 }
        val ys = MutableList(2) { it * 10 }
        ys.add(99)
        val kotlin = "" + xs[0] + xs[2] + xs.size + "," + ys[1] + ys[2] + ys.size
        val lua =
            runProbe(
                """
                fun probe(): String {
                    val xs = List(3) { it + 1 }
                    val ys = MutableList(2) { it * 10 }
                    ys.add(99)
                    return "" + xs[0] + xs[2] + xs.size + "," + ys[1] + ys[2] + ys.size
                }
                """,
            )
        assertEquals(kotlin, lua)
    }

    @Test
    fun `a sized factory can be the receiver of a call`() {
        // The shape that made the gap visible: the factory's result read straight away.
        val kotlin = "" + IntArray(4).size + "," + List(2) { it }.size
        val lua = runProbe("""fun probe(): String = "" + IntArray(4).size + "," + List(2) { it }.size""")
        assertEquals(kotlin, lua)
    }
}
