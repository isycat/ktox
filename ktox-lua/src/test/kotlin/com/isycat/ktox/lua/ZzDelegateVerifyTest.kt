package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

class ZzDelegateVerifyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-delegate-verify").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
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
        println("--- run ---")
        try {
            println("RESULT: [${run(lua)}]")
        } catch (t: Throwable) {
            println("RUNTIME-ERROR: ${t::class.qualifiedName}: ${t.message}")
        }
        println("=== end $label ===")
    }

    @Test
    fun `custom getValue delegate`() {
        report(
            "custom-getValue",
            """
            import kotlin.reflect.KProperty

            class Doubler {
                operator fun getValue(thisRef: Any?, property: KProperty<*>): Int = 21 * 2
            }

            class H {
                val v: Int by Doubler()
            }

            fun probe(): String = "${'$'}{H().v}"
            """,
        )
    }

    @Test
    fun `map delegate`() {
        report(
            "map-delegate",
            """
            class H(map: Map<String, Any?>) {
                val name: String by map
            }

            fun probe(): String = H(mapOf("name" to "bob")).name
            """,
        )
    }

    @Test
    fun `shared top-level delegate`() {
        report(
            "shared-top-level",
            """
            import kotlin.reflect.KProperty

            class Fixed(private val n: Int) {
                operator fun getValue(thisRef: Any?, property: KProperty<*>): Int = n
            }

            val shared = Fixed(42)

            class H {
                val v: Int by shared
            }

            fun probe(): String = "${'$'}{H().v}"
            """,
        )
    }

    @Test
    fun `var delegate with setValue`() {
        report(
            "var-setValue",
            """
            import kotlin.reflect.KProperty

            var log = ""

            class Store {
                private var n: Int = 0

                operator fun getValue(thisRef: Any?, property: KProperty<*>): Int = n

                operator fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
                    log += "SET:" + value
                    n = value
                }
            }

            class H {
                var v: Int by Store()
            }

            fun probe(): String {
                val h = H()
                h.v = 9
                return log + "/" + h.v
            }
            """,
        )
    }

    @Test
    fun `lazy control`() {
        report(
            "lazy-control",
            """
            class H {
                val v: Int by lazy { 42 }
            }

            fun probe(): String = "${'$'}{H().v}"
            """,
        )
    }
}
