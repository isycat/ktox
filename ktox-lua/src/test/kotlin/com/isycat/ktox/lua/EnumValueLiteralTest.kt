package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `.value` on a bare-global enum entry means the NUMBER: the entry's native-name global is only
 * equal to it in VMs that define the global, so the literal is the only always-correct emission.
 * A bare entry reference (no `.value`) keeps the global.
 */
class EnumValueLiteralTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-enum-value").toFile()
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
    fun `dot-value on an enum entry emits the numeric literal`() {
        val lua =
            transpileSource(
                """
                package t

                import com.isycat.ktox.lua.fixtures.WireStatus

                fun f(): Int = WireStatus.LIVE.value
                """,
            )
        assertTrue(lua.contains("return 7"), "the literal is the only VM-independent emission:\n$lua")
        assertFalse(lua.contains("WIRE_STATUS_LIVE"), "no global reference for a .value read:\n$lua")
    }

    @Test
    fun `a replace-references entry emits its literal even as a bare reference`() {
        val lua =
            transpileSource(
                """
                package t

                import com.isycat.ktox.lua.fixtures.WireMode

                fun f(mode: WireMode): Boolean = mode == WireMode.BURST
                """,
            )
        assertTrue(lua.contains("== 3"), "the entry declared its literal:\n$lua")
        // The name may appear in LuaLS type comments; no CODE reference may.
        assertFalse(lua.contains("WireMode.BURST"), "no enum table reference:\n$lua")
    }

    @Test
    fun `a bare enum entry reference keeps its native global`() {
        val lua =
            transpileSource(
                """
                package t

                import com.isycat.ktox.lua.fixtures.WireStatus

                fun f(): WireStatus = WireStatus.LIVE
                """,
            )
        assertTrue(lua.contains("WIRE_STATUS_LIVE"), "bare entry references keep the global:\n$lua")
    }
}
