package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

class OperatorOverloadTest {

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

    private fun String.normalizeLua(): String =
        this.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")

    @Test
    fun `inc and dec operator overloads`() {
        val lua = transpileSource("""
            class Counter(var value: Int) {
                operator fun inc(): Counter = Counter(value + 1)
                operator fun dec(): Counter = Counter(value - 1)
            }
            fun test() {
                var c = Counter(0)
                c++
                ++c
                c--
                --c
            }
        """.trimIndent()).normalizeLua()
        
        val expected = """
            local c = Counter:new(0)
            c = c:inc()
            c = c:inc()
            c = c:dec()
            c = c:dec()
        """.trimIndent().normalizeLua()

        assertTrue(lua.contains(expected), "Missing expected increment/decrement sequence:\n$lua")
    }

    @Test
    fun `unary plus and minus and not overloads`() {
        val lua = transpileSource("""
            class Point(val x: Int, val y: Int) {
                operator fun unaryPlus(): Point = this
                operator fun unaryMinus(): Point = Point(-x, -y)
                operator fun not(): Boolean = x == 0 && y == 0
            }
            fun test() {
                val p = Point(1, 1)
                val p1 = +p
                val p2 = -p
                val b = !p
            }
        """.trimIndent()).normalizeLua()
        
        val expected = """
            local p = Point:new(1, 1)
            local p1 = p:unaryPlus()
            local p2 = p:unaryMinus()
            local b = p:not()
        """.trimIndent().normalizeLua()

        assertTrue(lua.contains(expected), "Missing expected unary operator calls:\n$lua")
    }

    @Test
    fun `get and set operator overloads`() {
        val lua = transpileSource("""
            class MyMap {
                operator fun get(key: String): Int = 0
                operator fun set(key: String, value: Int) {}
            }
            fun test() {
                val m = MyMap()
                val v = m["key"]
                m["key"] = 10
            }
        """.trimIndent())
        
        val expected = """
        function test()
            local m = MyMap:new()
            local v = m:get("key")
            m:set("key", 10)
        end
        """.trimIndent()

        println(lua)

        assertTrue(lua.contains(expected), "Missing expected get/set operator calls:\n$lua")
    }

    @Test
    fun `invoke operator overload`() {
        val lua = transpileSource("""
            class Caller {
                operator fun invoke(msg: String) {}
            }
            fun test() {
                val c = Caller()
                c("hello")
            }
        """.trimIndent()).normalizeLua()
        
        val expected = """
            local c = Caller:new()
            c:invoke("hello")
        """.trimIndent().normalizeLua()

        assertTrue(lua.contains(expected), "Missing expected invoke operator call:\n$lua")
    }

    @Test
    fun `iterator operator overload`() {
        val lua = transpileSource("""
            class MyCollection {
                operator fun iterator(): Iterator<Int> = TODO()
            }
            fun test(c: MyCollection) {
                for (x in c) {}
            }
        """.trimIndent()).normalizeLua()
        
        val expected = """
            function test(c)
                for x in c:iterator() do
                end
            end
        """.trimIndent().normalizeLua()

        assertTrue(lua.contains(expected), "Missing expected custom iterator for-loop:\n$lua")
    }
    
    @Test
    fun `rangeTo and rangeUntil operator overloads`() {
        val lua = transpileSource("""
            class MyDate {
                operator fun rangeTo(other: MyDate): Any = TODO()
                operator fun rangeUntil(other: MyDate): Any = TODO()
            }
            fun test(d1: MyDate, d2: MyDate) {
                val r1 = d1..d2
                val r2 = d1..<d2
            }
        """.trimIndent()).normalizeLua()
        
        val expected = """
            function test(d1, d2)
                local r1 = d1:rangeTo(d2)
                local r2 = d1:rangeUntil(d2)
            end
        """.trimIndent().normalizeLua()

        assertTrue(lua.contains(expected), "Missing expected rangeTo/rangeUntil operator calls:\n$lua")
    }

    @Test
    fun `in and not-in operator overloads`() {
        val lua = transpileSource("""
            class Container {
                operator fun contains(x: Int): Boolean = true
            }
            fun test(c: Container, x: Int) {
                val b1 = x in c
                val b2 = x !in c
            }
        """.trimIndent()).normalizeLua()
        
        val expected = """
            function test(c, x)
                local b1 = c:contains(x)
                local b2 = not c:contains(x)
            end
        """.trimIndent().normalizeLua()

        assertTrue(lua.contains(expected), "Missing expected contains operator calls:\n$lua")
    }
    @Test
    fun `plusAssign operator overload`() {
        val lua = transpileSource("""
            class Counter(var value: Int) {
                operator fun plusAssign(other: Int) {
                    value += other
                }
            }
            fun test() {
                val c = Counter(0)
                c += 10
            }
        """.trimIndent()).normalizeLua()
        
        val expected = """
            local c = Counter:new(0)
            c:plusAssign(10)
        """.trimIndent().normalizeLua()

        assertTrue(lua.contains(expected), "Missing expected plusAssign call:\n$lua")
    }
}
