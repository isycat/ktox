package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerNullSafetyTest {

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

    private fun transpileSource(source: String, rootNamespace: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, rootNamespace = rootNamespace, allSourceFiles = listOf(file))
    }

    @Test
    fun `null-safe chain with elvis on local val`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = aaa?.bbb?.replace("a", "b") ?: "nothing!"
            }
            """.trimIndent()
        )
        assertContains(lua, "local r")
        assertContains(lua, "do")
        assertContains(lua, "local __t0 = aaa")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.bbb or nil")
        assertContains(lua, """local __t2 = (__t1 ~= nil) and ktox_replace(__t1, "a", "b") or nil""")
        assertContains(lua, "if __t2 ~= nil then")
        assertContains(lua, "r = __t2")
        assertContains(lua, """r = "nothing!"""")
        assertContains(lua, "end")
    }

    @Test
    fun `null-safe chain without elvis on local val`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = a?.b?.c
            }
            """.trimIndent()
        )
        assertContains(lua, "local r")
        assertContains(lua, "do")
        assertContains(lua, "local __t0 = a")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.b or nil")
        assertContains(lua, "local __t2 = (__t1 ~= nil) and __t1.c or nil")
        assertContains(lua, "r = __t2")
        // No if/else: no elvis
        assertFalse(lua.contains("if __t2 ~= nil"), "no elvis should produce no if block")
    }

    @Test
    fun `null-safe chain with call and property access and elvis`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = a?.b()?.c ?: 0
            }
            """.trimIndent()
        )
        assertContains(lua, "local __t0 = a")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0:b() or nil")
        assertContains(lua, "local __t2 = (__t1 ~= nil) and __t1.c or nil")
        assertContains(lua, "if __t2 ~= nil then")
        assertContains(lua, "r = __t2")
        assertContains(lua, "r = 0")
    }

    @Test
    fun `null-safe chain with function call root`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = getThing()?.name?.replace("x", "y")
            }
            """.trimIndent()
        )
        assertContains(lua, "local __t0 = getThing()")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.name or nil")
        assertContains(lua, """local __t2 = (__t1 ~= nil) and ktox_replace(__t1, "x", "y") or nil""")
        assertContains(lua, "r = __t2")
    }

    @Test
    fun `null-safe chain with parenthesized root and elvis`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = (aaa + bbb)?.toString() ?: "?"
            }
            """.trimIndent()
        )
        assertContains(lua, "local __t0 = (aaa + bbb)")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0:toString() or nil")
        assertContains(lua, "if __t1 ~= nil then")
        assertContains(lua, "r = __t1")
        assertContains(lua, """r = "?"""")
    }

    @Test
    fun `null-safe chain in single-arg call statement`() {
        val lua = transpileSource(
            """
            fun test() {
                print(aaa?.bbb?.replace("a", "b") ?: "nothing!")
            }
            """.trimIndent()
        )
        assertContains(lua, "do")
        assertContains(lua, "local __t0 = aaa")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.bbb or nil")
        assertContains(lua, """local __t2 = (__t1 ~= nil) and ktox_replace(__t1, "a", "b") or nil""")
        assertContains(lua, "if __t2 ~= nil then")
        assertContains(lua, "print(__t2)")
        assertContains(lua, """print("nothing!")""")
    }
}
