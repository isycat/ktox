package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * split on plain delimiters at its edges, transpiled and EXECUTED under LuaJ against what the real Kotlin stdlib answers
 * in this JVM: an empty delimiter alone and among others, limit (including 1 and a negative one, which throws),
 * ignoreCase, the Char overloads, and an empty receiver. One non-empty delimiter walks indexOf; anything else walks
 * findAnyOf, stepping one character past an empty match.
 */
class LuaStringSplitEdgeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-split-edge").toFile()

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
        // Several delimiters with an empty one grew the result forever; that has to fail here, not hang.
        globals.load(LuaTimeLimit())
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        // The emitted file opens with `require("ktox-lib")`; the lib is already in these globals.
        globals.load("require = function() end", "stub.lua").call()
        return runCatching {
            globals.load(lua, "Test.lua").call()
            globals.load("return tostring(probe())", "probe.lua").call().tojstring()
        }.getOrElse { "!! ${it.message}\n$lua" }
    }

    @Test
    fun `split answers what Kotlin answers at the edges`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    @Test
    fun `split takes ignoreCase`() {
        assertEquals(kotlinIgnoreCaseAnswer(), runProbe(IGNORE_CASE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val abc = "abc"
        val empty = ""
        val commas = "a,b,,c"
        val digits = "a1b2c"
        val framed = ",a,"
        val ab = "ab"
        val nothing = ""
        val negative =
            try {
                abc.split(",", limit = -1)
                "no"
            } catch (e: IllegalArgumentException) {
                "threw"
            }
        return listOf(
            abc.split("").joinToString("/"),
            abc.split("", limit = 2).joinToString("/"),
            abc.split("b", "").joinToString("/"),
            abc.split("", "b").joinToString("/"),
            empty.split("").joinToString("/"),
            commas.split(",").joinToString("/"),
            commas.split(",", limit = 2).joinToString("/"),
            commas.split(",", limit = 1).joinToString("/"),
            digits.split("1", "2", limit = 2).joinToString("/"),
            "a.b".split('.').joinToString("/"),
            "a.b-c".split('.', '-').joinToString("/"),
            framed.split(",").joinToString("/"),
            empty.split(",").joinToString("/"),
            ab.split(nothing).joinToString("/"),
            negative,
        ).joinToString("|")
    }

    /** The ignoreCase probe's expressions, evaluated by the real stdlib. */
    private fun kotlinIgnoreCaseAnswer(): String {
        val mixed = "aXbxc"
        val on = true
        val off = false
        return listOf(
            mixed.split("x", ignoreCase = true).joinToString("/"),
            mixed.split('x', ignoreCase = true).joinToString("/"),
            mixed.split("X", "b", ignoreCase = true).joinToString("/"),
            mixed.split("x", ignoreCase = true, limit = 2).joinToString("/"),
            mixed.split("x", ignoreCase = on).joinToString("/"),
            mixed.split("x", ignoreCase = off).joinToString("/"),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val abc = "abc"
                val empty = ""
                val commas = "a,b,,c"
                val digits = "a1b2c"
                val framed = ",a,"
                val ab = "ab"
                val nothing = ""
                val negative =
                    try {
                        abc.split(",", limit = -1)
                        "no"
                    } catch (e: IllegalArgumentException) {
                        "threw"
                    }
                return listOf(
                    abc.split("").joinToString("/"),
                    abc.split("", limit = 2).joinToString("/"),
                    abc.split("b", "").joinToString("/"),
                    abc.split("", "b").joinToString("/"),
                    empty.split("").joinToString("/"),
                    commas.split(",").joinToString("/"),
                    commas.split(",", limit = 2).joinToString("/"),
                    commas.split(",", limit = 1).joinToString("/"),
                    digits.split("1", "2", limit = 2).joinToString("/"),
                    "a.b".split('.').joinToString("/"),
                    "a.b-c".split('.', '-').joinToString("/"),
                    framed.split(",").joinToString("/"),
                    empty.split(",").joinToString("/"),
                    ab.split(nothing).joinToString("/"),
                    negative,
                ).joinToString("|")
            }
            """

        const val IGNORE_CASE_SOURCE = """
            fun probe(): String {
                val mixed = "aXbxc"
                val on = true
                val off = false
                return listOf(
                    mixed.split("x", ignoreCase = true).joinToString("/"),
                    mixed.split('x', ignoreCase = true).joinToString("/"),
                    mixed.split("X", "b", ignoreCase = true).joinToString("/"),
                    mixed.split("x", ignoreCase = true, limit = 2).joinToString("/"),
                    mixed.split("x", ignoreCase = on).joinToString("/"),
                    mixed.split("x", ignoreCase = off).joinToString("/"),
                ).joinToString("|")
            }
            """
    }
}
