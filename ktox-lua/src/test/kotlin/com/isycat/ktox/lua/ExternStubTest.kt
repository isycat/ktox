package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #42: a top-level `external fun` in a TRANSPILED source (no @NativeName)
 * emitted an EMPTY stub — `function rawget(table, key) end` — a global that overrides the Lua
 * BUILTIN for the whole VM the moment the file loads (Valve's own class.lua uses rawget, so the
 * engine class system silently broke). Externs are bindings by definition: never emitted.
 */
class ExternStubTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-extern-stub-test").toFile()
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

    @Test
    fun `unannotated top-level external fun emits NO stub, call sites keep the name`() {
        val lua =
            transpileSource(
                """
                external fun rawget(table: Any, key: Any): Any?

                fun peek(t: Any, k: Any): Any? {
                    return rawget(t, k)
                }
                """,
            )
        assertFalse(
            lua.contains("function rawget"),
            "external fun must never emit a stub (it would clobber the builtin):\n$lua",
        )
        assertTrue(lua.contains("rawget(t, k)"), "call sites keep the extern name:\n$lua")
    }

    @Test
    fun `unannotated externalSource-bodied fun emits NO definition`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.externalSource

                fun engineOnly(): Int = externalSource()

                fun use(): Int {
                    return engineOnly()
                }
                """,
            )
        assertFalse(
            lua.contains("function engineOnly"),
            "externalSource() body is a binding, never a definition:\n$lua",
        )
        assertTrue(lua.contains("engineOnly()"), "call sites keep the name:\n$lua")
    }
}
