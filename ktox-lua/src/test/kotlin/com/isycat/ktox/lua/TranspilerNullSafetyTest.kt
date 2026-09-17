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
            class Holder(val bbb: String?)
            val aaa: Holder? = null

            fun test() {
                val r = aaa?.bbb?.replace("a", "b") ?: "nothing!"
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local r
                do
                    local __t0 = aaa
                    local __t1 = (__t0 ~= nil) and __t0.bbb or nil
                    local __t2 = (__t1 ~= nil) and ktox_replace(__t1, "a", "b") or nil
                    if __t2 ~= nil then
                        r = __t2
                    else
                        r = "nothing!"
                    end
                end
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `null-safe chain without elvis on local val`() {
        val lua = transpileSource(
            """
            class Inner(val c: Int)
            class Outer(val b: Inner?)
            val a: Outer? = null

            fun test() {
                val r = a?.b?.c
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local r
                do
                    local __t0 = a
                    local __t1 = (__t0 ~= nil) and __t0.b or nil
                    local __t2 = (__t1 ~= nil) and __t1.c or nil
                    r = __t2
                end
            end
            """.trimIndent(),
        )
        // No if/else: no elvis
        assertFalse(lua.contains("if __t2 ~= nil"), "no elvis should produce no if block")
    }

    @Test
    fun `null-safe chain with call and property access and elvis`() {
        val lua = transpileSource(
            """
            class Inner(val c: Int)
            class Outer {
                fun b(): Inner? = null
            }
            val a: Outer? = null

            fun test() {
                val r = a?.b()?.c ?: 0
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local r
                do
                    local __t0 = a
                    local __t1 = (__t0 ~= nil) and __t0:b() or nil
                    local __t2 = (__t1 ~= nil) and __t1.c or nil
                    if __t2 ~= nil then
                        r = __t2
                    else
                        r = 0
                    end
                end
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `null-safe chain with function call root`() {
        val lua = transpileSource(
            """
            class Thing(val name: String?)
            fun getThing(): Thing? = null

            fun test() {
                val r = getThing()?.name?.replace("x", "y")
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local r
                do
                    local __t0 = getThing()
                    local __t1 = (__t0 ~= nil) and __t0.name or nil
                    local __t2 = (__t1 ~= nil) and ktox_replace(__t1, "x", "y") or nil
                    r = __t2
                end
            end
            """.trimIndent(),
        )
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
        // Kotlin's toString, not Lua's: `tostring` prints a table as its address.
        assertContains(
            lua,
            """
            function test()
                local r
                do
                    local __t0 = (aaa + bbb)
                    local __t1 = (__t0 ~= nil) and ktox_tostring(__t0) or nil
                    if __t1 ~= nil then
                        r = __t1
                    else
                        r = "?"
                    end
                end
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `null-safe chain in single-arg call statement`() {
        val lua = transpileSource(
            """
            class Holder(val bbb: String?)
            val aaa: Holder? = null

            fun test() {
                print(aaa?.bbb?.replace("a", "b") ?: "nothing!")
            }
            """.trimIndent()
        )
        // An IIFE, not a bare `do` block: the identical shape appears where the call's VALUE is
        // wanted, and emitting statements there answered nothing at all — a `when` branch of this
        // shape resolved to nil (#201). As a STATEMENT the wrapper is still just a call, and the
        // value it hands back is simply unused. The `do … end` wrap severs lua's call
        // juxtaposition with whatever precedes it, legal in every position where a leading `;`
        // is a 5.1 parse error at block starts (KTOX-ISSUES #279).
        assertContains(
            lua,
            """
            function test()
                do (function()
                    do
                        local __t0 = aaa
                        local __t1 = (__t0 ~= nil) and __t0.bbb or nil
                        local __t2 = (__t1 ~= nil) and ktox_replace(__t1, "a", "b") or nil
                        if __t2 ~= nil then
                            return print(__t2)
                        else
                            return print("nothing!")
                        end
                    end
                end)() end
            end
            """.trimIndent(),
        )
    }
}
