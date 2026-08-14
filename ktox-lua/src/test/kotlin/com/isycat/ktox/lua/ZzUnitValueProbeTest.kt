package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

class ZzUnitValueProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-unit-probe").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun runLua(
        lua: String,
        call: String,
    ): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        return runCatching {
            globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
            globals.load("return tostring($call)", "case.lua").call().tojstring()
        }.getOrElse { "!!ERROR: ${it.message}" }
    }

    // ---- the real Kotlin, compiled by this JVM, for the oracle ----
    private fun jvmProbe(): String {
        val xs = mutableListOf<Unit>()
        xs.add(Unit)
        return xs.size.toString()
    }

    private fun jvmF(): Unit {}

    private fun jvmEq(): Boolean {
        val u = jvmF()
        return u == Unit
    }

    @Test
    fun `probe A - Unit as a value added to a list`() {
        val src =
            """
            fun probe(): String {
                val xs = mutableListOf<Unit>()
                xs.add(Unit)
                return xs.size.toString()
            }
            """
        val lua = transpile(src)
        println("=== PROBE A LUA ===\n$lua\n=== END ===")
        println("JVM  = ${jvmProbe()}")
        println("LUA  = ${runLua(lua, "probe()")}")
    }

    @Test
    fun `probe B - u equals Unit`() {
        val src =
            """
            fun f(): Unit {}

            fun probe(): Boolean {
                val u = f()
                return u == Unit
            }
            """
        val lua = transpile(src)
        println("=== PROBE B LUA ===\n$lua\n=== END ===")
        println("JVM  = ${jvmEq()}")
        println("LUA  = ${runLua(lua, "probe()")}")
    }

    @Test
    fun `probe C - smallest - Unit in a val`() {
        val src =
            """
            fun probe(): String {
                val u = Unit
                return u.toString()
            }
            """
        val lua = transpile(src)
        println("=== PROBE C LUA ===\n$lua\n=== END ===")
        println("JVM  = ${Unit.toString()}")
        println("LUA  = ${runLua(lua, "probe()")}")
    }

    @Test
    fun `probe D - Unit returned directly`() {
        val src =
            """
            fun probe(): Any = Unit
            """
        val lua = transpile(src)
        println("=== PROBE D LUA ===\n$lua\n=== END ===")
        println("JVM  = ${(Unit as Any)}")
        println("LUA  = ${runLua(lua, "probe()")}")
    }

    @Test
    fun `probe E - listOf Unit size`() {
        val src =
            """
            fun probe(): String = listOf(Unit).size.toString()
            """
        val lua = transpile(src)
        println("=== PROBE E LUA ===\n$lua\n=== END ===")
        println("JVM  = ${listOf(Unit).size}")
        println("LUA  = ${runLua(lua, "probe()")}")
    }
}
