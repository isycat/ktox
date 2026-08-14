package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

// probe
class ZzDelegateMinTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-delegate-min").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun report(
        label: String,
        source: String,
    ) {
        println("=== $label ===")
        val lua =
            try {
                transpile(source)
            } catch (t: Throwable) {
                println("TRANSPILE-ERROR: ${t::class.qualifiedName}: ${t.message}")
                println("=== end $label ===")
                return
            }
        println(lua)
        try {
            val globals = JsePlatform.standardGlobals()
            globals.load(lua, "@Test.lua").call()
            println("RESULT: [${globals.get("probe").call().tojstring()}]")
        } catch (t: Throwable) {
            println("RUNTIME-ERROR: ${t::class.qualifiedName}: ${t.message}")
        }
        println("=== end $label ===")
    }

    @Test
    fun `top-level delegated property`() {
        report(
            "top-level-delegate",
            """
            import kotlin.reflect.KProperty

            object D {
                operator fun getValue(thisRef: Any?, property: KProperty<*>): Int = 42
            }

            val v: Int by D

            fun probe(): String = "${'$'}v"
            """,
        )
    }

    @Test
    fun `local delegated variable`() {
        report(
            "local-delegate",
            """
            import kotlin.reflect.KProperty

            object D {
                operator fun getValue(thisRef: Any?, property: KProperty<*>): Int = 42
            }

            fun probe(): String {
                val v: Int by D
                return "${'$'}v"
            }
            """,
        )
    }

    @Test
    fun `observable delegate`() {
        report(
            "observable",
            """
            import kotlin.properties.Delegates

            var log = ""

            class H {
                var v: Int by Delegates.observable(0) { _, old, new -> log += "${'$'}old->${'$'}new" }
            }

            fun probe(): String {
                val h = H()
                h.v = 5
                return log + "/" + h.v
            }
            """,
        )
    }
}

// touch2
