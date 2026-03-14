package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.LuaFileTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for the sourcemap registration call (`ktox_sourcemap_traceback(...)`)
 * emitted by [LuaFileTranspiler] in every generated Lua module.
 */
class TranspilerSourcemapTest {
    companion object {
        /** Pattern that matches a single-line range entry like `["4"]=2`. */
        private val SINGLE_ENTRY_PATTERN = Regex("""\["(\d+)"\]=(\d+)""")

        /** Pattern that matches a multi-line range entry like `["4-7"]=2`. */
        private val RANGE_ENTRY_PATTERN = Regex("""\["(\d+)-(\d+)"\]=(\d+)""")

        /** Pattern that matches either a single or range entry. */
        private val ANY_ENTRY_PATTERN = Regex("""\["(\d+(?:-\d+)?)"\]=(\d+)""")
    }

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-sourcemap-test").toFile()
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
    // ktox_sourcemap_traceback call emission
    // -------------------------------------------------------------------------

    @Test
    fun `every file emits ktox_sourcemap_traceback call`() {
        val lua =
            transpileSource(
                """
                fun hello(): String = "hi"
                """.trimIndent(),
            )
        assertContains(lua, "ktox_sourcemap_traceback(")
    }

    @Test
    fun `sourcemap call uses safe debug getinfo expression for filename`() {
        val lua =
            transpileSource(
                """
                fun hello(): String = "hi"
                """.trimIndent(),
            )
        assertContains(lua, "ktox_sourcemap_traceback(debug and debug.getinfo and")
    }

    @Test
    fun `sourcemap call includes kotlin filename as second argument and package as fourth`() {
        val file =
            File(tempDir, "MyModule.kt").apply {
                writeText("package com.example\nfun hello(): String = \"hi\"")
            }
        val lua =
            transpiler.transpile(
                file,
                kotlinRelativePath = "features/MyModule.kt",
                allSourceFiles = listOf(file),
            )
        assertContains(lua, "\"features/MyModule.kt\"")
        assertContains(lua, "\"com.example\"")
    }

    @Test
    fun `traceback formatting matches desired style`() {
        val luaSource =
            """
            package com.isycat.dota
            fun main() {
                val x: String? = null
                println(x!!)
            }
            """.trimIndent()

        val file =
            File(tempDir, "Main.kt").apply {
                writeText(luaSource)
            }

        // This test only verifies that the generated Lua contains the correct ktox_sourcemap_traceback call
        // and doesn't actually run it (as running requires a full Lua environment with ktox-lib.lua).
        val lua = transpiler.transpile(file, kotlinRelativePath = "Main.kt", allSourceFiles = listOf(file))
        assertContains(lua, "ktox_sourcemap_traceback(")
        assertContains(lua, "\"com.isycat.dota\"")
    }

    @Test
    fun `sourcemap call appears right after require ktox-lib`() {
        val lua =
            transpileSource(
                """
                fun hello(): String = "hi"
                """.trimIndent(),
            )
        val requireIdx = lua.indexOf("""require("ktox-lib")""")
        val sourcemapIdx = lua.indexOf("ktox_sourcemap_traceback(")
        assertTrue(requireIdx >= 0, "require ktox-lib must be present")
        assertTrue(sourcemapIdx > requireIdx, "sourcemap call must appear after require ktox-lib")
        // No other content between require and sourcemap call (just a newline)
        val between = lua.substring(requireIdx + "require(\"ktox-lib\")".length, sourcemapIdx).trim()
        assertTrue(between.isEmpty(), "nothing should appear between require(ktox-lib) and sourcemap call")
    }

    @Test
    fun `sourcemap table contains string keys for lua lines`() {
        val lua =
            transpileSource(
                """
                fun hello(): String = "hi"
                """.trimIndent(),
            )
        // Keys must start with a number inside quotes, e.g. ["1"] or ["1-5"]
        assertTrue(lua.contains("[\"1"), "sourcemap table must have string keys starting with [\"1")
    }

    @Test
    fun `sourcemap table maps lua lines to kotlin lines`() {
        val lua =
            transpileSource(
                """
                fun hello(): String = "hi"
                """.trimIndent(),
            )
        // The table must contain at least one mapping entry
        assertTrue(
            ANY_ENTRY_PATTERN.containsMatchIn(lua),
            "sourcemap table must contain at least one entry",
        )
    }

