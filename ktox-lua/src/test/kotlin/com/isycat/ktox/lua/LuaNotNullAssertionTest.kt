package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `x!!` on null throws NullPointerException, so a clause naming it takes the failure. ktox_notNull raised a plain
 * string, which only an Exception or Throwable clause takes: `catch (e: NullPointerException)` let it through (the JS
 * backend already threw the type; pocket2's regression check found the difference). Executed under LuaJ; the
 * expected value is the same Kotlin in this JVM. Twins: JsNotNullAssertionTest, CppNotNullAssertionTest.
 */
class LuaNotNullAssertionTest {
    private object Mirror {
        class Box(
            val n: Int,
        )

        fun find(k: Int): Box? = if (k > 0) Box(k) else null

        fun label(s: String?): String =
            try {
                s!!.length.toString()
            } catch (e: NullPointerException) {
                "npe"
            } catch (e: Exception) {
                "other"
            }

        fun count(k: Int): String =
            try {
                find(k)!!.n.toString()
            } catch (e: NullPointerException) {
                "npe"
            }

        fun probe(): String = label(null) + "," + label("abc") + "," + count(0) + "," + count(4)
    }

    @Test
    fun `a failed non-null assertion is a NullPointerException`() {
        val source =
            """
            class Box(val n: Int)

            fun find(k: Int): Box? = if (k > 0) Box(k) else null

            fun label(s: String?): String =
                try {
                    s!!.length.toString()
                } catch (e: NullPointerException) {
                    "npe"
                } catch (e: Exception) {
                    "other"
                }

            fun count(k: Int): String =
                try {
                    find(k)!!.n.toString()
                } catch (e: NullPointerException) {
                    "npe"
                }

            fun probe(): String = label(null) + "," + label("abc") + "," + count(0) + "," + count(4)
            """.trimIndent()
        val dir = Files.createTempDirectory("ktox-lua-not-null").toFile()
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(dir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
                dir.deleteRecursively()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        val got = runCatching { globals.get("probe").call().tojstring() }.getOrElse { "!! ${it.message}" }
        assertEquals(Mirror.probe(), got, lua)
    }
}
