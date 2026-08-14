package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

// ---- JVM REFERENCE: these are REAL Kotlin, compiled by gradle. If they do not compile, the
// claim's source is not valid Kotlin and there is no finding.
var jvmEvals = 0

fun jvmCompute(): String? {
    jvmEvals += 1
    return null
}

val jvmSeed: String? by lazy { jvmCompute() }

class JvmH {
    val v: String? by lazy {
        jvmEvals += 1
        null
    }
}

object JvmRegistry {
    val entry: String? by lazy {
        jvmEvals += 1
        null
    }
}

val jvmMultiName: String by lazy {
    jvmEvals += 1
    "V"
}

val jvmMultiFlag: Boolean by lazy {
    jvmEvals += 1
    true
}

class ZzLazyNullProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-lazynull").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `jvm reference answers`() {
        jvmEvals = 0
        val a = jvmSeed ?: "N"
        val b = jvmSeed ?: "N"
        println("JVM toplevel: " + a + "/" + b + "/" + jvmEvals)

        jvmEvals = 0
        val h = JvmH()
        println("JVM member: " + (h.v ?: "N") + "/" + (h.v ?: "N") + "/" + jvmEvals)

        jvmEvals = 0
        println("JVM object: " + (JvmRegistry.entry ?: "N") + "/" + (JvmRegistry.entry ?: "N") + "/" + jvmEvals)

        jvmEvals = 0
        println("JVM multi-string: " + jvmMultiName + "/" + jvmMultiName + "/" + jvmEvals)

        jvmEvals = 0
        val f1 = if (jvmMultiFlag) "T" else "F"
        val f2 = if (jvmMultiFlag) "T" else "F"
        println("JVM multi-bool: " + f1 + "/" + f2 + "/" + jvmEvals)
    }

    @Test
    fun `top level lazy of null`() {
        val lua =
            transpile(
                """
                var evals = 0

                fun compute(): String? {
                    evals += 1
                    return null
                }

                val seed: String? by lazy { compute() }

                fun probe(): String {
                    val a = seed ?: "N"
                    val b = seed ?: "N"
                    return a + "/" + b + "/" + evals
                }
                """,
            )
        println("=== LUA TOPLEVEL ===")
        println(lua)
        println("--- answered: " + probe(lua))
    }

    @Test
    fun `member lazy of null`() {
        val lua =
            transpile(
                """
                var evals = 0

                class H {
                    val v: String? by lazy {
                        evals += 1
                        null
                    }
                }

                fun probe(): String {
                    val h = H()
                    val a = h.v ?: "N"
                    val b = h.v ?: "N"
                    return a + "/" + b + "/" + evals
                }
                """,
            )
        println("=== LUA MEMBER ===")
        println(lua)
        println("--- answered: " + probe(lua))
    }

    @Test
    fun `object lazy of null`() {
        val lua =
            transpile(
                """
                var evals = 0

                object Registry {
                    val entry: String? by lazy {
                        evals += 1
                        null
                    }
                }

                fun probe(): String {
                    val a = Registry.entry ?: "N"
                    val b = Registry.entry ?: "N"
                    return a + "/" + b + "/" + evals
                }
                """,
            )
        println("=== LUA OBJECT ===")
        println(lua)
        println("--- answered: " + probe(lua))
    }

    @Test
    fun `control - lazy of false is fine`() {
        val lua =
            transpile(
                """
                var evals = 0

                val flag: Boolean by lazy {
                    evals += 1
                    false
                }

                fun probe(): String {
                    val a = if (flag) "T" else "F"
                    val b = if (flag) "T" else "F"
                    return a + "/" + b + "/" + evals
                }
                """,
            )
        println("=== LUA FALSE CONTROL ===")
        println(lua)
        println("--- answered: " + probe(lua))
    }
}
