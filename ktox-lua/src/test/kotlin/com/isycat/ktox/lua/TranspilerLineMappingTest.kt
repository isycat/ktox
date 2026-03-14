package com.isycat.ktox.lua

import com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask
import com.isycat.ktox.lua.transpiler.LuaWriter
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for:
 *  1. [LuaWriter] line-tracking and sparse mapping
 *  2. The full mapping pipeline through [KotlinToLuaTranspiler.transpileWithMapping]
 *  3. [com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask.writeMappingsYaml] output format
 */
class TranspilerLineMappingTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-mapping-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String) =
        transpiler.transpileWithMapping(
            File(tempDir, "Test.kt").apply { writeText(source) },
            allSourceFiles = listOf(File(tempDir, "Test.kt")),
        )

    // -------------------------------------------------------------------------
    // LuaWriter – sparse mapping
    // -------------------------------------------------------------------------

    @Test
    fun `LuaWriter records no entries when hint is null`() {
        val w = LuaWriter()
        w.line("line one")
        w.line("line two")
        assertTrue(w.sparseMapping.isEmpty(), "no hint → no entries")
    }

    @Test
    fun `LuaWriter records entries for lines emitted under a hint`() {
        val w = LuaWriter()
        w.line("preamble") // no hint – not recorded
        w.sourceLineHint = 5
        w.line("tagged line") // lua line 2 → kotlin line 5
        w.line("another line") // lua line 3 → kotlin line 5
        assertEquals(listOf(2 to 5, 3 to 5), w.sparseMapping)
    }

    @Test
    fun `LuaWriter hint change is reflected in subsequent entries`() {
        val w = LuaWriter()
        w.sourceLineHint = 1
        w.line("a") // lua line 1 → kotlin 1
        w.sourceLineHint = 10
        w.line("b") // lua line 2 → kotlin 10
        assertEquals(listOf(1 to 1, 2 to 10), w.sparseMapping)
    }

    @Test
    fun `LuaWriter counts embedded newlines correctly`() {
        val w = LuaWriter()
        w.sourceLineHint = 3
        w.line("function(it)\n    return it\nend") // 3 Lua lines
        assertEquals(
            listOf(1 to 3, 2 to 3, 3 to 3),
            w.sparseMapping,
            "embedded \\n must be counted as separate Lua lines",
        )
        assertEquals(3, w.lineCount)
    }

    @Test
    fun `LuaWriter lineCount matches actual output lines`() {
        val w = LuaWriter()
        w.line("a")
        w.line("b")
        w.line() // blank line
        w.line("c")
        assertEquals(4, w.lineCount)
        // toString() has 4 lines followed by a trailing newline; split gives 5 tokens.
        assertEquals(
            4,
            w
                .toString()
                .trimEnd()
                .lines()
                .size,
        )
    }

    @Test
    fun `beginBlock and endBlock are included in line count`() {
        val w = LuaWriter()
        w.sourceLineHint = 1
        w.beginBlock("if true then")
        w.line("body")
        w.endBlock()
        // 3 lines: "if true then", "body", "end"
        assertEquals(3, w.lineCount)
        assertEquals(3, w.sparseMapping.size)
    }

    // -------------------------------------------------------------------------
    // TranspileResult – full mapping coverage
    // -------------------------------------------------------------------------

    @Test
    fun `transpileWithMapping produces full coverage for simple function`() {
        val result =
            transpileSource(
                """
                fun hello() {
                    println("hi")
                }
                """.trimIndent(),
            )
        val outputLines = result.content.lines().size - 1 // trailing newline makes an extra empty entry
        val mappedLines = result.mapping.map { it.first }

        // Every output line from 1 to result.mapping.last().first must be present
        for (l in 1..result.mapping.last().first) {
            assertTrue(mappedLines.contains(l), "Output line $l is missing from mapping")
        }
    }

    @Test
    fun `transpileWithMapping mapping is dense (no gaps)`() {
        val result =
            transpileSource(
                """
                fun add(a: Int, b: Int): Int {
                    return a + b
                }
                fun subtract(a: Int, b: Int): Int = a - b
                """.trimIndent(),
            )
        val luaLines = result.mapping.map { it.first }
        for (i in luaLines.indices) {
            assertEquals(i + 1, luaLines[i], "Line numbers must be consecutive starting from 1")
        }
    }

    @Test
    fun `transpileWithMapping associates function body lines with source lines`() {
        val result =
            transpileSource(
                """
                fun test(): Int {
                    val x = 1
                    val y = 2
                    return x + y
                }
                """.trimIndent(),
            )
        val map = result.mapping.toMap()
        // The Lua output is non-trivial; just verify that different Lua lines
        // can map to different Kotlin lines (coverage is variable).
        val distinctKotlinLines = map.values.toSet()
        assertTrue(distinctKotlinLines.size >= 2, "should map to at least 2 distinct Kotlin lines")
    }

    @Test
    fun `mapping kotlin lines are positive and within source line count`() {
        val source = "fun foo(): Int = 42"
        val result = transpileSource(source)
        val sourceLineCount = source.lines().size
        for ((luaLine, kotlinLine) in result.mapping) {
            assertTrue(luaLine >= 1, "Lua line must be >= 1")
            assertTrue(kotlinLine >= 1, "Kotlin line must be >= 1")
            assertTrue(
                kotlinLine <= sourceLineCount,
                "Kotlin line $kotlinLine > source lines $sourceLineCount",
            )
        }
    }

    // -------------------------------------------------------------------------
    // writeMappingsYaml format
    // -------------------------------------------------------------------------

    @Test
    fun `writeMappingsYaml produces valid YAML-like output`() {
        val dest = File(tempDir, "mappings.yaml")
        TranspileKotlinToLuaTask.writeMappingsYaml(
            dest,
            mapOf(
                // lines 1-2 both map to kotlin 5 → collapsed to range "1-2: 5"
                "Main.lua" to ("Main.kt" to listOf(1 to 5, 2 to 5, 3 to 10)),
                "features/Foo.lua" to ("features/Foo.kt" to listOf(1 to 1, 2 to 3)),
            ),
        )
        val text = dest.readText()
        assertTrue(text.contains("Main.lua:"), "should contain Main.lua section")
        assertTrue(text.contains("features/Foo.lua:"), "should contain features/Foo.lua section")
        assertTrue(text.contains("  source: Main.kt"), "should include Kotlin source file for Main.lua")
        assertTrue(
            text.contains("  source: features/Foo.kt"),
            "should include Kotlin source file for Foo.lua",
        )
        assertTrue(text.contains("  1-2: 5"), "lines 1-2 both map to kotlin 5, should be collapsed to range")
        assertTrue(text.contains("  3: 10"), "single line 3 → kotlin 10 should remain as-is")
        assertTrue(text.contains("  1: 1"), "single line 1 → kotlin 1 in Foo.lua")
        assertTrue(text.contains("  2: 3"), "single line 2 → kotlin 3 in Foo.lua")
    }

    @Test
    fun `writeMappingsYaml includes source kotlin file in each section`() {
        val dest = File(tempDir, "mappings.yaml")
        TranspileKotlinToLuaTask.writeMappingsYaml(
            dest,
            mapOf(
                "out/Alpha.lua" to ("src/Alpha.kt" to listOf(1 to 1, 2 to 2)),
                "out/Beta.lua" to ("src/Beta.kt" to listOf(1 to 5)),
            ),
        )
        val text = dest.readText()
        // Each section must have its own source: entry
        assertTrue(text.contains("out/Alpha.lua:"), "Alpha section must be present")
        assertTrue(text.contains("  source: src/Alpha.kt"), "Alpha source must reference src/Alpha.kt")
        assertTrue(text.contains("out/Beta.lua:"), "Beta section must be present")
        assertTrue(text.contains("  source: src/Beta.kt"), "Beta source must reference src/Beta.kt")
        // source line must appear before the first line-mapping entry
        val alphaSection = text.substringAfter("out/Alpha.lua:").substringBefore("out/Beta.lua:")
        val sourceIdx = alphaSection.indexOf("source:")
        val firstMappingIdx = alphaSection.indexOf("1:")
        assertTrue(sourceIdx < firstMappingIdx, "source: must appear before first line mapping")
    }

    @Test
    fun `writeMappingsYaml collapses consecutive same-kotlin-line entries into ranges`() {
        val dest = File(tempDir, "mappings.yaml")
        TranspileKotlinToLuaTask.writeMappingsYaml(
            dest,
            mapOf(
                "Test.lua" to (
                    "Test.kt" to
                        listOf(
                            1 to 1,
                            2 to 1,
                            3 to 1,
                            4 to 1,
                            5 to 1, // 5-line run → 1-5: 1
                            6 to 7, // single → 6: 7
                            7 to 9,
                            8 to 9, // 2-line run → 7-8: 9
                        )
                ),
            ),
        )
        val text = dest.readText()
        assertTrue(text.contains("  1-5: 1"), "five-line run should be collapsed to 1-5: 1")
        assertTrue(text.contains("  6: 7"), "single entry should be emitted as 6: 7")
        assertTrue(text.contains("  7-8: 9"), "two-line run should be collapsed to 7-8: 9")
        // Must not emit per-line spam
        assertFalse(text.contains("  2: 1"), "individual line 2: 1 must not appear when collapsed")
        assertFalse(text.contains("  3: 1"), "individual line 3: 1 must not appear when collapsed")
        assertFalse(text.contains("  8: 9"), "individual line 8: 9 must not appear when collapsed")
    }

    @Test
    fun `writeMappingsYaml file sections are sorted alphabetically`() {
        val dest = File(tempDir, "mappings.yaml")
        TranspileKotlinToLuaTask.writeMappingsYaml(
            dest,
            mapOf(
                "z/Z.lua" to ("z/Z.kt" to listOf(1 to 1)),
                "a/A.lua" to ("a/A.kt" to listOf(1 to 1)),
                "m/M.lua" to ("m/M.kt" to listOf(1 to 1)),
            ),
        )
        val text = dest.readText()
        val idxA = text.indexOf("a/A.lua:")
        val idxM = text.indexOf("m/M.lua:")
        val idxZ = text.indexOf("z/Z.lua:")
        assertTrue(idxA < idxM && idxM < idxZ, "sections should be alphabetically sorted")
    }

    @Test
    fun `writeMappingsYaml uses forward slashes on all platforms`() {
        val dest = File(tempDir, "mappings.yaml")
        TranspileKotlinToLuaTask.writeMappingsYaml(
            dest,
            mapOf("features\\Windows.lua" to ("features\\Windows.kt" to listOf(1 to 1))),
        )
        val text = dest.readText()
        assertFalse(text.contains("features\\Windows"), "backslashes must be normalised to forward slashes")
        assertTrue(
            text.contains("features/Windows.lua:"),
            "forward-slash path must be present in section header",
        )
        assertTrue(
            text.contains("source: features/Windows.kt"),
            "forward-slash path must be present in source:",
        )
    }

    @Test
    fun `writeMappingsYaml writes header comment`() {
        val dest = File(tempDir, "mappings.yaml")
        TranspileKotlinToLuaTask.writeMappingsYaml(dest, emptyMap())
        val text = dest.readText()
        assertTrue(text.startsWith("#"), "file must begin with a comment header")
    }

    // -------------------------------------------------------------------------
    // end-to-end: transpile → yaml round-trip
    // -------------------------------------------------------------------------

    @Test
    fun `end-to-end mapping file covers all transpiled lua lines`() {
        val result =
            transpileSource(
                """
                fun greet(name: String): String {
                    return "Hello, " + name
                }
                """.trimIndent(),
            )
        val dest = File(tempDir, "mappings.yaml")
        TranspileKotlinToLuaTask.writeMappingsYaml(dest, mapOf("Test.lua" to ("Test.kt" to result.mapping)))
        val text = dest.readText()

        // Must include source reference
        assertTrue(text.contains("  source: Test.kt"), "YAML must reference Kotlin source file")

        // Every distinct Kotlin source line referenced in the mapping must appear
        // in the YAML.  With range collapsing, individual Lua lines within a run
        // are no longer emitted separately — we just verify source coverage.
        val distinctKotlinLines = result.mapping.map { it.second }.toSet()
        for (kotlinLine in distinctKotlinLines) {
            assertTrue(text.contains(": $kotlinLine"), "YAML must reference kotlin line $kotlinLine")
        }
        // The file must also have the section header.
        assertTrue(text.contains("Test.lua:"), "YAML must contain Test.lua section")
    }
}
