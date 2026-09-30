package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerScopeFunctionsTest {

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

    // -------------------------------------------------------------------------
    // ktox-lib require injection
    // -------------------------------------------------------------------------

    @Test
    fun `file with also emits ktox-lib require`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                x.also { println(it) }
            }
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    @Test
    fun `file always emits ktox-lib require for sourcemap registration`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int {
                return x + 1
            }
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    // -------------------------------------------------------------------------
    // also
    // -------------------------------------------------------------------------

    @Test
    fun `also with implicit it`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                x.also { println(it) }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                ktox_also(x, function(it)
                    return println(it)
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `also with explicit param`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                x.also { item -> println(item) }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                ktox_also(x, function(item)
                    return println(item)
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `also with parenthesised lambda`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                x.also({ println(it) })
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                ktox_also(x, function(it)
                    return println(it)
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `null-safe also as statement is the if it means`() {
        // Core inlines a statement-level safe scope call (inlineSafeScopeCalls): no lambda, the parameter read as the
        // receiver where that is a parameter or a val local.
        val lua = transpileSource(
            """
            fun test(x: Any?) {
                x?.also { println(it) }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                if x ~= nil then
                    println(x)
                end
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("ktox_also(x"), "statement form must not build a lambda")
    }

    @Test
    fun `null-safe also in local variable assignment uses ktox_also in null-safe chain`() {
        val lua = transpileSource(
            """
            fun test(x: Any?): Any? {
                val result = x?.also { println(it) }
                return result
            }
            """.trimIndent()
        )
        // `x` is `Any?`, so the value can be false, which `and ... or nil` would turn into nil: the guard keeps it.
        assertContains(
            lua,
            """
            function test(x)
                local result
                do
                    local __t0 = x
                    local __t1 = ktox_safe_result(__t0, function() return ktox_also(__t0, function(it)
                        return println(it)
                    end) end)
                    result = __t1
                end
                return result
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("__t0:also"), "Scope function should use ktox_also, not :also")
    }

    @Test
    fun `also assigned to val`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int {
                val result = x.also { println(it) }
                return result
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                local result = ktox_also(x, function(it)
                    return println(it)
                end)
                return result
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // let
    // -------------------------------------------------------------------------

    @Test
    fun `let with implicit it`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int {
                return x.let { it * 2 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_let(x, function(it)
                    return ktox_imul(it, 2)
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `let with explicit param`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int {
                return x.let { n -> n + 1 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_let(x, function(n)
                    return ktox_wrap32(n + 1)
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `null-safe let`() {
        val lua = transpileSource(
            """
            fun test(x: Int?): Int {
                return x?.let { it * 2 } ?: 0
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_elvis(x ~= nil and ktox_let(x, function(it)
                    return ktox_imul(it, 2)
                end) or nil, 0)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `null-safe let as statement is the if it means`() {
        val lua = transpileSource(
            """
            fun test(x: Int?) {
                x?.let { println(it) }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                if x ~= nil then
                    println(x)
                end
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("ktox_let(x"), "statement form must not build a lambda")
    }

    @Test
    fun `null-safe let with complex receiver as statement evaluates receiver once`() {
        val lua = transpileSource(
            """
            fun getPlayer(id: Int): String? = null
            fun test(id: Int) {
                getPlayer(id)?.let { player -> println(player) }
            }
            """.trimIndent()
        )
        // A receiver that is not a plain name is bound to a local first, so it is evaluated once.
        assertContains(
            lua,
            """
            function test(id)
                local __held0 = getPlayer(id)
                if __held0 ~= nil then
                    println(__held0)
                end
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("getPlayer(id) ~= nil"), "complex receiver must not be evaluated twice")
    }

    @Test
    fun `null-safe run as statement uses ktox_safe_call`() {
        val lua = transpileSource(
            """
            class Box(var value: Int)
            fun test(box: Box?) {
                box?.run { value = 42 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(box)
                ktox_safe_call(box, function(self)
                    self.value = 42
                end)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("box ~= nil and"), "statement form should use ktox_safe_call, not double-eval pattern")
    }

    // -------------------------------------------------------------------------
    // takeIf
    // -------------------------------------------------------------------------

    @Test
    fun `takeIf with implicit it`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int? {
                return x.takeIf { it > 0 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_takeIf(x, function(it)
                    return it > 0
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `takeIf with explicit param`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int? {
                return x.takeIf { n -> n > 0 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_takeIf(x, function(n)
                    return n > 0
                end)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `null-safe takeIf`() {
        val lua = transpileSource(
            """
            fun test(x: Int?): Int? {
                return x?.takeIf { it > 0 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return x ~= nil and ktox_takeIf(x, function(it)
                    return it > 0
                end) or nil
            end
            """.trimIndent(),
        )
    }
}
