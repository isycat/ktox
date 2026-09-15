package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * replace and replaceFirst at their edges, transpiled and EXECUTED under LuaJ against what the real Kotlin stdlib answers
 * in this JVM: an empty oldValue, an empty receiver, ignoreCase given as a literal and as a value, the Char overloads,
 * and a replacement carrying lua's pattern escape. Kotlin replaces an empty oldValue before every character and once at
 * the end, stepping past each occurrence by at least one character.
 */
class LuaStringReplaceEdgeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-replace-edge").toFile()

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
        // An empty needle reaching a string.find walk loops forever; it has to fail here, not hang.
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
    fun `replace and replaceFirst answer what Kotlin answers at the edges`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val abc = "abc"
        val ab = "ab"
        val empty = ""
        val mixed = "aXbX"
        val dotted = "a.b.c"
        val percent = "a%b"
        val aaa = "aaa"
        val nothing = ""
        val off = false
        val on = true
        return listOf(
            abc.replace("", "-"),
            empty.replace("", "-"),
            mixed.replace("x", "-", ignoreCase = true),
            mixed.replace("", "-", ignoreCase = true),
            mixed.replace('x', '-', ignoreCase = true),
            dotted.replace(".", ""),
            percent.replace("%", "%%"),
            aaa.replace("aa", "b"),
            abc.replaceFirst("", "-"),
            empty.replaceFirst("", "-"),
            mixed.replaceFirst("x", "-", ignoreCase = true),
            dotted.replaceFirst('.', '-'),
            mixed.replaceFirst('x', '-', ignoreCase = true),
            mixed.replace("x", "-", ignoreCase = off),
            mixed.replace("x", "-", ignoreCase = on),
            ab.replace(nothing, "-"),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val abc = "abc"
                val ab = "ab"
                val empty = ""
                val mixed = "aXbX"
                val dotted = "a.b.c"
                val percent = "a%b"
                val aaa = "aaa"
                val nothing = ""
                val off = false
                val on = true
                return listOf(
                    abc.replace("", "-"),
                    empty.replace("", "-"),
                    mixed.replace("x", "-", ignoreCase = true),
                    mixed.replace("", "-", ignoreCase = true),
                    mixed.replace('x', '-', ignoreCase = true),
                    dotted.replace(".", ""),
                    percent.replace("%", "%%"),
                    aaa.replace("aa", "b"),
                    abc.replaceFirst("", "-"),
                    empty.replaceFirst("", "-"),
                    mixed.replaceFirst("x", "-", ignoreCase = true),
                    dotted.replaceFirst('.', '-'),
                    mixed.replaceFirst('x', '-', ignoreCase = true),
                    mixed.replace("x", "-", ignoreCase = off),
                    mixed.replace("x", "-", ignoreCase = on),
                    ab.replace(nothing, "-"),
                ).joinToString("|")
            }
            """
    }
}
