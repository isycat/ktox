package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** TEMPORARY verification probe — `::name.isInitialized`. Delete before finishing. */
class ZzEvIsInitProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-ev-isinit").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    // ── JVM REFERENCE: this compiling IS the proof the Kotlin is valid ────────────────
    class H {
        lateinit var name: String

        fun ready(): Boolean = ::name.isInitialized
    }

    @Test
    fun `jvm reference answers false then true`() {
        val h = H()
        println("=== JVM === before assignment: ready() = ${h.ready()}")
        h.name = "bob"
        println("=== JVM === after  assignment: ready() = ${h.ready()}")
    }

    @Test
    fun `transpile the exact claimed source`() {
        val kotlin =
            """
            class H {
                lateinit var name: String

                fun ready(): Boolean = ::name.isInitialized
            }

            fun probe(): String {
                val h = H()
                val before = h.ready()
                h.name = "bob"
                return "" + before + "/" + h.ready()
            }
            """.trimIndent()

        val lua =
            runCatching { transpile(kotlin) }
                .getOrElse { e ->
                    println("=== TRANSPILE FAILED === ${e::class.qualifiedName}")
                    println("=== MESSAGE === ${e.message}")
                    return
                }
        println("=== LUA EMITTED ===\n$lua\n=== END LUA ===")

        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            javaClass.getResource(name)?.let { globals.load(it.readText(), name).call() }
        }
        val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
        runCatching { globals.load(body, "Test.lua").call() }
            .getOrElse {
                println("=== LUA LOAD FAILED === ${it.message}")
                return
            }
        val raw =
            runCatching { globals.load("return tostring(probe())", "c.lua").call().tojstring() }
                .getOrElse { "!! RAISED: ${it.message?.take(300)}" }
        println("=== LUA RESULT === probe() -> $raw   (JVM says false/true)")
    }

    /** Narrow the blame: is it `::name` at all, or specifically the `.isInitialized` read? */
    @Test
    fun `minimise - bare property reference without isInitialized`() {
        val kotlin =
            """
            class H {
                lateinit var name: String

                fun ref(): Any = ::name
            }
            """.trimIndent()
        val out = runCatching { transpile(kotlin) }
        println("=== BARE ::name (no isInitialized) === ${out.exceptionOrNull()?.message ?: "TRANSPILED OK"}")
    }

    /** Same shape but a NON-lateinit property, to see whether `lateinit` is the trigger. */
    @Test
    fun `minimise - property reference to a normal var`() {
        val kotlin =
            """
            class H {
                var name: String = "x"

                fun ref(): Any = ::name
            }
            """.trimIndent()
        val out = runCatching { transpile(kotlin) }
        println("=== ::name on a NORMAL var === ${out.exceptionOrNull()?.message ?: "TRANSPILED OK"}")
    }

    /** Does a plain lateinit property (no reference at all) survive? */
    @Test
    fun `minimise - lateinit alone, no callable reference`() {
        val kotlin =
            """
            class H {
                lateinit var name: String
            }

            fun probe(): String {
                val h = H()
                h.name = "bob"
                return h.name
            }
            """.trimIndent()
        val lua =
            runCatching { transpile(kotlin) }
                .getOrElse {
                    println("=== LATEINIT ALONE === TRANSPILE FAILED: ${it.message}")
                    return
                }
        println("=== LATEINIT ALONE === TRANSPILED OK\n$lua")
    }
}
