package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

class ZzReifiedProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-reified-probe").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(name: String, source: String) {
        println("=== $name : KOTLIN ===")
        println(source.trimIndent())
        val lua =
            try {
                transpile(source)
            } catch (t: Throwable) {
                println("=== $name : TRANSPILE FAILED ===")
                println(t::class.qualifiedName + ": " + t.message)
                return
            }
        println("=== $name : LUA ===")
        println(lua)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        try {
            globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
            val r = globals.get("probe").call()
            println("=== $name : LUA ANSWER === " + r.tojstring())
        } catch (t: Throwable) {
            println("=== $name : LUA RUNTIME ERROR === " + t::class.qualifiedName + ": " + t.message)
        }
    }

    @Test
    fun probeIsA() {
        run(
            "isA",
            """
            inline fun <reified T> isA(x: Any): Boolean = x is T

            fun probe(): String = isA<String>("hi").toString() + "|" + isA<String>(3).toString() + "|" + isA<Int>(3).toString()
            """,
        )
        println("=== isA : JVM ANSWER === " + JvmRef.probeIsA())
    }

    @Test
    fun probeCountOf() {
        run(
            "countOf",
            """
            inline fun <reified T> countOf(xs: List<Any>): Int = xs.count { it is T }

            fun probe(): String = countOf<String>(listOf(1, "a", "b")).toString()
            """,
        )
        println("=== countOf : JVM ANSWER === " + JvmRef.probeCountOf())
    }

    @Test
    fun probeFirstOfType() {
        run(
            "firstOfType",
            """
            inline fun <reified T> firstOfType(xs: List<Any>): T? = xs.firstOrNull { it is T } as T?

            fun probe(): String = firstOfType<String>(listOf(1, "a", "b")).toString()
            """,
        )
        println("=== firstOfType : JVM ANSWER === " + JvmRef.probeFirstOfType())
    }

    @Test
    fun probeUserClass() {
        run(
            "userClass",
            """
            open class Animal
            class Dog : Animal()
            class Cat : Animal()

            inline fun <reified T> isA(x: Any): Boolean = x is T

            fun probe(): String = isA<Dog>(Dog()).toString() + "|" + isA<Dog>(Cat()).toString()
            """,
        )
        println("=== userClass : JVM ANSWER === " + JvmRef.probeUserClass())
    }

    /** The SAME source, compiled by the real Kotlin compiler in this test JVM. */
    object JvmRef {
        inline fun <reified T> isA(x: Any): Boolean = x is T

        fun probeIsA(): String =
            isA<String>("hi").toString() + "|" + isA<String>(3).toString() + "|" + isA<Int>(3).toString()

        inline fun <reified T> countOf(xs: List<Any>): Int = xs.count { it is T }

        fun probeCountOf(): String = countOf<String>(listOf(1, "a", "b")).toString()

        inline fun <reified T> firstOfType(xs: List<Any>): T? = xs.firstOrNull { it is T } as T?

        fun probeFirstOfType(): String = firstOfType<String>(listOf(1, "a", "b")).toString()

        open class Animal

        class Dog : Animal()

        class Cat : Animal()

        fun probeUserClass(): String = isA<Dog>(Dog()).toString() + "|" + isA<Dog>(Cat()).toString()
    }
}
