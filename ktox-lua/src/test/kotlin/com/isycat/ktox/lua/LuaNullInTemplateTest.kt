package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A null interpolated into a template reads "null", as Kotlin spells it.
 *
 * EXECUTED, because it failed two ways at once: the `tostring` was dropped for a `String?` (the
 * declared type has its `?` stripped before anyone asks about nullability), so the template
 * concatenated a runtime nil and threw — and where it was kept, lua spelled the value "nil".
 */
class LuaNullInTemplateTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-null-template").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a null String in a template reads null`() {
        assertEquals(
            "v=null",
            probe(
                """
                fun probe(): String {
                    val s: String? = null
                    return "v=${'$'}s"
                }
                """,
            ),
        )
    }

    @Test
    fun `a present String in a template reads its value`() {
        assertEquals(
            "v=hi",
            probe(
                """
                fun probe(): String {
                    val s: String? = "hi"
                    return "v=${'$'}s"
                }
                """,
            ),
        )
    }

    @Test
    fun `a null of another type reads null too`() {
        assertEquals(
            "n=null",
            probe(
                """
                fun probe(): String {
                    val n: Int? = null
                    return "n=${'$'}n"
                }
                """,
            ),
        )
    }

    @Test
    fun `a plain value is untouched`() {
        assertEquals(
            "n=7",
            probe(
                """
                fun probe(): String {
                    val n = 7
                    return "n=${'$'}n"
                }
                """,
            ),
        )
    }
}
