package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerInfixAndExtensionTest {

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
        return transpiler.transpile(file)
    }

    // -------------------------------------------------------------------------
    // Infix bitwise operators
    // -------------------------------------------------------------------------

    @Test
    fun `infix xor maps to Lua bitwise XOR`() {
        val lua = transpileSource(
            """
            fun test(a: Int, b: Int): Int = a xor b
            """.trimIndent()
        )
        assertContains(lua, "a ~ b")
        assertFalse(lua.contains("a xor b"), "infix xor must not appear in Lua output")
    }

    @Test
    fun `infix and maps to Lua bitwise AND`() {
        val lua = transpileSource(
            """
            fun test(a: Int, b: Int): Int = a and b
            """.trimIndent()
        )
        assertContains(lua, "a & b")
        assertFalse(lua.contains("a and b"), "infix and (bitwise) must not appear verbatim")
    }

    @Test
    fun `infix or maps to Lua bitwise OR`() {
        val lua = transpileSource(
            """
            fun test(a: Int, b: Int): Int = a or b
            """.trimIndent()
        )
        assertContains(lua, "a | b")
        assertFalse(lua.contains("a or b"), "infix or (bitwise) must not appear verbatim")
    }

    @Test
    fun `infix shl maps to Lua left shift`() {
        val lua = transpileSource(
            """
            fun test(a: Int, n: Int): Int = a shl n
            """.trimIndent()
        )
        assertContains(lua, "a << n")
        assertFalse(lua.contains("shl("), "shl must be a Lua operator not a function call")
    }

    @Test
    fun `infix shr maps to Lua right shift`() {
        val lua = transpileSource(
            """
            fun test(a: Int, n: Int): Int = a shr n
            """.trimIndent()
        )
        assertContains(lua, "a >> n")
        assertFalse(lua.contains("shr("), "shr must be a Lua operator not a function call")
    }

    @Test
    fun `infix ushr maps to Lua right shift`() {
        val lua = transpileSource(
            """
            fun test(a: Int, n: Int): Int = a ushr n
            """.trimIndent()
        )
        assertContains(lua, "a >> n")
    }

    // -------------------------------------------------------------------------
    // Infix zip
    // -------------------------------------------------------------------------

    @Test
    fun `infix zip maps to ktox_zip`() {
        val lua = transpileSource(
            """
            fun test(a: List<Int>, b: List<Int>) = a zip b
            """.trimIndent()
        )
        assertContains(lua, "ktox_zip(a, b)")
        assertFalse(lua.contains("a zip b"), "infix zip must not appear verbatim")
    }

    // -------------------------------------------------------------------------
    // Infix / method matches
    // -------------------------------------------------------------------------

    @Test
    fun `infix matches emits ktox_matches`() {
        val lua = transpileSource(
            """
            fun test(s: String, pattern: String): Boolean = s matches pattern
            """.trimIndent()
        )
        assertContains(lua, "ktox_matches(s, pattern)")
        assertFalse(lua.contains("s matches"), "infix matches must not appear verbatim")
    }

    @Test
    fun `dot matches emits ktox_matches`() {
        val lua = transpileSource(
            """
            fun test(s: String): Boolean = s.matches("hello".toRegex())
            """.trimIndent()
        )
        assertContains(lua, "ktox_matches(s,")
        assertFalse(lua.contains("s:matches"), "s:matches must not appear in Lua output")
    }

    @Test
    fun `file using infix matches emits ktox-lib require`() {
        val lua = transpileSource(
            """
            fun test(s: String, p: String) = s matches p
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    @Test
    fun `file using dot matches emits ktox-lib require`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.matches(".*")
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    // -------------------------------------------------------------------------
    // Custom infix functions
    // -------------------------------------------------------------------------

    @Test
    fun `custom infix function emits funcName(left, right)`() {
        val lua = transpileSource(
            """
            infix fun Int.myOp(other: Int): Int = this + other
            fun test(a: Int, b: Int): Int = a myOp b
            """.trimIndent()
        )
        assertContains(lua, "myOp(a, b)")
        assertFalse(lua.contains("a myOp b"), "custom infix must not appear verbatim")
    }

    // -------------------------------------------------------------------------
    // "to" as a method call
    // -------------------------------------------------------------------------

    @Test
    fun `to as method call emits Lua pair table`() {
        val lua = transpileSource(
            """
            fun test(a: Int, b: Int) = a.to(b)
            """.trimIndent()
        )
        assertContains(lua, "{a, b}")
        assertFalse(lua.contains("a:to("), "a:to(b) must not appear in Lua output")
    }

    // -------------------------------------------------------------------------
    // with(x) { ... } scope function
    // -------------------------------------------------------------------------

    @Test
    fun `with emits Lua anonymous function call`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                with(x) {
                    println("hello")
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "(function(self)")
        assertContains(lua, "end)(x)")
        assertFalse(lua.contains("with("), "with(...) must not appear in Lua output")
    }

    @Test
    fun `with returns value of last expression`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int = with(x) { this + 1 }
            """.trimIndent()
        )
        assertContains(lua, "(function(self)")
        assertContains(lua, "end)(x)")
    }

    // -------------------------------------------------------------------------
    // Extension functions
    // -------------------------------------------------------------------------

    @Test
    fun `extension function definition includes self parameter`() {
        val lua = transpileSource(
            """
            fun String.myExtension(): String = this + "!"
            """.trimIndent()
        )
        assertContains(lua, "function myExtension(self)")
        assertFalse(lua.contains("function myExtension()"), "extension function must have self param")
    }

    @Test
    fun `extension function with extra params includes self and params`() {
        val lua = transpileSource(
            """
            fun String.repeat(n: Int): String = this + n.toString()
            """.trimIndent()
        )
        assertContains(lua, "function repeat(self, n)")
    }

    @Test
    fun `call to same-file extension function uses funcName(receiver, args)`() {
        val lua = transpileSource(
            """
            fun String.myExt(): String = this + "!"
            fun test(s: String): String = s.myExt()
            """.trimIndent()
        )
        assertContains(lua, "myExt(s)")
        assertFalse(lua.contains("s:myExt("), "extension function call must not use colon syntax")
    }

    @Test
    fun `call to extension function with args uses funcName(receiver, args)`() {
        val lua = transpileSource(
            """
            fun String.prefix(p: String): String = p + this
            fun test(s: String): String = s.prefix("hello")
            """.trimIndent()
        )
        assertContains(lua, """prefix(s, "hello")""")
        assertFalse(lua.contains("s:prefix("), "extension function call must not use colon syntax")
    }
}
