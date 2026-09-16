package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `equals(other, ignoreCase)` with a nil receiver or a nil argument, transpiled and EXECUTED under LuaJ against what
 * the real Kotlin stdlib answers in this JVM. Lua's helper lowercases only when BOTH operands are strings and
 * compares with `==` otherwise, which is Kotlin's answer for nil — this pins that, beside the JS twin where the same
 * shape threw.
 */
class LuaStringEqualsNullTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-equals-null").toFile()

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
    fun `equals with a null operand answers what Kotlin answers`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val on = true
        val off = false
        val none: String? = null
        val upper: String? = "A"
        return listOf(
            none.equals(null, ignoreCase = true),
            none.equals("a", ignoreCase = true),
            "a".equals(null, ignoreCase = true),
            upper.equals("a", ignoreCase = true),
            none.equals(null, ignoreCase = on),
            none.equals("a", ignoreCase = on),
            "a".equals(none, ignoreCase = on),
            none.equals(null, ignoreCase = off),
            "a".equals(none, ignoreCase = off),
            upper.equals(none, ignoreCase = false),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val on = true
                val off = false
                val none: String? = null
                val upper: String? = "A"
                return listOf(
                    none.equals(null, ignoreCase = true),
                    none.equals("a", ignoreCase = true),
                    "a".equals(null, ignoreCase = true),
                    upper.equals("a", ignoreCase = true),
                    none.equals(null, ignoreCase = on),
                    none.equals("a", ignoreCase = on),
                    "a".equals(none, ignoreCase = on),
                    none.equals(null, ignoreCase = off),
                    "a".equals(none, ignoreCase = off),
                    upper.equals(none, ignoreCase = false),
                ).joinToString("|")
            }
            """
    }
}