    @Test
    fun `sourcemap table is non-empty`() {
        val lua =
            transpileSource(
                """
                fun greet(name: String): String {
                    return "Hello, " + name
                }
                """.trimIndent(),
            )
        // The sourcemap table must contain at least one entry for a non-trivial file
        assertTrue(
            ANY_ENTRY_PATTERN.containsMatchIn(lua),
            "sourcemap table should not be empty for a non-trivial file",
        )
    }

    @Test
    fun `sourcemap table uses range entries for consecutive same-kotlin-line lua lines`() {
        // A function with multiple Lua lines mapping to the same Kotlin line
        // must produce range entries rather than per-line entries.
        val lua =
            transpileSource(
                """
                fun greet(name: String): String {
                    return "Hello, " + name
                }
                """.trimIndent(),
            )
        // At least one range entry (N-M) must be present — this confirms condensing works.
        assertTrue(
            RANGE_ENTRY_PATTERN.containsMatchIn(lua),
            "sourcemap table must contain at least one range entry like [\"N-M\"]=K",
        )
    }

    @Test
    fun `sourcemap table is more compact than per-line encoding`() {
        val source =
            """
            fun add(a: Int, b: Int): Int {
                return a + b
            }
            """.trimIndent()
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        val result = transpiler.transpileWithMapping(file, allSourceFiles = listOf(file))
        val entryCount = ANY_ENTRY_PATTERN.findAll(result.content).count()
        // With range condensing there must be fewer entries than total Lua lines
        assertTrue(
            entryCount < result.mapping.size,
            "range-condensed table ($entryCount entries) must have fewer entries than total Lua lines (${result.mapping.size})",
        )
    }

    @Test
    fun `sourcemap table covers all dense mapping lines`() {
        val source =
            """
            fun add(a: Int, b: Int): Int {
                return a + b
            }
            """.trimIndent()
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        val result = transpiler.transpileWithMapping(file, allSourceFiles = listOf(file))
        val totalLines = result.mapping.size
        // Every Lua line from 1..totalLines must be covered by some entry in the table.
        // Build covered ranges from the table entries.
        val covered = mutableSetOf<Int>()
        for (match in ANY_ENTRY_PATTERN.findAll(result.content)) {
            val key = match.groupValues[1]
            val dashIdx = key.indexOf('-')
            if (dashIdx >= 0) {
                val from = key.substring(0, dashIdx).toInt()
                val to = key.substring(dashIdx + 1).toInt()
                for (l in from..to) covered.add(l)
            } else {
                covered.add(key.toInt())
            }
        }
        for (l in 1..totalLines) {
            assertTrue(l in covered, "Lua line $l must be covered by a sourcemap table entry")
        }
    }

    @Test
    fun `sourcemap call is on its own line between require and blank separator`() {
        val lua =
            transpileSource(
                """
                fun hello(): String = "hi"
                """.trimIndent(),
            )
        val lines = lua.lines()
        val requireLine = lines.indexOfFirst { it.contains("""require("ktox-lib")""") }
        val sourcemapLine = lines.indexOfFirst { it.contains("ktox_sourcemap_traceback(") }
        assertTrue(requireLine >= 0, "require line must be present")
        assertTrue(
            sourcemapLine == requireLine + 1,
            "sourcemap call must be on the line immediately after require(ktox-lib)",
        )
    }

    @Test
    fun `sourcemap call present in file with package declaration`() {
        val lua =
            transpileSource(
                """
                package com.example
                fun hello(): String = "hi"
                """.trimIndent(),
            )
        assertContains(lua, "-- package: com.example")
        assertContains(lua, "ktox_sourcemap_traceback(")
    }

    @Test
    fun `sourcemap call present in file with project imports`() {
        val lua =
            transpileSource(
                """
                import com.example.util.Helper
                fun doThing() {}
                """.trimIndent(),
            )
        assertContains(lua, """require("ktox-lib")""")
        assertContains(lua, "ktox_sourcemap_traceback(")
        assertContains(lua, """ktox_require("com/example/util/Helper")""")
    }

    @Test
    fun `placeholder is fully replaced in output`() {
        val lua =
            transpileSource(
                """
                fun hello(): String = "hi"
                """.trimIndent(),
            )
        assertFalse(
            lua.contains(LuaFileTranspiler.SOURCEMAP_PLACEHOLDER),
            "SOURCEMAP_PLACEHOLDER must be replaced in final output",
        )
    }
}
