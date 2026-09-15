package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A standard library call spelled with its package and no import, EXECUTED under LuaJ. Every target maps the standard
 * library's modules from a file's imports, so `kotlin.random.Random.nextInt(1, 2)` reached no `ktox_random` and went out
 * as a colon call on a `Random` global nothing defines.
 */
class LuaQualifiedStandardLibraryTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-qualified-stdlib").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua", "/ktox_random.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        // The emitted file opens with `require("ktox-lib")`; the libs are already in these globals.
        globals.load("require = function() end ktox_require = function() end", "stub.lua").call()
        val actual =
            runCatching {
                globals.load(lua, "Test.lua").call()
                globals.load("return tostring(probe())", "probe.lua").call().tojstring()
            }.getOrElse { "!! ${it.message}" }
        assertEquals(expected, actual, "probe() under LuaJ:\n$lua")
    }

    @Test
    fun `standard library calls spelled with their package reach the standard library`() {
        assertProbe(
            """
            fun probe(): String {
                val roll = kotlin.random.Random.nextInt(1, 2)
                val magnitude = kotlin.math.abs(-3)
                val larger = kotlin.math.max(2, 5)
                val count = kotlin.collections.listOf(1, 2, 3).size
                return "" + roll + "," + magnitude + "," + larger + "," + count
            }
            """,
            "1,3,5,3",
        )
    }
}
