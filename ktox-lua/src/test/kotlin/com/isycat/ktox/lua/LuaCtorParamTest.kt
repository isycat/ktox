package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LuaCtorParamTest {
    private fun transpile(src: String): String {
        val dir = Files.createTempDirectory("lua-ctor").toFile()
        val file = File(dir, "Test.kt").apply { writeText(src.trimIndent()) }
        return KotlinToLuaTranspiler().use { it.transpile(file, allSourceFiles = listOf(file)) }
    }

    @Test fun `bare access in class method`() {
        val lua = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(
    @get:NativeName("GetId") @set:NativeName("SetId") var id: String,
) {
    fun reset() { id = "default"; println(id) }
}
""")
        println("=== Lua bare in method ==="); println(lua); println("===")
    }

    @Test fun `qualified access on typed param`() {
        val lua = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
fun test(p: Panel) { p.id = "abc"; println(p.id) }
""")
        println("=== Lua qualified typed ==="); println(lua); println("===")
    }

    @Test fun `qualified access on inferred var`() {
        val lua = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
fun test() { val p = Panel("abc"); p.id = "xyz"; println(p.id) }
""")
        println("=== Lua qualified inferred ==="); println(lua); println("===")
    }

    @Test fun `constructor body`() {
        val lua = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
""")
        println("=== Lua constructor ==="); println(lua); println("===")
    }
}
