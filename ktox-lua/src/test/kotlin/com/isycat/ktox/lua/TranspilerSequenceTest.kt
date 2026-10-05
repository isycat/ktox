package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * How a program's sequences reach lua: through the runtime library ([KotlinToLuaTranspiler.runtimeLibraryModules]),
 * Kotlin's sequences written once in Kotlin and transpiled with lua. A program writes `kotlin.sequences` as it always
 * did; the frontend binds each call to the runtime's function of the same signature, and the file requires the module
 * that defines it. What each function answers is the conformance corpus's (sequencefunctions/, sequenceterminals/,
 * ...); this pins the shape: the module required, the functions called by their emitted names, and the result loaded
 * and run under LuaJ beside the library.
 *
 * This replaced the hand-written lua sequence library (ktox_sequence.lua): nil ended a sequence there, a set element
 * compared by identity, and every function was a second copy of Kotlin's.
 */
class TranspilerSequenceTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-seq-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    private fun run(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        LuaTestRuntime.installRequire(globals)
        globals.load(lua, "Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a file using sequences requires the runtime library and calls its functions`() {
        val lua =
            transpileSource(
                """
                fun probe(): String {
                    val chain = listOf(3, 1, 2).asSequence().filter { it > 1 }.map { it * 10 }.toList()
                    val made = sequenceOf(1, null, 2).toList()
                    val generated = generateSequence(1) { if (it < 4) it + 1 else null }.toList()
                    return "${'$'}chain ${'$'}made ${'$'}generated"
                }
                """,
            )
        assertContains(lua, "ktox_require(\"com/isycat/ktox/runtime/KtoxSequences\")")
        assertContains(lua, "Iterable_asSequence(")
        assertContains(lua, "Sequence_filter(")
        assertContains(lua, "Sequence_map(")
        assertContains(lua, "ktox_sequenceOf(")
        assertContains(lua, "ktox_generateSequence_T_Fn1(")
        assertFalse(lua.contains("ktox_sequence\""), "the hand-written library is no more:\n$lua")
        assertEquals("[30, 20] [1, null, 2] [1, 2, 3, 4]", run(lua), lua)
    }

    @Test
    fun `a file without sequences requires no runtime library`() {
        val lua =
            transpileSource(
                """
                fun probe(): String = listOf(1, 2).map { it + 1 }.toString()
                """,
            )
        assertFalse(lua.contains("com/isycat/ktox/runtime"), "nothing of the runtime library is reached:\n$lua")
        assertEquals("[2, 3]", run(lua), lua)
    }

    @Test
    fun `a program's own Sequence class is walked by the runtime library's functions`() {
        val lua =
            transpileSource(
                """
                class Countdown(private val from: Int) : Sequence<Int> {
                    override fun iterator(): Iterator<Int> =
                        object : Iterator<Int> {
                            var next = from
                            override fun hasNext(): Boolean = next > 0
                            override fun next(): Int = next--
                        }
                }

                fun probe(): String = Countdown(3).map { it * 2 }.joinToString(",") + " " + (Countdown(2) is Sequence<*>)
                """,
            )
        assertEquals("6,4,2 true", run(lua), lua)
    }

    @Test
    fun `the runtime's Iterable is required only by a file that calls it`() {
        // `Iterable { }` is the runtime library's, imported by name into a file that calls it; a file naming the
        // built-in interface - a type, a comment - requires nothing of the library.
        val typed =
            transpileSource(
                """
                // an Iterable of names
                fun count(names: Iterable<String>): Int = names.count()
                """,
            )
        assertFalse(typed.contains("KtoxIterables"), "a type is the built-in's:\n$typed")
        val called =
            transpileSource(
                """
                fun probe(): String = Iterable { listOf(1, 2).iterator() }.joinToString()
                """,
            )
        assertContains(called, "ktox_require(\"com/isycat/ktox/runtime/KtoxIterables\")")
        assertEquals("1, 2", run(called), called)
    }
}
