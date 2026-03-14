package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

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

    // -------------------------------------------------------------------------
    // Require emission
    // -------------------------------------------------------------------------

    @Test
    fun `kotlin uuid import emits ktox_uuid require`() {
        val lua = transpileSource(
            """
            import kotlin.uuid.Uuid
            fun test(): String = Uuid.random().toString()
            """.trimIndent()
        )
        assertContains(lua, """ktox_require("ktox_uuid")""")
    }

    @Test
    fun `file without uuid import does not emit ktox_uuid require`() {
        val lua = transpileSource(
            """
            fun test(): String = "no uuid"
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_uuid"), "ktox_uuid should not appear without kotlin.uuid import")
    }

    // -------------------------------------------------------------------------
    // Method routing
    // -------------------------------------------------------------------------

    @Test
    fun `Uuid random routes to ktox_uuid dot random`() {
        val lua = transpileSource(
            """
            import kotlin.uuid.Uuid
            fun test(): String = Uuid.random().toString()
            """.trimIndent()
        )
        assertContains(lua, "ktox_uuid.random()")
    }

    @Test
    fun `Uuid parse routes to ktox_uuid dot parse`() {
        val lua = transpileSource(
            """
            import kotlin.uuid.Uuid
            fun test(s: String): String = Uuid.parse(s).toString()
            """.trimIndent()
        )
        assertContains(lua, "ktox_uuid.parse(s)")
    }

    @Test
    fun `Uuid does not emit colon call`() {
        val lua = transpileSource(
            """
            import kotlin.uuid.Uuid
            fun test(): String = Uuid.random().toString()
            """.trimIndent()
        )
        assertFalse(lua.contains("Uuid:random"), "Uuid should use dot syntax, not colon syntax")
    }
}
