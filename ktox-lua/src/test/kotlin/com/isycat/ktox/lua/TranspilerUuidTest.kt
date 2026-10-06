package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * A program's `kotlin.uuid.Uuid` is the runtime library's (ktox-runtime's KtoxUuid.kt), however the program names it:
 * imported, imported with the rest of its package, or written qualified. The lua requires the library's module, and
 * nothing of the hand-written `ktox_uuid` it replaced. What each answers is the conformance corpus's (uuids/).
 */
class TranspilerUuidTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-uuid-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `an imported Uuid is the runtime library's`() {
        val lua =
            transpileSource(
                """
                import kotlin.uuid.Uuid

                fun test(): String = Uuid.random().toString()
                """.trimIndent(),
            )
        assertContains(lua, """ktox_require("$MODULE")""")
        assertFalse(lua.contains("ktox_uuid"), lua)
    }

    @Test
    fun `a Uuid the package's star import brings is the runtime library's`() {
        val lua =
            transpileSource(
                """
                @file:OptIn(ExperimentalUuidApi::class)

                import kotlin.uuid.*

                fun test(): String = Uuid.NIL.toString()
                """.trimIndent(),
            )
        assertContains(lua, """ktox_require("$MODULE")""")
        assertFalse(lua.contains("ktox_uuid"), lua)
    }

    @Test
    fun `a qualified Uuid is the runtime library's`() {
        val lua =
            transpileSource(
                """
                fun test(s: String): String = kotlin.uuid.Uuid.parse(s).toString()
                """.trimIndent(),
            )
        assertContains(lua, """ktox_require("$MODULE")""")
        assertFalse(lua.contains("ktox_uuid"), lua)
    }

    @Test
    fun `a file that names no Uuid requires none`() {
        val lua = transpileSource("fun test(): String = \"no uuid\"")
        assertFalse(lua.contains(MODULE), lua)
    }

    private companion object {
        const val MODULE = "com/isycat/ktox/runtime/KtoxUuid"
    }
}
