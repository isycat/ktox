package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A data-class ctor param carrying `@NativeName` is STORED under its native key, so the SYNTHESIZED
 * members (equals / toString / copy / componentN) must read that key too.
 *
 * They used the SOURCE name, which is nil on the instance: pocket2's wire events
 * (`@NativeName("PlayerID") val playerId`) constructed `self.PlayerID` but `copy()` restored from
 * `self.playerId`, silently dropping the player id; `componentN()` returned nil and `equals()`
 * compared nil to nil so the field could never differ.
 */
class DataClassNativeNameFieldTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-dc-nativename-test").toFile()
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
    fun `synthesized data-class members read the NativeName field, not the source name`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                data class SellRequest(
                    val id: String,
                    @NativeName("PlayerID")
                    val playerId: Int = -1,
                )
                """,
            )
        // The constructor stores under the native key.
        assertTrue(lua.contains("self.PlayerID = playerId"), "ctor must store the native key:\n$lua")
        // copy() must restore FROM the native key, or the field is dropped.
        assertTrue(
            lua.contains("if playerId == nil then playerId = self.PlayerID end"),
            "copy() must restore from the native key:\n$lua",
        )
        // componentN() must return the native key.
        assertTrue(lua.contains("return self.PlayerID"), "componentN must read the native key:\n$lua")
        // equals() must compare the native key.
        assertTrue(
            lua.contains("self.PlayerID == other.PlayerID"),
            "equals() must compare the native key:\n$lua",
        )
        // Nothing may read the source name off the instance.
        assertFalse(
            lua.contains("self.playerId"),
            "no synthesized member may read the SOURCE name (it is nil on the instance):\n$lua",
        )
    }

    @Test
    fun `an unannotated data class is unchanged`() {
        val lua =
            transpileSource(
                """
                data class Point(val x: Int, val y: Int)
                """,
            )
        assertTrue(lua.contains("self.x == other.x"), "plain fields keep their source name:\n$lua")
        assertTrue(lua.contains("if x == nil then x = self.x end"), "plain copy() unchanged:\n$lua")
    }
}
