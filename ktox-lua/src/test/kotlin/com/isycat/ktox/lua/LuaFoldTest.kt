package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The fold and reduce family EXECUTED under LuaJ, over a list and over a string's characters, with operations whose
 * answers depend on the order of their parameters. The JS twin refused most of the family, `String.fold` among them,
 * and handed a list's `reduceRight` operation the accumulator where the element belongs.
 */
class LuaFoldTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-fold").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        // The emitted file opens with `require("ktox-lib")`; the lib is already in these globals.
        globals.load("require = function() end", "stub.lua").call()
        val actual =
            runCatching {
                globals.load(lua, "Test.lua").call()
                globals.load("return tostring(probe())", "probe.lua").call().tojstring()
            }.getOrElse { "!! ${it.message}" }
        assertEquals(expected, actual, "probe() under LuaJ:\n$lua")
    }

    @Test
    fun `a list folds and reduces in Kotlin's parameter order`() {
        assertProbe(
            """
            fun probe(): String {
                val xs = listOf("a", "b", "c")
                val none = emptyList<String>()
                return listOf(
                    xs.fold("") { acc, e -> acc + e },
                    xs.foldIndexed("") { i, acc, e -> acc + i + e },
                    xs.foldRight("") { e, acc -> acc + e },
                    xs.foldRightIndexed("") { i, e, acc -> acc + e + i },
                    xs.runningFold("") { acc, e -> acc + e }.joinToString(","),
                    xs.runningFoldIndexed("") { i, acc, e -> acc + i + e }.joinToString(","),
                    xs.scan("") { acc, e -> acc + e }.joinToString(","),
                    xs.scanIndexed("") { i, acc, e -> acc + i + e }.joinToString(","),
                    xs.reduce { acc, e -> acc + e },
                    xs.reduceIndexed { i, acc, e -> acc + i + e },
                    xs.reduceRight { e, acc -> acc + e },
                    xs.reduceRightIndexed { i, e, acc -> acc + e + i },
                    none.reduceOrNull { acc, e -> acc + e } ?: "none",
                    none.reduceIndexedOrNull { i, acc, e -> acc + i + e } ?: "none",
                    none.reduceRightOrNull { e, acc -> acc + e } ?: "none",
                    none.reduceRightIndexedOrNull { i, e, acc -> acc + e + i } ?: "none",
                    xs.runningReduce { acc, e -> acc + e }.joinToString(","),
                    xs.runningReduceIndexed { i, acc, e -> acc + i + e }.joinToString(","),
                    none.runningReduce { acc, e -> acc + e }.size,
                ).joinToString("|")
            }
            """,
            "abc|0a1b2c|cba|c2b1a0|,a,ab,abc|,0a,0a1b,0a1b2c|,a,ab,abc|,0a,0a1b,0a1b2c|abc|a1b2c|cba|cb1a0|" +
                "none|none|none|none|a,ab,abc|a,a1b,a1b2c|0",
        )
    }

    @Test
    fun `a string folds and reduces over its characters`() {
        assertProbe(
            """
            fun probe(): String {
                val hash = "quest_7".fold(7) { h, c -> (h * 31 + c.code) % 100003 }
                val indexed = "abc".foldIndexed("") { i, acc, c -> acc + i + c }
                val right = "abc".foldRight("") { c, acc -> acc + c }
                val rightIndexed = "abc".foldRightIndexed("") { i, c, acc -> acc + c + i }
                val running = "ab".runningFold("") { acc, c -> acc + c }.joinToString(",")
                val scanned = "ab".scan("") { acc, c -> acc + c }.joinToString(",")
                val max = "acb".reduce { acc, c -> if (c > acc) c else acc }
                val lastAt = "acb".reduceIndexed { i, acc, c -> if (i == 2) c else acc }
                val min = "bca".reduceRight { c, acc -> if (c < acc) c else acc }
                val runningMax = "acb".runningReduce { acc, c -> if (c > acc) c else acc }.joinToString("")
                return listOf(hash, indexed, right, rightIndexed, running, scanned, max, lastAt, min, runningMax)
                    .joinToString("|")
            }
            """,
            "52048|0a1b2c|cba|c2b1a0|,a,ab|,a,ab|c|b|a|acc",
        )
    }
}
