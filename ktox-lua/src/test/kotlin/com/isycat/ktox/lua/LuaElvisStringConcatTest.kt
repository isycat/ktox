package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An ELVIS whose value is a String concatenates, EXECUTED under LuaJ.
 *
 * Kotlin spells both addition and concatenation `+`; lua spells concatenation `..` and `+` is arithmetic, so the
 * emitter has to know which one a `+` is. It asked the frontend for every shape it could not name syntactically -
 * an `if`, a `when`, a member call - EXCEPT a binary expression, where it only ever looked for a `+` chain and
 * answered "not a String" for everything else. So `(name ?: "-") + count` went out as lua arithmetic and threw
 * "attempt to perform arithmetic on a string value" on ordinary Kotlin. A string literal on the RIGHT hid it,
 * which is why it went unnoticed.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaElvisStringConcatTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-elvis-concat").toFile()

    private fun probe(body: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val source = "fun probe(): String {\n" + body.trimIndent() + "\n}\n"
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message}" }
    }

    @Test
    fun `an elvis answering a String concatenates with a number`() {
        val missing: String? = null
        val there: String? = "yes"
        val n = 2
        assertEquals(
            (missing ?: "-") + n + ((there ?: "-") + n),
            probe(
                """
                val missing: String? = null
                val there: String? = "yes"
                val n = 2
                return (missing ?: "-") + n + ((there ?: "-") + n)
                """,
            ),
        )
    }

    @Test
    fun `an elvis answering a String concatenates with a boolean`() {
        val missing: String? = null
        val flag = true
        assertEquals(
            (missing ?: "-") + flag,
            probe(
                """
                val missing: String? = null
                val flag = true
                return (missing ?: "-") + flag
                """,
            ),
        )
    }

    @Test
    fun `an elvis on the RIGHT of a plus concatenates too`() {
        val missing: String? = null
        val n = 7
        assertEquals(
            n.toString() + (missing ?: "-"),
            probe(
                """
                val missing: String? = null
                val n = 7
                return n.toString() + (missing ?: "-")
                """,
            ),
        )
    }

    @Test
    fun `an elvis inside a lambda over a list of pairs concatenates`() {
        val entries = listOf<Pair<String?, Int>>("a" to 1, null to 2)
        assertEquals(
            entries.joinToString { (it.first ?: "-") + it.second },
            probe(
                """
                val entries = listOf<Pair<String?, Int>>("a" to 1, null to 2)
                return entries.joinToString { (it.first ?: "-") + it.second }
                """,
            ),
        )
    }
}
