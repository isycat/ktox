package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** TEMPORARY probe — deleted before the audit finishes. */
class ZzProbeFinalTest {
    private val tempDir: File = Files.createTempDirectory("ktox-probe-lua-final").toFile()
    private val dir =
        File(
            "C:\\Users\\ellac\\AppData\\Local\\Temp\\claude\\D--w-pocket2\\" +
                "55fc3814-e9d2-4813-98d3-08e6180a9f0d\\scratchpad",
        )

    private fun transpile(source: String): String {
        val t = KotlinToLuaTranspiler()
        try {
            val f = File(tempDir, "Test.kt").apply { writeText(source) }
            return t.transpile(f, allSourceFiles = listOf(f))
        } finally {
            t.close()
        }
    }

    private val src =
        """
        data class P(val x: Int)

        fun <T> same(a: T, b: T): Boolean = a == b

        fun anyEq(a: Any, b: Any): Boolean = a == b

        fun whenData(p: P): String = when (p) { P(1) -> "hit"; else -> "miss" }

        fun genericCall(): Boolean = same(P(1), P(1))

        fun anyCall(): Boolean = anyEq(P(1), P(1))

        fun directCall(): Boolean = P(1) == P(1)

        fun whenCall(): String = whenData(P(1))

        fun listRemove(): Int {
            val xs = mutableListOf(P(1), P(2))
            xs.remove(P(1))
            return xs.size
        }

        fun listMinus(): Int = (listOf(P(1), P(2)) - P(1)).size
        """.trimIndent()

    @Test
    fun finalRound() {
        dir.mkdirs()
        val lua = runCatching { transpile(src) }.getOrElse { "TRANSPILE ERROR: ${it.message}" }
        File(dir, "zzq-lua-final.lua").writeText(lua)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        val loaded =
            runCatching {
                globals
                    .load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua")
                    .call()
                "loaded"
            }.getOrElse { "LOAD ERROR: ${it.message}" }
        val checks =
            listOf(
                "genericCall()" to "true",
                "anyCall()" to "true",
                "directCall()" to "true",
                "whenCall()" to "hit",
                "listRemove()" to "1",
                "listMinus()" to "1",
            )
        val text =
            loaded + "\n" +
                checks.joinToString("\n") { (e, exp) ->
                    val v =
                        runCatching {
                            globals.load("return tostring($e)", "c.lua").call().tojstring()
                        }.getOrElse { "!!${it.message}" }
                    "$e\t$v\t(kotlin: $exp)"
                }
        File(dir, "zzq-lua-final.txt").writeText(text + "\n")
    }
}
