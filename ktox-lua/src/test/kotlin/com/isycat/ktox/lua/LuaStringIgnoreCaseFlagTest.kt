package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An ignoreCase held in a variable, transpiled and EXECUTED under LuaJ against what the real Kotlin stdlib answers in
 * this JVM, for every String member that takes one. The flag's value is only known at run time, so a lowering that
 * decides case-blindness from the argument's spelling answers wrong for one of the two values.
 */
class LuaStringIgnoreCaseFlagTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-ignorecase-flag").toFile()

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
        // The emitted file opens with `require("ktox-lib")`; the lib is already in these globals.
        globals.load("require = function() end", "stub.lua").call()
        return runCatching {
            globals.load(lua, "Test.lua").call()
            globals.load("return tostring(probe())", "probe.lua").call().tojstring()
        }.getOrElse { "!! ${it.message}\n$lua" }
    }

    @Test
    fun `an ignoreCase held in a variable answers what Kotlin answers`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val on = true
        val off = false
        val mixed = "aXbX"
        return listOf(
            mixed.contains("x", ignoreCase = on),
            mixed.contains("x", ignoreCase = off),
            mixed.contains('x', ignoreCase = off),
            mixed.indexOf("x", ignoreCase = on),
            mixed.indexOf("x", ignoreCase = off),
            mixed.indexOf('x', ignoreCase = off),
            mixed.lastIndexOf("x", ignoreCase = on),
            mixed.lastIndexOf("x", ignoreCase = off),
            mixed.startsWith("AX", ignoreCase = on),
            mixed.startsWith("AX", ignoreCase = off),
            mixed.startsWith('A', ignoreCase = on),
            mixed.endsWith("bx", ignoreCase = on),
            mixed.endsWith("bx", ignoreCase = off),
            mixed.equals("AXBX", ignoreCase = on),
            mixed.equals("AXBX", ignoreCase = off),
            mixed.compareTo("AXBX", ignoreCase = on),
            mixed.compareTo("AXBX", ignoreCase = off),
        ).joinToString("|")
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun probe(): String {
                val on = true
                val off = false
                val mixed = "aXbX"
                return listOf(
                    mixed.contains("x", ignoreCase = on),
                    mixed.contains("x", ignoreCase = off),
                    mixed.contains('x', ignoreCase = off),
                    mixed.indexOf("x", ignoreCase = on),
                    mixed.indexOf("x", ignoreCase = off),
                    mixed.indexOf('x', ignoreCase = off),
                    mixed.lastIndexOf("x", ignoreCase = on),
                    mixed.lastIndexOf("x", ignoreCase = off),
                    mixed.startsWith("AX", ignoreCase = on),
                    mixed.startsWith("AX", ignoreCase = off),
                    mixed.startsWith('A', ignoreCase = on),
                    mixed.endsWith("bx", ignoreCase = on),
                    mixed.endsWith("bx", ignoreCase = off),
                    mixed.equals("AXBX", ignoreCase = on),
                    mixed.equals("AXBX", ignoreCase = off),
                    mixed.compareTo("AXBX", ignoreCase = on),
                    mixed.compareTo("AXBX", ignoreCase = off),
                ).joinToString("|")
            }
            """
    }
}
