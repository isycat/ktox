package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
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
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    // -------------------------------------------------------------------------
    // Multi-line string (raw string) support
    // -------------------------------------------------------------------------

    @Test
    fun `multiline raw string is encoded as a single Lua string with escaped newlines`() {
        val lua = transpileSource(
            // Kotlin source: val s = """Hello\nWorld"""  (literal newline in the raw string)
            "fun test() {\n    val s = \"\"\"Hello\nWorld\"\"\"\n}"
        )
        // Newlines in raw strings are escaped as \n in a single Lua string literal.
        assertContains(
            lua, """
            function test()
                local s = "Hello\nWorld"
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("\"Hello\nWorld\""), "raw newline inside a Lua string is a syntax error")
    }

    @Test
    fun `multiline raw string with interpolation escapes literal newlines between parts`() {
        val lua = transpileSource(
            // Kotlin source: val s = """Hello\n${name}"""  (literal newline, then interpolation)
            "fun test(name: String) {\n    val s = \"\"\"Hello\n\${name}\"\"\"\n}"
        )
        // The literal newline becomes its own "\n" string part in the concatenation.
        assertContains(
            lua, """
            function test(name)
                local s = "Hello" .. "\n" .. name
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `trimIndent call receives fully escaped multiline raw string content`() {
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
        // The raw string content (\n + indented lines) is escaped into a Lua string literal,
        // then passed verbatim to ktox_trimIndent so the runtime can strip common indent.
        assertContains(
            lua, """
            function test()
                local s = ktox_trimIndent("\n        Hello\n        World\n    ")
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `trimMargin call receives fully escaped multiline raw string content`() {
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
        // Same escaping as trimIndent: newlines → \n, margin chars kept intact.
        assertContains(
            lua, """
            function test()
                local s = ktox_trimMargin("\n        |Hello\n        |World\n    ")
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `escaped tab and newline in regular string produce Lua escape sequences`() {
        val lua = transpileSource(
            """
            fun test() {
                val s = "line1\nline2\ttabbed"
            }
            """.trimIndent()
        )
        // \n and \t Kotlin escapes become separate "\n" / "\t" Lua string parts.
        assertContains(
            lua, """
            function test()
                local s = "line1" .. "\n" .. "line2" .. "\t" .. "tabbed"
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("\n\""), "literal newlines inside Lua string literals are syntax errors")
    }

    @Test
    fun `long concat chain with non-literal operands stays concatenation not arithmetic`() {
        // Regression: a nested concat operand (a `+` chain that produces a String) was not
        // recognised as a String, so a later `"..." + intMember` emitted `+` (arithmetic on a
        // string → Lua crash). The whole chain must lower to `..`.
        val lua = transpileSource(
            """
            fun describe(wave: Int, score: Int): String =
                "wave " + wave + " with " + score + " points"
            """.trimIndent()
        )
        assertContains(lua, """"wave " .. wave .. " with " .. score .. " points"""")
        assertFalse(lua.contains("+ score"), "concat chain must not emit arithmetic +, got:\n$lua")
    }

    @Test
    fun `non-string non-number concat operands ride through ktox_tostring`() {
        // Regression: Lua `..` errors on anything but strings and numbers, so a Boolean operand
        // crashed at runtime ("attempt to concatenate a boolean value"). Numbers stay bare (the
        // test above), everything else wraps.
        val lua = transpileSource(
            """
            fun report(name: String, alive: Boolean): String =
                "unit " + name + " alive=" + alive
            """.trimIndent()
        )
        assertContains(lua, ".. ktox_tostring(alive)")
        assertFalse(lua.contains(".. alive"), "a Boolean concat operand must wrap, got:\n$lua")
    }

    @Test
    fun `square brackets in string literals are not escaped`() {
        val lua = transpileSource(
            """
            fun test() {
                val s = "[wave] go"
            }
            """.trimIndent()
        )
        // Brackets are ordinary characters in a Lua double-quoted string; escaping them
        // (\[ \]) produces "invalid escape sequence" at load time.
        assertContains(lua, """local s = "[wave] go"""")
        assertFalse(lua.contains("\\["), "'[' must not be escaped in a Lua string")
        assertFalse(lua.contains("\\]"), "']' must not be escaped in a Lua string")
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
        // The Regex is the runtime's object; the helper hands the string to it.
        assertContains(lua, """ktox_replaceRegex(s, ktox_Regex("a+"), "b")""")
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
    fun `reversed on string reverses its CHARACTERS and answers a string`() {
        val lua = transpileSource(
            """
            fun test(s: String) = s.reversed()
            """.trimIndent()
        )
        // Was `ktox_reversed(s)`, which ran a LIST helper over a lua string: `#s` is its length but
        // `s[i]` is nil, so it answered a table of nothing — and Kotlin's `String.reversed()` answers a
        // STRING either way, where a table prints as `table: 0x…` (KTOX-ISSUES #235). The old
        // expectation pinned that; this one pins the character reversal Kotlin specifies.
        assertContains(lua, "table.concat(ktox_reversed(ktox_toCharArray(s)))")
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

    // -------------------------------------------------------------------------
    // toString support
    // -------------------------------------------------------------------------

    @Test
    fun `toString on plain value emits tostring`() {
        val lua = transpileSource(
            """
            fun test(n: Int): String = n.toString()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(n)
                return ktox_tostring(n)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `safe call toString on nullable emits tostring guard`() {
        val lua = transpileSource(
            """
            fun test(obj: Any?): String? = obj?.toString()
            """.trimIndent()
        )
        assertContains(lua, "tostring(obj)")
    }

    @Test
    fun `toString on data class instance emits tostring`() {
        val lua = transpileSource(
            """
            data class PlayerChat(val text: String, val playerId: Int)
            fun test(event: PlayerChat) {
                println(event.toString())
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_tostring(event)")
    }

    @Test
    fun `toString on NativeName data class instance inside lambda emits tostring`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("player_chat")
            val PLAYER_CHAT: String = ""
            @NativeName("player_chat")
            data class PlayerChat(val text: String)
            fun test() {
                onGameEvent(PLAYER_CHAT) { event: PlayerChat ->
                    println(event.toString())
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_tostring(event)")
    }

    @Test
    fun `data class produces Kotlin-style Name(field=val) toString format in string template`() {
        // Kotlin: data class Potato(val name: String, val age: Int) → toString = "Potato(name=potato, age=1)"
        // Lua: "$potato1" → "Potato(" .. "name=" .. ktox_tostring(self.name) .. ", " .. "age=" .. ktox_tostring(self.age) .. ")"
        val lua = transpileSource(
            """
            data class Potato(val name: String, val age: Int, val isAlive: Boolean)
            fun main() {
                val potato1 = Potato("potato", 1, isAlive = true)
                println("output: ${'$'}potato1")
            }
            """.trimIndent()
        )
        // String template uses ktox_tostring() which dispatches via __tostring to :toString()
        assertContains(lua, "ktox_tostring(potato1)")
        // The data class toString body produces Kotlin-compatible format
        assertContains(
            lua,
            """
            function Potato:toString()
                return "Potato(" .. "name=" .. ktox_tostring(self.name) .. ", " .. "age=" .. ktox_tostring(self.age) .. ", " .. "isAlive=" .. ktox_tostring(self.isAlive) .. ")"
            end
            Potato.__tostring = function(a) return a:toString() end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `regular class produces class name as toString in string template`() {
        // Kotlin: class PotatoClassy → default toString is "com.pkg.PotatoClassy@hash"
        // Lua: returns the fully qualified Kotlin class name (no package in test source → just class name)
        val lua = transpileSource(
            """
            class PotatoClassy(val name: String, val age: Int)
            fun main() {
                val potato2 = PotatoClassy("potato", 1)
                println("output2: ${'$'}potato2")
            }
            """.trimIndent()
        )
        // String template uses ktox_tostring() which dispatches via __tostring to :toString()
        assertContains(lua, "ktox_tostring(potato2)")
        // Regular class gets toString returning the fully qualified Kotlin class name
        assertContains(
            lua,
            """
            function PotatoClassy:toString()
                return "PotatoClassy"
            end
            PotatoClassy.__tostring = function(a) return a:toString() end
            """.trimIndent().trim()
        )
    }
}
