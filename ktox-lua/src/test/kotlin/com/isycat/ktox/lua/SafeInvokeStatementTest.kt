package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * STATEMENT-position safe invocation of function VALUES. The core classifies `x.invoke()` on a
 * function-typed receiver ([KtoxLoweringPass.FUNCTION_VALUE_INVOKE], #153/#158) and function-typed
 * PROPERTY calls ([KtoxLoweringPass.FUNCTION_PROPERTY_CALL], #11), and the expression paths render
 * them as direct/dot calls — but the statement path's `if recv ~= nil then … end` guard rendered the
 * colon form unconditionally: `self.onSwitchRequested:invoke()` indexed the function value and
 * crashed every live switching move (Volt Switch, U-turn) in pocket2's battles.
 */
class SafeInvokeStatementTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-safe-invoke-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `statement-position safe invoke on a nullable function property calls the value directly`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Manager {
                        var onSwitchRequested: (() -> Unit)? = null

                        fun requestSwitch() {
                            onSwitchRequested?.invoke()
                        }
                    }

                    fun poke(f: (() -> Unit)?) {
                        f?.invoke()
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            lua.contains("if self.onSwitchRequested ~= nil then self.onSwitchRequested() end"),
            "member function-property safe invoke:\n$lua",
        )
        assertTrue(lua.contains("if f ~= nil then f() end"), "parameter safe invoke:\n$lua")
        assertFalse(lua.contains(":invoke("), "the colon form indexes the function value:\n$lua")
    }
}
