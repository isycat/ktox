package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * replaceAfter / replaceBefore (+Last), regionMatches and findAnyOf / findLastAnyOf, transpiled and EXECUTED under LuaJ,
 * against what the real Kotlin stdlib answers in this JVM. None of them was in a registry, so each went out as a colon
 * call on a lua string with no such method and was a nil call the first time it ran (#234).
 */
class LuaStringReplaceFindTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-replace-find").toFile()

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
        // A search that never ends has to fail here, not hang the suite.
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
    fun `the replace family, regionMatches and findAnyOf answer what Kotlin answers`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        fun show(p: Pair<Int, String>?): String = if (p == null) "null" else "" + p.first + ":" + p.second
        val s = "key=value=more"
        val t = "one two three"
        val u = "one two one"
        val empty = ""
        return listOf(
            s.replaceAfter("=", "X"),
            s.replaceAfterLast("=", "X"),
            s.replaceBefore("=", "K"),
            s.replaceBeforeLast("=", "K"),
            s.replaceAfter("#", "X"),
            s.replaceAfter("#", "X", "none"),
            s.replaceBefore('=', "K"),
            s.replaceAfter(replacement = "R", delimiter = "value"),
            s.replaceBeforeLast("", "E"),
            s.replaceAfterLast("", "E"),
            empty.replaceAfterLast("", "E"),
            "abc".regionMatches(1, "xbcx", 1, 2).toString(),
            "abc".regionMatches(0, "ABC", 0, 3).toString(),
            "abc".regionMatches(thisOffset = 0, other = "ABC", otherOffset = 0, length = 3, ignoreCase = true).toString(),
            "abc".regionMatches(2, "xbc", 1, 2).toString(),
            show(t.findAnyOf(listOf("two", "one"))),
            show(t.findAnyOf(listOf("x", "three"), 2)),
            show(t.findAnyOf(listOf("TWO"), ignoreCase = true)),
            show(t.findAnyOf(listOf("zz"))),
            show(u.findLastAnyOf(listOf("one", "two"))),
            show(u.findLastAnyOf(listOf("two"), 6)),
            show(u.findLastAnyOf(listOf("ONE"), ignoreCase = true)),
            // An empty needle, from past the end, from the default start, and in an empty receiver.
            show("abc".findLastAnyOf(listOf(""), 10)),
            show("abc".findLastAnyOf(listOf(""))),
            show(empty.findLastAnyOf(listOf(""))),
            show("abc".findAnyOf(listOf(""), 10)),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun show(p: Pair<Int, String>?): String = if (p == null) "null" else "" + p.first + ":" + p.second

            fun probe(): String {
                val s = "key=value=more"
                val t = "one two three"
                val u = "one two one"
                val empty = ""
                return listOf(
                    s.replaceAfter("=", "X"),
                    s.replaceAfterLast("=", "X"),
                    s.replaceBefore("=", "K"),
                    s.replaceBeforeLast("=", "K"),
                    s.replaceAfter("#", "X"),
                    s.replaceAfter("#", "X", "none"),
                    s.replaceBefore('=', "K"),
                    s.replaceAfter(replacement = "R", delimiter = "value"),
                    s.replaceBeforeLast("", "E"),
                    s.replaceAfterLast("", "E"),
                    empty.replaceAfterLast("", "E"),
                    "abc".regionMatches(1, "xbcx", 1, 2).toString(),
                    "abc".regionMatches(0, "ABC", 0, 3).toString(),
                    "abc".regionMatches(thisOffset = 0, other = "ABC", otherOffset = 0, length = 3, ignoreCase = true).toString(),
                    "abc".regionMatches(2, "xbc", 1, 2).toString(),
                    show(t.findAnyOf(listOf("two", "one"))),
                    show(t.findAnyOf(listOf("x", "three"), 2)),
                    show(t.findAnyOf(listOf("TWO"), ignoreCase = true)),
                    show(t.findAnyOf(listOf("zz"))),
                    show(u.findLastAnyOf(listOf("one", "two"))),
                    show(u.findLastAnyOf(listOf("two"), 6)),
                    show(u.findLastAnyOf(listOf("ONE"), ignoreCase = true)),
                    show("abc".findLastAnyOf(listOf(""), 10)),
                    show("abc".findLastAnyOf(listOf(""))),
                    show(empty.findLastAnyOf(listOf(""))),
                    show("abc".findAnyOf(listOf(""), 10)),
                ).joinToString("|")
            }
            """
    }
}
