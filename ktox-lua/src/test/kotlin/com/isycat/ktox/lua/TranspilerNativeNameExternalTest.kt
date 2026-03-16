package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerNativeNameExternalTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-test").toFile()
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
    fun `NativeName on top-level external function uses native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            @NativeName("Msg")
            external fun msg(message: String)
            """.trimIndent()
        )
        // External functions in Lua are typically just stubs or assumed to be available
        // If they are transpiled as functions, they should use the NativeName.
        // If they are only used as calls, the calls should use NativeName.
        // But the issue mentions "uses output msg(..) instead of Msg(...)"
        
        // Let's see what it currently outputs
        println("[DEBUG_LOG] Lua output:\n$lua")
        
        // If it's a declaration:
        // function Msg(message) end
        
        assertContains(lua, "Msg")
        assertFalse(lua.contains("msg("), "Should not contain 'msg(', but found it in:\n$lua")
    }
    
    @Test
    fun `NativeName on call to top-level external function uses native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            @NativeName("Msg")
            external fun msg(message: String)
            
            fun test() {
                msg("hello")
            }
            """.trimIndent()
        )
        println("[DEBUG_LOG] Lua output for call:\n$lua")
        assertContains(lua, "Msg(\"hello\")")
        assertFalse(lua.contains("msg(\"hello\")"), "Should use 'Msg' instead of 'msg'")
    }
}
