package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerStringTest {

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
    // Multi-line string (raw string) support
    // -------------------------------------------------------------------------

    @Test
    fun `multiline raw string with newlines is escaped`() {
        val lua = transpileSource(
            """
            fun test() {
                val s = ${"\"\"\""}Hello
World${"\"\"\""}
            }
            """.trimIndent()
        )
        // Newlines in raw strings must be escaped as \n in the Lua output.
        assertContains(lua, "\"Hello\\nWorld\"")
        assertFalse(lua.contains("\"Hello\nWorld\""), "raw newline inside Lua string would be a syntax error")
    }

    @Test
    fun `multiline raw string with interpolation`() {
        val lua = transpileSource(
            """
            fun test(name: String) {
                val s = ${"\"\"\""}Hello
${'$'}name${"\"\"\""}
            }
            """.trimIndent()
        )
        // Literal newline becomes \n escape; interpolation becomes tostring(name)
        assertContains(lua, "\"\\n\"")
        assertContains(lua, "tostring(name)")
    }

    @Test
    fun `trimIndent routed to ktox_trimIndent`() {
        val lua = transpileSource(
            """
            fun test() {
                val s = ${"\"\"\""}
                    Hello
                    World
                ${"\"\"\"" + ".trimIndent()"}
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_trimIndent(")
    }

    @Test
    fun `trimMargin routed to ktox_trimMargin`() {
        val lua = transpileSource(
            """
            fun test() {
                val s = ${"\"\"\""}
                    |Hello
                    |World
                ${"\"\"\"" + ".trimMargin()"}
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_trimMargin(")
    }

    @Test
    fun `escaped tab and newline in regular string`() {
        val lua = transpileSource(
            """
            fun test() {
                val s = "line1\nline2\ttabbed"
            }
            """.trimIndent()
        )
        // Kotlin \n and \t escape sequences become "\n" and "\t" Lua literals.
        // They are emitted as separate parts in a concatenation.
        assertContains(lua, "\"\\n\"")
        assertContains(lua, "\"\\t\"")
        assertFalse(lua.contains("\n\""), "literal newlines inside Lua strings are syntax errors")
    }

    // -------------------------------------------------------------------------
    // String function routing
    // -------------------------------------------------------------------------

    @Test
    fun `uppercase routed to ktox_uppercase`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.uppercase()
            """.trimIndent()
        )
        assertContains(lua, "ktox_uppercase(s)")
    }

    @Test
    fun `toUpperCase routed to ktox_toUpperCase`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.toUpperCase()
            """.trimIndent()
        )
        assertContains(lua, "ktox_toUpperCase(s)")
    }

    @Test
    fun `lowercase routed to ktox_lowercase`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.lowercase()
            """.trimIndent()
        )
        assertContains(lua, "ktox_lowercase(s)")
    }

    @Test
    fun `trim routed to ktox_trim`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.trim()
            """.trimIndent()
        )
        assertContains(lua, "ktox_trim(s)")
    }

    @Test
    fun `startsWith routed to ktox_startsWith`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.startsWith("hello")
            """.trimIndent()
        )
        assertContains(lua, """ktox_startsWith(s, "hello")""")
    }

    @Test
    fun `endsWith routed to ktox_endsWith`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.endsWith("world")
            """.trimIndent()
        )
        assertContains(lua, """ktox_endsWith(s, "world")""")
    }

    @Test
    fun `substring routed to ktox_substring`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.substring(2, 5)
            """.trimIndent()
        )
        assertContains(lua, "ktox_substring(s, 2, 5)")
    }

    @Test
    fun `indexOf routed to ktox_indexOf`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.indexOf("x")
            """.trimIndent()
        )
        assertContains(lua, """ktox_indexOf(s, "x")""")
    }

    @Test
    fun `replace with string args routed to ktox_replace`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.replace("a", "b")
            """.trimIndent()
        )
        assertContains(lua, """ktox_replace(s, "a", "b")""")
    }

    @Test
    fun `replace with regex arg routed to ktox_replaceRegex`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.replace(Regex("a+"), "b")
            """.trimIndent()
        )
        assertContains(lua, """ktox_replaceRegex(s, "a+", "b")""")
    }

    @Test
    fun `split routed to ktox_split`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.split(",")
            """.trimIndent()
        )
        assertContains(lua, """ktox_split(s, ",")""")
    }

    @Test
    fun `lines routed to ktox_lines`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.lines()
            """.trimIndent()
        )
        assertContains(lua, "ktox_lines(s)")
    }

    @Test
    fun `repeat routed to ktox_repeat`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.repeat(3)
            """.trimIndent()
        )
        assertContains(lua, "ktox_repeat(s, 3)")
    }

    @Test
    fun `padStart routed to ktox_padStart`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.padStart(10)
            """.trimIndent()
        )
        assertContains(lua, "ktox_padStart(s, 10)")
    }

    @Test
    fun `padEnd routed to ktox_padEnd`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.padEnd(10, '0')
            """.trimIndent()
        )
        assertContains(lua, "ktox_padEnd(s, 10")
    }

    @Test
    fun `removePrefix routed to ktox_removePrefix`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.removePrefix("pre")
            """.trimIndent()
        )
        assertContains(lua, """ktox_removePrefix(s, "pre")""")
    }

    @Test
    fun `removeSuffix routed to ktox_removeSuffix`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.removeSuffix("suf")
            """.trimIndent()
        )
        assertContains(lua, """ktox_removeSuffix(s, "suf")""")
    }

    @Test
    fun `toInt routed to ktox_toInt`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.toInt()
            """.trimIndent()
        )
        assertContains(lua, "ktox_toInt(s)")
    }

    @Test
    fun `toIntOrNull routed to ktox_toIntOrNull`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.toIntOrNull()
            """.trimIndent()
        )
        assertContains(lua, "ktox_toIntOrNull(s)")
    }

    @Test
    fun `toDouble routed to ktox_toDouble`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.toDouble()
            """.trimIndent()
        )
        assertContains(lua, "ktox_toDouble(s)")
    }

    @Test
    fun `isBlank routed to ktox_isBlank`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.isBlank()
            """.trimIndent()
        )
        assertContains(lua, "ktox_isBlank(s)")
    }

    @Test
    fun `isNotBlank routed to ktox_isNotBlank`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.isNotBlank()
            """.trimIndent()
        )
        assertContains(lua, "ktox_isNotBlank(s)")
    }

    @Test
    fun `isNullOrBlank routed to ktox_isNullOrBlank`() {
        val lua = transpileSource(
            """
            fun test(s: String?) = s.isNullOrBlank()
            """.trimIndent()
        )
        assertContains(lua, "ktox_isNullOrBlank(s)")
    }

    @Test
    fun `format routed to ktox_format`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.format(42)
            """.trimIndent()
        )
        assertContains(lua, "ktox_format(s, 42)")
    }

    @Test
    fun `contains on string routed to ktox_contains`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.contains("hello")
            """.trimIndent()
        )
        assertContains(lua, """ktox_contains(s, "hello")""")
    }

    @Test
    fun `reversed on string routed to ktox_reversed`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.reversed()
            """.trimIndent()
        )
        assertContains(lua, "ktox_reversed(s)")
    }

    @Test
    fun `isEmpty on string routed to ktox_isEmpty`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.isEmpty()
            """.trimIndent()
        )
        assertContains(lua, "ktox_isEmpty(s)")
    }

    @Test
    fun `ktox-lib is injected when string functions are used`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.uppercase()
            """.trimIndent()
        )
        assertContains(lua, "require(\"ktox-lib\")")
    }
}
