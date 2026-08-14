package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

// TEMPORARY PROBE — delete before finishing.
class ZzCallableRefLazyProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-refLazy").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(lua: String): String =
        runCatching {
            val globals = JsePlatform.standardGlobals()
            globals.load(lua, "@Test.lua").call()
            globals.get("probe").call().tojstring()
        }.fold({ "OK: $it" }, { "THREW: ${it::class.simpleName}: ${it.message}" })

    @Test
    fun `member lazy with callable reference initializer`() {
        val src =
            """
            fun compute(): Int = 42

            class H {
                val v: Int by lazy(::compute)
            }

            fun probe(): String = "${'$'}{H().v}"
            """
        val lua = runCatching { transpile(src) }.getOrElse { "TRANSPILE THREW: ${it::class.simpleName}: ${it.message}" }
        println("=== MEMBER ::compute LUA ===\n$lua")
        println("=== MEMBER ::compute RESULT === " + if (lua.startsWith("TRANSPILE THREW")) lua else run(lua))
    }

    @Test
    fun `member lazy with NONE mode and trailing lambda control`() {
        val src =
            """
            class H {
                val v: Int by lazy(LazyThreadSafetyMode.NONE) { 42 }
            }

            fun probe(): String = "${'$'}{H().v}"
            """
        val lua = runCatching { transpile(src) }.getOrElse { "TRANSPILE THREW: ${it::class.simpleName}: ${it.message}" }
        println("=== MEMBER NONE-lambda LUA ===\n$lua")
        println("=== MEMBER NONE-lambda RESULT === " + if (lua.startsWith("TRANSPILE THREW")) lua else run(lua))
    }

    @Test
    fun `top level lazy with callable reference initializer`() {
        val src =
            """
            fun compute(): Int = 42

            val v: Int by lazy(::compute)

            fun probe(): String = "${'$'}v"
            """
        val lua = runCatching { transpile(src) }.getOrElse { "TRANSPILE THREW: ${it::class.simpleName}: ${it.message}" }
        println("=== TOPLEVEL ::compute LUA ===\n$lua")
        println("=== TOPLEVEL ::compute RESULT === " + if (lua.startsWith("TRANSPILE THREW")) lua else run(lua))
    }

    @Test
    fun `member lazy with a non-lambda function-typed variable initializer`() {
        val src =
            """
            val maker: () -> Int = { 42 }

            class H {
                val v: Int by lazy(maker)
            }

            fun probe(): String = "${'$'}{H().v}"
            """
        val lua = runCatching { transpile(src) }.getOrElse { "TRANSPILE THREW: ${it::class.simpleName}: ${it.message}" }
        println("=== MEMBER lazy(maker) LUA ===\n$lua")
        println("=== MEMBER lazy(maker) RESULT === " + if (lua.startsWith("TRANSPILE THREW")) lua else run(lua))
    }

    @Test
    fun `jvm truth for the same kotlin`() {
        // The identical Kotlin, compiled by the JVM toolchain: proves the source is valid and what it answers.
        println("=== JVM ANSWER === " + Jvm.probe())
    }

    private object Jvm {
        fun compute(): Int = 42

        class H {
            val v: Int by lazy(::compute)
        }

        fun probe(): String = "${H().v}"
    }
}
