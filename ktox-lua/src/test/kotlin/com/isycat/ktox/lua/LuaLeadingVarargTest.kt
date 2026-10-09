package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * A vararg that is not the last parameter: Kotlin fills it positionally and reaches what follows
 * by name. Lua's `...` must be last — `function f(..., sep)` does not parse in the game's 5.1 —
 * so the elements arrive packed as one table. Executed under LuaJ (which is lenient about the
 * bad shape, hence the text assertion too).
 */
class LuaLeadingVarargTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-leading-vararg").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        LuaTestRuntime.installRequire(globals)
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    private val source =
        """
        fun tag(vararg xs: Int, sep: String = ",", wrap: (String) -> String): String {
            val parts = mutableListOf<String>()
            for (x in xs) parts.add(x.toString())
            return wrap(parts.joinToString(sep))
        }

        class Picker {
            fun chooses(vararg options: String, tail: String): String {
                var joined = ""
                for (option in options) joined += option + "|"
                return joined + tail + options.size
            }
        }

        fun sum(vararg xs: Int): Int {
            var s = 0
            for (x in xs) s += x
            return s
        }

        fun probe(): String =
            tag(1, 2, sep = ";") { "[" + it + "]" } + " " + tag(3) { it } + " " + tag { "(" + it + ")" } + " " +
                Picker().chooses("a", "b", tail = "!") + " " + sum(4, 5) + " " +
                tag(1, *intArrayOf(2, 3), sep = "-") { it } + " " + Picker().chooses(*arrayOf("c"), "d", tail = "?")
        """

    @Test
    fun `a leading vararg arrives packed, a trailing one stays the rest parameter`() {
        val lua = transpile(source)
        assertFalse(lua.contains("(..., "), "no `...` anywhere but last:\n$lua")
        assertEquals("[1;2] 3 () a|b|!2 9 1-2-3 c|d|?2", run(lua))
    }
}
