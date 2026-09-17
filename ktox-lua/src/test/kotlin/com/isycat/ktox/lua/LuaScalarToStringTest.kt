package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `toString()` on a number or a Boolean, EXECUTED under LuaJ: its value is a string, whatever is done with it next.
 *
 * The JS twin (JsScalarToStringTest) is where a number stayed a number after `toString()`; this pins the same shapes
 * here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaScalarToStringTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-scalar-to-string").toFile()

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
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    private fun probe(body: String): String = runProbe("fun probe(): String {\n$body\n}\n")

    @Test
    fun `two Ints turned into strings are joined, not added`() {
        val a = 1
        val b = 2
        assertEquals(a.toString() + b.toString(), probe("val a = 1\nval b = 2\nreturn a.toString() + b.toString()"))
    }

    @Test
    fun `a number's string has a length and equals its text`() {
        val s = (40 + 2).toString()
        assertEquals(
            "" + s.length + "," + (s == "42"),
            probe("val s = (40 + 2).toString()\nreturn \"\" + s.length + \",\" + (s == \"42\")"),
        )
    }

    @Test
    fun `a number's string takes string functions`() {
        val n = 7
        assertEquals(n.toString().padStart(3, '0'), probe("val n = 7\nreturn n.toString().padStart(3, '0')"))
    }

    @Test
    fun `a Boolean's string`() {
        val f = 3 > 4
        assertEquals(f.toString() + f.toString().length, probe("val f = 3 > 4\nreturn f.toString() + f.toString().length"))
    }
}
