package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * pocket2 KTOX-ISSUES #249: an enum entry that leaves a constructor parameter to its DEFAULT still has
 * that value, but the value-keyed sidecar was built only from the arguments entries passed explicitly —
 * so the whole sidecar was missing when no entry restated the parameter, and every read of it answered
 * nil. Silent on both targets: a defaulted `Boolean` read as nil-ish, a defaulted `Int` arrived in
 * arithmetic.
 */
class EnumDefaultedPropertyTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-enum-defaulted-test").toFile()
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
    fun `a defaulted constructor property lands in the sidecar for every entry`() {
        val lua =
            transpileSource(
                """
                enum class Layer(
                    val wire: String,
                    val turns: Int = 5,
                    val implemented: Boolean = true,
                ) {
                    SKY("sky"),
                    FLOOR("floor"),
                    ROOM("room", 3),
                    ;
                }
                """,
            )
        assertContains(lua, "Layer.__ktox_prop_turns = { [Layer.SKY] = 5, [Layer.FLOOR] = 5, [Layer.ROOM] = 3 }")
        assertContains(
            lua,
            "Layer.__ktox_prop_implemented = { [Layer.SKY] = true, [Layer.FLOOR] = true, [Layer.ROOM] = true }",
        )
    }

    @Test
    fun `a named argument at an entry binds by parameter, not by position`() {
        val lua =
            transpileSource(
                """
                enum class Room(
                    val wire: String,
                    val turns: Int = 5,
                    val implemented: Boolean = true,
                ) {
                    TRICK("trick", implemented = false),
                    MAGIC("magic", turns = 8),
                    ;
                }
                """,
            )
        assertContains(lua, "Room.__ktox_prop_turns = { [Room.TRICK] = 5, [Room.MAGIC] = 8 }")
        assertContains(lua, "Room.__ktox_prop_implemented = { [Room.TRICK] = false, [Room.MAGIC] = true }")
    }
}
