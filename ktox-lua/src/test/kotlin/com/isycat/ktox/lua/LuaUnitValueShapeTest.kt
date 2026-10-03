package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Where lua makes Kotlin's Unit object (core's UNIT_VALUE / UNIT_OBJECT): only where a program READS a Unit. A Unit
 * nobody reads - a statement, a `?.let` or a `forEach` whose value is dropped, a branch of an `if` that is a statement -
 * stays the plain call it was, so no consumer pays for a value it never takes. The conformance corpus (unitvalues/)
 * says the values answer right; this says they are made only where they are read.
 */
class LuaUnitValueShapeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-unit-value").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `a Unit nobody reads makes no Unit object`() {
        val lua =
            transpile(
                """
                var log = ""
                fun note(s: String) { log += s }
                fun probe(): String {
                    val maybe: String? = "a"
                    maybe?.let { note(it) }
                    listOf("b").forEach { note(it) }
                    if (log.isNotEmpty()) note("d") else Unit
                    run { note("e") }
                    return log
                }
                """,
            )
        assertFalse("ktox_unit" in lua || "ktox_Unit" in lua, "no Unit is read here:\n$lua")
    }

    @Test
    fun `a Unit a lambda answers is made only where the lambda's call is read`() {
        // The frontend calls a lambda's last expression used whatever the lambda's call is; the inner `?.let` here is a
        // branch of a lambda whose call is a statement, so nothing reads it. An expression body typed `Unit?` does.
        val unread =
            transpile(
                """
                fun note() {}
                fun go(x: String?, y: String?, m: Int) {
                    x?.let {
                        when (m) {
                            1 -> y?.let { note() }
                            else -> note()
                        }
                    }
                    listOf(1).find { it > 0 }?.let { note() }
                }
                """,
            )
        assertFalse("ktox_unit" in unread, "no Unit is read here:\n$unread")
        val read = transpile("fun note() {}\nfun answer(x: String?) = x?.let { note() }")
        assertTrue("ktox_unit(note())" in read, "the Unit `answer` returns is made:\n$read")
    }

    @Test
    fun `a Unit read as a value is the Unit object`() {
        val lua =
            transpile(
                """
                fun note() {}
                fun probe(): String {
                    val u = note()
                    return "" + u + Unit
                }
                """,
            )
        assertTrue("ktox_unit(note())" in lua, "the read Unit is made:\n$lua")
        assertTrue("ktox_Unit" in lua, "the Unit object read as a value:\n$lua")
    }
}
