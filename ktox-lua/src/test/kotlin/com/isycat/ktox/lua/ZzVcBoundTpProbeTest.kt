package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

@JvmInline
value class ZzVcId2(val v: Int)

private fun <T : ZzVcId2> jvmUnwrap(x: T): Int = x.v

private fun jvmProbe(): String = jvmUnwrap(ZzVcId2(9)).toString()

class ZzVcBoundTpProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-vcbound-probe").toFile()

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

    @Test
    fun `probe A - value class read through bounded type parameter`() {
        val src =
            """
            @JvmInline
            value class Id(val v: Int)

            fun <T : Id> unwrap(x: T): Int = x.v

            fun probe(): String = unwrap(Id(9)).toString()
            """
        val lua = runCatching { transpile(src) }.getOrElse { "!!TRANSPILE ERROR: ${it::class.qualifiedName}: ${it.message}" }
        println("=== PROBE A LUA ===\n$lua\n=== END ===")
        println("JVM  = ${jvmProbe()}")
        if (!lua.startsWith("!!")) println("LUA  = ${runLua(lua, "probe()")}")
    }

    @Test
    fun `probe B - control - no type parameter`() {
        val src =
            """
            @JvmInline
            value class Id(val v: Int)

            fun unwrap(x: Id): Int = x.v

            fun probe(): String = unwrap(Id(9)).toString()
            """
        val lua = runCatching { transpile(src) }.getOrElse { "!!TRANSPILE ERROR: ${it::class.qualifiedName}: ${it.message}" }
        println("=== PROBE B LUA ===\n$lua\n=== END ===")
        println("JVM  = ${jvmProbe()}")
        if (!lua.startsWith("!!")) println("LUA  = ${runLua(lua, "probe()")}")
    }

    @Test
    fun `probe D - class with bounded type parameter property`() {
        val src =
            """
            @JvmInline
            value class Id(val v: Int)

            class Box<T : Id>(val item: T) {
                fun peek(): Int = item.v
            }

            fun probe(): String = Box(Id(7)).peek().toString()
            """
        val lua = runCatching { transpile(src) }.getOrElse { "!!TRANSPILE ERROR: ${it::class.qualifiedName}: ${it.message}" }
        println("=== PROBE D LUA ===\n$lua\n=== END ===")
        println("JVM  = 7")
        if (!lua.startsWith("!!")) println("LUA  = ${runLua(lua, "probe()")}")
    }
}
