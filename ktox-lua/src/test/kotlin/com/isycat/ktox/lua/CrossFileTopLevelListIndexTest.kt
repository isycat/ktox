package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Backlog #35: a BARE reference to a top-level `val list = listOf(…)` declared in ANOTHER file must
 * still get Lua's 0→1 list-index conversion (same-file locals and qualified `Obj.LIST[i]` already do).
 */
class CrossFileTopLevelListIndexTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-crossfile-index-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `indexing a cross-file top-level list gets the 0-to-1 conversion`() {
        val config =
            File(tempDir, "Config.kt").apply {
                writeText(
                    """
                    val ROSTER = listOf("a", "b", "c")
                    """.trimIndent(),
                )
            }
        val user =
            File(tempDir, "User.kt").apply {
                writeText(
                    """
                    fun pick(i: Int): String {
                        return ROSTER[i]
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(user, allSourceFiles = listOf(config, user))
        assertTrue(lua.contains("ROSTER[(i) + 1]"), "cross-file top-level list must be 1-indexed:\n$lua")
    }

    @Test
    fun `indexing a same-file top-level list gets the 0-to-1 conversion`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    val NAMES = listOf("x", "y")

                    fun pick(i: Int): String {
                        return NAMES[i]
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("NAMES[(i) + 1]"), "same-file top-level list must be 1-indexed:\n$lua")
    }
}
