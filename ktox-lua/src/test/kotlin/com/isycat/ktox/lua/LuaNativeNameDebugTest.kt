package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LuaNativeNameDebugTest {
    @Test
    fun `NativeName on constructor param in also lambda`() {
        val dir = Files.createTempDirectory("lua-nn-debug").toFile()
        val file = File(dir, "Test.kt").apply { writeText("""
import com.isycat.ktox.annotations.NativeName

class Cat(
    @get:NativeName("GetCatName")
    @set:NativeName("SetCatName")
    var name: String,
)

fun test() {
    val tc = Cat("teacup").also {
        it.name = "teacup"
        println(it.name)
    }
}
""".trimIndent()) }
        val lua = KotlinToLuaTranspiler().use { it.transpile(file, allSourceFiles = listOf(file)) }
        println("=== LUA OUTPUT ===")
        println(lua)
        println("=== END ===")
    }
}
