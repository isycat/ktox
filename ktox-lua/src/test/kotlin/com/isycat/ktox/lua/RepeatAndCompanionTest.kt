package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Two emission bugs the item showcase surfaced (both load-time failures in the deployed lua):
 * - Kotlin's top-level `repeat(n) { … }` emitted a bare `repeat(` call — a Lua KEYWORD → syntax
 *   error. It routes through the `ktox_repeat_n` runtime helper now.
 * - A companion-object const referenced bare inside a method emitted an unqualified global read
 *   (nil at runtime) — companion members live on the class table (`ClassName.member`).
 */
class RepeatAndCompanionTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-repeat-companion").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `top-level repeat routes through the runtime helper`() {
        val lua =
            transpile(
                """
                fun volley() {
                    repeat(3) {
                        println(it)
                    }
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("ktox_repeat_n(3, function"), "repeat must use the helper:\n$lua")
        assertFalse(Regex("""(?<!ktox_)repeat\(""").containsMatchIn(lua), "bare `repeat(` is a Lua keyword:\n$lua")
        // The emitted call must LOAD (the whole point of the fix).
        assertTrue(LuaOutputChecker.checkFile(File(tempDir, "probe.lua").apply { writeText(lua) }) == null, "emitted lua must compile:\n$lua")
    }

    @Test
    fun `companion consts qualify with the class name inside methods`() {
        val lua =
            transpile(
                """
                class Launcher {
                    fun fire(): String = SOUND

                    companion object {
                        const val SOUND = "boom"
                    }
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("return Launcher.SOUND"), "companion member must qualify with the CLASS:\n$lua")
        assertFalse(lua.contains("return SOUND"), "bare companion read is nil at runtime:\n$lua")
    }
}
