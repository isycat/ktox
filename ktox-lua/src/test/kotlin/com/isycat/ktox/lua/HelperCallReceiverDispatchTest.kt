package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A ktox HELPER CALL's result is an ordinary value and must dispatch with a COLON.
 *
 * The stdlib-module heuristic used a bare `ktox_` prefix to pick dot dispatch (for real modules like
 * `ktox_random` / `ktox_time.Duration`). A lowered helper call shares that prefix, so
 * `players.first().team` emitted `ktox_first(players).GetTeam()` — dot never passes self, and the
 * engine aborted the round with "GetTeam called with 0 arguments - expected 1".
 */
class HelperCallReceiverDispatchTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-helper-recv-test").toFile()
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
    fun `accessor on a helper-call result dispatches with a colon`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                class Player {
                    @get:NativeName("GetTeam")
                    val team: Int get() = 0
                }

                fun winner(players: List<Player>): Int = players.first().team
                """,
            )
        assertTrue(
            lua.contains("ktox_first(players):GetTeam()"),
            "helper-call result must dispatch with a colon so self is passed:\n$lua",
        )
        assertFalse(
            lua.contains("ktox_first(players).GetTeam()"),
            "dot dispatch on a helper-call result drops self:\n$lua",
        )
    }

    @Test
    fun `a real stdlib module receiver still dispatches with a dot`() {
        val lua =
            transpileSource(
                """
                fun roll(): Int = kotlin.random.Random.nextInt(1, 7)
                """,
            )
        // The module form keeps dot dispatch — the paren guard must not regress it.
        assertFalse(
            lua.contains("ktox_random:"),
            "a stdlib module receiver must keep dot dispatch:\n$lua",
        )
    }
}
