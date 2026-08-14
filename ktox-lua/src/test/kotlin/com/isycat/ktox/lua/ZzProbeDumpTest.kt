package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** TEMPORARY probe — deleted before the audit finishes. */
class ZzProbeDumpTest {
    private val tempDir: File = Files.createTempDirectory("ktox-probe-dump").toFile()
    private val dir =
        File(
            "C:\\Users\\ellac\\AppData\\Local\\Temp\\claude\\D--w-pocket2\\" +
                "55fc3814-e9d2-4813-98d3-08e6180a9f0d\\scratchpad",
        )

    private fun transpile(source: String): String {
        val t = KotlinToLuaTranspiler()
        try {
            val f = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return t.transpile(f, allSourceFiles = listOf(f))
        } finally {
            t.close()
        }
    }

    private fun dump(
        name: String,
        text: String,
    ) {
        dir.mkdirs()
        File(dir, name).writeText(text)
    }

    /** Plain LuaJ, no ktox involved — tells a harness artifact from an emitter defect. */
    @Test
    fun luajSanity() {
        val globals = JsePlatform.standardGlobals()
        val exprs =
            listOf(
                """string.format("%.2f", 3.14159)""",
                """string.format("%5s|", "a")""",
                """string.format("%03d", 7)""",
                """string.format("%d-%s", 5, "x")""",
                """tostring(1.0)""",
                """tostring(1/3)""",
                """tostring(0.1 + 0.2)""",
                """tostring(100000000.0)""",
                """tostring(3.14)""",
                """tostring(2)""",
                """_VERSION""",
                """tostring(pcall(function() return string.format("%s", true) end))""",
                """tostring(("abc"):sub(2, 2))""",
            )
        dump(
            "luaj-sanity.txt",
            exprs.joinToString("\n") { e ->
                val v =
                    runCatching {
                        globals.load("return tostring($e)", "s.lua").call().tojstring()
                    }.getOrElse { "ERROR ${it.message}" }
                "$e  =>  $v"
            } + "\n",
        )
    }

    @Test
    fun dumpRound2() {
        val sources =
            mapOf(
                "identity" to
                    """
                    fun strIdent(): Boolean { val a: String = "ab"; val b: String = "a" + "b"; return a === b }
                    fun strNotIdent(): Boolean { val a: String? = "ab"; val b: String? = null; return a !== b }
                    """.trimIndent(),
                "maplit" to
                    """
                    fun mapIndex(): Int? = mapOf("a" to 1)["a"]
                    fun mapIndexVar(): Int? { val m = mapOf("a" to 1); return m["a"] }
                    """.trimIndent(),
                "concat" to
                    """
                    fun catBool(b: Boolean): String = "x" + b
                    fun catList(xs: List<Int>): String = "x" + xs
                    fun catNull(s: String?): String = "x" + s
                    fun tmplList(xs: List<Int>): String = "x${'$'}xs"
                    fun tmplBool(b: Boolean): String = "x${'$'}b"
                    fun tmplDouble(d: Double): String = "d=${'$'}d"
                    """.trimIndent(),
                "eqvar" to
                    """
                    fun listEq(a: List<Int>, b: List<Int>): Boolean = a == b
                    fun mapEq(a: Map<String, Int>, b: Map<String, Int>): Boolean = a == b
                    fun setEq(a: Set<Int>, b: Set<Int>): Boolean = a == b
                    fun strEq(a: String, b: String): Boolean = a == b
                    fun pairEq(a: Pair<Int, Int>, b: Pair<Int, Int>): Boolean = a == b
                    fun anyEq(a: Any?, b: Any?): Boolean = a == b
                    """.trimIndent(),
                "whensub" to
                    """
                    fun w(x: List<Int>): String = when (x) { listOf(1, 2) -> "hit"; else -> "miss" }
                    fun w2(x: String): String = when (x) { "a" -> "hit"; else -> "miss" }
                    """.trimIndent(),
            )
        dump(
            "dump-round2.lua",
            sources.entries.joinToString("\n\n") { (k, v) ->
                "-- ===== $k =====\n" +
                    runCatching { transpile(v) }.getOrElse { "TRANSPILE ERROR ${it::class.simpleName}: ${it.message}" }
            },
        )
    }
}
