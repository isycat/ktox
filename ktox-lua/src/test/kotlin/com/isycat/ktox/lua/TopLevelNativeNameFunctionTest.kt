package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #38: a BODIED top-level `@NativeName` function must emit its definition
 * under the native name (and call sites must use it). Previously the definition was suppressed
 * entirely — a file of such functions emitted EMPTY — while call sites kept the Kotlin name,
 * yielding nil-global calls at runtime.
 */
class TopLevelNativeNameFunctionTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-toplevel-nativename-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun srcFile(
        name: String,
        content: String,
    ): File = File(tempDir, name).apply { writeText(content.trimIndent()) }

    @Test
    fun `bodied top-level NativeName function emits its definition under the native name`() {
        val lib =
            srcFile(
                "PocketUnit.kt",
                """
                package game.unit

                import com.isycat.ktox.annotations.NativeName

                @NativeName("MakePocketUnit")
                fun makePocketUnit(name: String): String {
                    return "unit_" + name
                }
                """,
            )
        val lua = transpiler.transpile(lib, allSourceFiles = listOf(lib))
        assertTrue(
            lua.contains("function MakePocketUnit("),
            "bodied @NativeName fun must emit a definition under the native name:\n$lua",
        )
    }

    @Test
    fun `cross-file call site of a bodied NativeName function uses the native name`() {
        val lib =
            srcFile(
                "PocketUnit.kt",
                """
                package game.unit

                import com.isycat.ktox.annotations.NativeName

                @NativeName("MakePocketUnit")
                fun makePocketUnit(name: String): String {
                    return "unit_" + name
                }
                """,
            )
        val user =
            srcFile(
                "User.kt",
                """
                package game.mode

                import game.unit.makePocketUnit

                fun spawn(): String {
                    return makePocketUnit("wolf")
                }
                """,
            )
        val lua = transpiler.transpile(user, allSourceFiles = listOf(lib, user))
        assertTrue(
            lua.contains("MakePocketUnit(\"wolf\")"),
            "call site must use the native name:\n$lua",
        )
    }
}
