package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerWhenTest {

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
    // when as statement (subject)
    // -------------------------------------------------------------------------

    @Test
    fun `when with subject - simple equality`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                var result = "other"
                when (n) {
                    1 -> result = "one"
                    2 -> result = "two"
                    else -> result = "other"
                }
                return result
            }
            """.trimIndent()
        )
        assertContains(lua, """
    if n == 1 then
        result = "one"
    elseif n == 2 then
        result = "two"
    else
        result = "other"
    end
""".trim())
    }

    @Test
    fun `when with subject - multiple conditions on one branch`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                var r = ""
                when (n) {
                    1, 2, 3 -> r = "small"
                    else -> r = "big"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, "n == 1 or n == 2 or n == 3")
    }

    // -------------------------------------------------------------------------
    // when without subject
    // -------------------------------------------------------------------------

    @Test
    fun `when without subject uses full boolean conditions`() {
        val lua = transpileSource(
            """
            fun test(x: Int): String {
                var result = ""
                when {
                    x > 0 -> result = "positive"
                    x < 0 -> result = "negative"
                    else  -> result = "zero"
                }
                return result
            }
            """.trimIndent()
        )
        assertContains(lua, """
    if x > 0 then
        result = "positive"
    elseif x < 0 then
        result = "negative"
    else
        result = "zero"
    end
