package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.FileTranspiler
import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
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
 * emitted by [FileTranspiler] in every generated Lua module.
 */
class TranspilerSourcemapTest {

    companion object {
        /** Pattern that matches a sourcemap table entry like `["4"]=2`. */
        private val ENTRY_PATTERN = Regex("""\["(\d+)"\]=(\d+)""")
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
        return transpiler.transpile(file)
    }

    // -------------------------------------------------------------------------
    // ktox_sourcemap_traceback call emission
    // -------------------------------------------------------------------------

    @Test
    fun `every file emits ktox_sourcemap_traceback call`() {
        val lua = transpileSource(
            """
            fun hello(): String = "hi"
            """.trimIndent()
        )
        assertContains(lua, "ktox_sourcemap_traceback(")
    }

    @Test
    fun `sourcemap call uses safe debug getinfo expression for filename`() {
        val lua = transpileSource(
            """
            fun hello(): String = "hi"
            """.trimIndent()
        )
        assertContains(lua, "ktox_sourcemap_traceback(debug and debug.getinfo and")
    }

    @Test
    fun `sourcemap call appears right after require ktox-lib`() {
        val lua = transpileSource(
            """
            fun hello(): String = "hi"
            """.trimIndent()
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
        val lua = transpileSource(
            """
            fun hello(): String = "hi"
            """.trimIndent()
        )
        // Keys must be quoted strings like ["1"], ["2"], ...
        assertTrue(lua.contains("[\"1\"]"), "sourcemap table must have string keys like [\"1\"]")
    }

    @Test
    fun `sourcemap table maps lua lines to kotlin lines`() {
        val lua = transpileSource(
            """
            fun hello(): String = "hi"
            """.trimIndent()
        )
        // The table must contain at least one mapping entry with pattern ["N"]=M
        assertTrue(
            ENTRY_PATTERN.containsMatchIn(lua),
            "sourcemap table must contain at least one [\"N\"]=M entry",
        )
    }

    @Test
    fun `sourcemap table is non-empty`() {
        val lua = transpileSource(
            """
            fun greet(name: String): String {
                return "Hello, " + name
            }
            """.trimIndent()
        )
        // The sourcemap table must contain at least one ["N"]=M entry for a non-trivial file
        val tablePattern = Regex("""ktox_sourcemap_traceback\(.*\{(\["[0-9]+"\]=[0-9]+,?)+\}\)""")
        assertTrue(
            tablePattern.containsMatchIn(lua),
            "sourcemap table should not be empty for a non-trivial file",
        )
    }

    @Test
    fun `sourcemap call is on its own line between require and blank separator`() {
        val lua = transpileSource(
            """
            fun hello(): String = "hi"
            """.trimIndent()
        )
        val lines = lua.lines()
        val requireLine = lines.indexOfFirst { it.contains("""require("ktox-lib")""") }
        val sourcemapLine = lines.indexOfFirst { it.contains("ktox_sourcemap_traceback(") }
        assertTrue(requireLine >= 0, "require line must be present")
        assertTrue(sourcemapLine == requireLine + 1,
            "sourcemap call must be on the line immediately after require(ktox-lib)")
    }

    @Test
    fun `sourcemap call present in file with package declaration`() {
        val lua = transpileSource(
            """
            package com.example
            fun hello(): String = "hi"
            """.trimIndent()
        )
        assertContains(lua, "-- package: com.example")
        assertContains(lua, "ktox_sourcemap_traceback(")
    }

    @Test
    fun `sourcemap call present in file with project imports`() {
        val lua = transpileSource(
            """
            import com.example.util.Helper
            fun doThing() {}
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
        assertContains(lua, "ktox_sourcemap_traceback(")
        assertContains(lua, """ktox_require("com/example/util/Helper")""")
    }

    // -------------------------------------------------------------------------
    // TranspileResult mapping and sourcemap table consistency
    // -------------------------------------------------------------------------

    @Test
    fun `sourcemap table line count matches dense mapping line count`() {
        val source = """
            fun add(a: Int, b: Int): Int {
                return a + b
            }
        """.trimIndent()
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        val result = transpiler.transpileWithMapping(file)
        val tableMatches = ENTRY_PATTERN.findAll(result.lua).toList()
        // The number of entries in the table must equal the total lua line count
        // (dense mapping covers every line).
        assertTrue(
            tableMatches.size == result.mapping.size,
            "sourcemap table entries (${tableMatches.size}) must match dense mapping size (${result.mapping.size})",
        )
    }

    @Test
    fun `placeholder is fully replaced in output`() {
        val lua = transpileSource(
            """
            fun hello(): String = "hi"
            """.trimIndent()
        )
        assertFalse(
            lua.contains(FileTranspiler.SOURCEMAP_PLACEHOLDER),
            "SOURCEMAP_PLACEHOLDER must be replaced in final output",
        )
    }
}
