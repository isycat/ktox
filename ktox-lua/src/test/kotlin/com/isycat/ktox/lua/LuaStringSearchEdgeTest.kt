package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * indexOf and lastIndexOf at their edges, transpiled and EXECUTED under LuaJ against what the real Kotlin stdlib answers
 * in this JVM: a startIndex before the start or past the end, an empty needle or receiver, ignoreCase, and the Char
 * overload. A case-sensitive search is the JVM's String.indexOf / lastIndexOf, and ignoreCase is Kotlin's own region
 * scan; the two clamp startIndex differently at the ends.
 */
class LuaStringSearchEdgeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-search").toFile()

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
        // lastIndexOf("") looped forever before; it has to fail here, not hang.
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
    fun `indexOf and lastIndexOf answer what Kotlin answers at the edges`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val abcb = "abcb"
        val abc = "abc"
        val empty = ""
        val mixed = "aXbX"
        val twice = "abcabc"
        return listOf(
            abcb.lastIndexOf("b", 2),
            abcb.lastIndexOf('b', 2),
            abc.lastIndexOf(""),
            empty.lastIndexOf(""),
            abc.lastIndexOf("", 10),
            abc.lastIndexOf("", 10, ignoreCase = true),
            abc.lastIndexOf("a", -1),
            abc.lastIndexOf('a', -1),
            mixed.lastIndexOf("x", 2, ignoreCase = true),
            mixed.lastIndexOf('x', ignoreCase = true),
            twice.lastIndexOf("bc", 3),
            twice.lastIndexOf("bc", 4),
            abc.lastIndexOf("abcd"),
            abc.indexOf("a", -2),
            abc.indexOf('a', -2),
            abc.indexOf("", 10),
            abc.indexOf("", 10, ignoreCase = true),
            abc.indexOf("", 3, ignoreCase = true),
            mixed.indexOf("x", 2, ignoreCase = true),
            abc.indexOf('c', 5),
            empty.indexOf(""),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val abcb = "abcb"
                val abc = "abc"
                val empty = ""
                val mixed = "aXbX"
                val twice = "abcabc"
                return listOf(
                    abcb.lastIndexOf("b", 2),
                    abcb.lastIndexOf('b', 2),
                    abc.lastIndexOf(""),
                    empty.lastIndexOf(""),
                    abc.lastIndexOf("", 10),
                    abc.lastIndexOf("", 10, ignoreCase = true),
                    abc.lastIndexOf("a", -1),
                    abc.lastIndexOf('a', -1),
                    mixed.lastIndexOf("x", 2, ignoreCase = true),
                    mixed.lastIndexOf('x', ignoreCase = true),
                    twice.lastIndexOf("bc", 3),
                    twice.lastIndexOf("bc", 4),
                    abc.lastIndexOf("abcd"),
                    abc.indexOf("a", -2),
                    abc.indexOf('a', -2),
                    abc.indexOf("", 10),
                    abc.indexOf("", 10, ignoreCase = true),
                    abc.indexOf("", 3, ignoreCase = true),
                    mixed.indexOf("x", 2, ignoreCase = true),
                    abc.indexOf('c', 5),
                    empty.indexOf(""),
                ).joinToString("|")
            }
            """
    }
}
