package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests that @get:NativeName / @set:NativeName on primary constructor parameters are
 * applied correctly in all Lua access patterns:
 *  1. constructor body initialization
 *  2. bare access inside a class method (self:X)
 *  3. qualified access via a typed parameter
 *  4. qualified access via a locally-inferred variable
 *  5. ---@field annotation is omitted for function-call properties
 */
class LuaCtorParamTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("nn-ctor-lua").toFile()
    }

    @After fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(src: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(src.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `constructor body uses NativeName setter call not field assign`() {
        val lua = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
        """)
        assertContains(lua, "self:SetId(id)")
        assertFalse(lua.contains("self.id = id"), "Must not emit plain field assignment")
    }

    @Test
    fun `no backing ---@field annotation emitted for function-call property`() {
        val lua = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
        """)
        assertFalse(lua.contains("---@field id"), "Must not emit ---@field for native-accessor property")
    }

    @Test
    fun `bare access in class method uses NativeName getter and setter`() {
        val lua = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String) {
                fun reset() { id = "default"; println(id) }
            }
        """)
        assertContains(lua, "self:SetId(\"default\")")
        assertContains(lua, "self:GetId()")
    }

    @Test
    fun `qualified access on typed function parameter uses NativeName`() {
        val lua = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
            fun test(p: Panel) { p.id = "abc"; println(p.id) }
        """)
        assertContains(lua, "p:SetId(\"abc\")")
        assertContains(lua, "p:GetId()")
    }

    @Test
    fun `qualified access on inferred local variable uses NativeName`() {
        val lua = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
            fun test() { val p = Panel("abc"); p.id = "xyz"; println(p.id) }
        """)
        assertContains(lua, "p:SetId(\"xyz\")")
        assertContains(lua, "p:GetId()")
    }
}