""".trim())
    }

    @Test
    fun `when without subject with in-range condition emits range check`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                return when {
                    n in 1..3  -> "low"
                    n in 4..6  -> "mid"
                    else       -> "high"
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "(n >= 1 and n <= 3)")
        assertContains(lua, "(n >= 4 and n <= 6)")
        assertFalse(lua.contains("n in {"), "should not contain invalid Lua 'n in {}'")
    }

    @Test
    fun `when without subject with not-in range condition emits negated range check`() {
        val lua = transpileSource(
            """
            fun test(n: Int): Boolean {
                return when {
                    n !in 1..10 -> true
                    else        -> false
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "not (n >= 1 and n <= 10)")
    }

    @Test
    fun `when without subject with until range condition`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                return when {
                    n in 0 until 5 -> "low"
                    else           -> "high"
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "(n >= 0 and n < 5)")
    }

    @Test
    fun `in range binary expression outside when emits range check`() {
        val lua = transpileSource(
            """
            fun test(n: Int): Boolean {
                return n in 1..10
            }
            """.trimIndent()
        )
        assertContains(lua, "(n >= 1 and n <= 10)")
        assertFalse(lua.contains("n in {"), "should not contain invalid Lua 'n in {}'")
    }

    @Test
    fun `not-in range binary expression emits negated range check`() {
        val lua = transpileSource(
            """
            fun test(n: Int): Boolean {
                return n !in 1..10
            }
            """.trimIndent()
        )
        assertContains(lua, "not (n >= 1 and n <= 10)")
    }

    // -------------------------------------------------------------------------
    // when with in-range condition
    // -------------------------------------------------------------------------

    @Test
    fun `when with in inclusive range`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                var r = ""
                when (n) {
                    in 1..10 -> r = "small"
                    else -> r = "big"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, "(n >= 1 and n <= 10)")
    }

    @Test
    fun `when with not-in range`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                var r = ""
                when (n) {
                    !in 1..10 -> r = "outside"
                    else -> r = "inside"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, "not (n >= 1 and n <= 10)")
    }

    @Test
    fun `when with in until range`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                var r = ""
                when (n) {
                    in 0 until 10 -> r = "small"
                    else -> r = "big"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, "(n >= 0 and n < 10)")
    }

    @Test
    fun `when with in range with variables`() {
        val lua = transpileSource(
            """
            fun test(n: Int, lo: Int, hi: Int): String {
                var r = ""
                when (n) {
                    in lo..hi -> r = "in range"
                    else -> r = "out"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, "(n >= lo and n <= hi)")
    }

    // -------------------------------------------------------------------------
    // when with is-pattern
    // -------------------------------------------------------------------------

    @Test
    fun `when with is String`() {
        val lua = transpileSource(
            """
            fun test(x: Any): String {
                var r = ""
                when (x) {
                    is String -> r = "string"
                    else -> r = "other"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, """type(x) == "string"""")
    }

    @Test
    fun `when with is Int`() {
        val lua = transpileSource(
            """
            fun test(x: Any): String {
                var r = ""
                when (x) {
                    is Int -> r = "int"
                    else -> r = "other"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, """
            function test(x)
                local r = ""
                if (type(x) == "number" and x == math.floor(x)) then
                    r = "int"
                else
                    r = "other"
                end
                return r
            end
            """.trimIndent())
    }

    @Test
    fun `when with not is type`() {
        val lua = transpileSource(
            """
            fun test(x: Any): String {
                var r = ""
                when (x) {
                    !is String -> r = "not string"
                    else -> r = "string"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, """not (type(x) == "string")""")
    }

    // -------------------------------------------------------------------------
    // when as expression
    // -------------------------------------------------------------------------

    @Test
    fun `when as expression returns value`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                val r = when (n) {
                    1 -> "one"
                    2 -> "two"
                    else -> "other"
                }
                return r
            }
            """.trimIndent()
        )
        assertContains(lua, """
    local r = (function()
        if n == 1 then
            return "one"
        elseif n == 2 then
            return "two"
        else
            return "other"
        end
    end)()
""".trim())
    }

    @Test
    fun `when expression without subject returns value`() {
        val lua = transpileSource(
            """
            fun test(x: Int): String {
                return when {
                    x > 0 -> "positive"
                    x < 0 -> "negative"
                    else  -> "zero"
                }
            }
            """.trimIndent()
        )
        assertContains(lua, """
    return (function()
        if x > 0 then
            return "positive"
        elseif x < 0 then
            return "negative"
        else
            return "zero"
        end
    end)()
""".trim())
    }

    // -------------------------------------------------------------------------
    // when - else only
    // -------------------------------------------------------------------------
    @Test
    fun `when with one branch and else`() {
        val lua = transpileSource(
            """
        fun test(n: Int): String {
            var r = ""
            when (n) {
                1 -> r = "one"
                else -> r = "other"
            }
            return r
        }
        """.trimIndent()
        )
        assertContains(lua, """
        function test(n)
            local r = ""
            if n == 1 then
                r = "one"
            else
                r = "other"
            end
            return r
        end
    """.trimIndent())
    }

    @Test
    fun `when with two branches and else`() {
        val lua = transpileSource(
            """
        fun test(n: Int): String {
            var r = ""
            when (n) {
                1 -> r = "one"
                2 -> r = "two"
                else -> r = "other"
            }
            return r
        }
        """.trimIndent()
        )
        assertContains(lua, """
        function test(n)
            local r = ""
            if n == 1 then
                r = "one"
            elseif n == 2 then
                r = "two"
            else
                r = "other"
            end
            return r
        end
    """.trimIndent())
    }

    @Test
    fun `when with only else branch`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                var r = ""
                when (n) {
                    else -> r = "always"
                }
                return r
            }
            """.trimIndent()
        )

        assertContains(lua, """
            function test(n)
                local r = ""
                r = "always"
                return r
            end
        """.trimIndent())
    }

    @Test
    fun `when expression with only block else`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                return when (n) {
                    else -> {
                        val x = "always"
                        x
                    }
                }
            }
            """.trimIndent(),
        )

        assertContains(lua, """
        function test(n)
            return (function()
                local x = "always"
                return x
            end)()
        end
    """.trimIndent())
    }

    @Test
    fun `when expression with only inline else`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                return when (n) {
                    else -> "always"
                }
            }
            """.trimIndent(),
        )

        assertContains(lua, """
        function test(n)
            return (function()
                return "always"
            end)()
        end
    """.trimIndent())
    }

    @Test
    fun `when with four cases`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String {
                return when (n) {
                    1 -> "one"
                    2 -> "two"
                    3 -> "three"
                    else -> "other"
                }
            }
            """.trimIndent()
        )
        assertContains(lua, """
    return (function()
        if n == 1 then
            return "one"
        elseif n == 2 then
            return "two"
        elseif n == 3 then
            return "three"
        else
            return "other"
        end
    end)()
""".trim())
    }
}
