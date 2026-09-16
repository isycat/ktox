package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `+=` and `-=` on a MutableList change THAT list, transpiled and EXECUTED under LuaJ against what the real Kotlin
 * stdlib answers in this JVM. Kotlin resolves them to plusAssign/minusAssign — an add and a remove in place — so
 * every name holding the list sees the change. The emission rebound the name to a table built by ktox_listAppend,
 * which copies, so a list reached through a second name, a field or a parameter never saw the write.
 */
class LuaListPlusAssignTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-list-plusassign").toFile()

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
        globals.load(LuaTimeLimit())
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        globals.load("require = function() end", "stub.lua").call()
        return runCatching {
            globals.load(lua, "Test.lua").call()
            globals.load("return tostring(probe())", "probe.lua").call().tojstring()
        }.getOrElse { "!! ${it.message}\n$lua" }
    }

    @Test
    fun `plusAssign on a mutable list answers what Kotlin answers`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    private fun fill(target: MutableList<Int>) {
        target += 9
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val xs = mutableListOf(1)
        val alias = xs
        xs += 2
        xs -= 1
        fill(xs)
        var ro: List<Int> = listOf(1)
        val kept = ro
        ro = ro + 2
        return "" + xs.size + "|" + alias.size + "|" + alias.joinToString(",") + "|" + ro.size + "|" + kept.size
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun fill(target: MutableList<Int>) {
                target += 9
            }

            fun probe(): String {
                val xs = mutableListOf(1)
                val alias = xs
                xs += 2
                xs -= 1
                fill(xs)
                var ro: List<Int> = listOf(1)
                val kept = ro
                ro = ro + 2
                return "" + xs.size + "|" + alias.size + "|" + alias.joinToString(",") + "|" + ro.size + "|" + kept.size
            }
            """
    }
}
