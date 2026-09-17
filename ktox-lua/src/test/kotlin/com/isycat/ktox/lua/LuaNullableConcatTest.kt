package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * String concatenation with a NULLABLE operand, and with an operand whose rendering binds looser than `..`,
 * EXECUTED under LuaJ.
 *
 * Kotlin's `"" + h` prints `null` for a null `h`, and so does a template. Lua's `..` takes strings and numbers only:
 * a nil operand is a runtime error, and an operand rendered with `and`/`or` or a comparison is split by the
 * grammar, since `..` binds tighter than all of them.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaNullableConcatTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-nullable-concat").toFile()

    private class V(val v: Int)

    private fun pick(b: Boolean): V? = if (b) V(5) else null

    private fun none(): Int? = null

    private fun noText(): String? = null

    private fun flag(b: Boolean): Boolean = b

    private fun text(s: String): String? = s

    private fun runProbe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message}\n\n$lua" }
    }

    // A shared helper prelude; each case adds only its own probe body.
    private val helpers =
        """
        class V(val v: Int)

        fun pick(b: Boolean): V? = if (b) V(5) else null

        fun none(): Int? = null

        fun noText(): String? = null

        fun flag(b: Boolean): Boolean = b

        fun text(s: String): String? = s
        """.trimIndent()

    private fun probe(body: String): String = runProbe(helpers + "\n\nfun probe(): String {\n" + body + "\n}\n")

    @Test
    fun `a null operand prints null`() {
        val h = none()
        assertEquals("" + h, probe("val h = none()\nreturn \"\" + h"))
    }

    @Test
    fun `a null operand between two strings prints null`() {
        val h = none()
        assertEquals("a" + h + "b", probe("val h = none()\nreturn \"a\" + h + \"b\""))
    }

    @Test
    fun `a safe-call operand prints its value or null`() {
        assertEquals(
            "x" + pick(true)?.v + "|" + "x" + pick(false)?.v,
            probe("return \"x\" + pick(true)?.v + \"|\" + \"x\" + pick(false)?.v"),
        )
    }

    @Test
    fun `a safe-call on a local prints its value or null`() {
        val m = pick(false)
        val n = pick(true)
        assertEquals(
            "x" + m?.v + "|" + n?.v + "y",
            probe("val m = pick(false)\nval n = pick(true)\nreturn \"x\" + m?.v + \"|\" + n?.v + \"y\""),
        )
    }

    @Test
    fun `a safe-call on a String local keeps the text before it`() {
        val s = text("ab")
        assertEquals("x" + s?.length + "y", probe("val s = text(\"ab\")\nreturn \"x\" + s?.length + \"y\""))
    }

    @Test
    fun `a safe-call on a local in a template prints its value or null`() {
        val m = pick(false)
        assertEquals("[${m?.v}]", probe("val m = pick(false)\nreturn \"[\${m?.v}]\""))
    }

    private class H(val h: Int?)

    @Test
    fun `a null property prints null`() {
        assertEquals(
            "x" + H(null).h + "|" + H(4).h,
            runProbe(
                """
                class H(val h: Int?)

                fun probe(): String = "x" + H(null).h + "|" + H(4).h
                """,
            ),
        )
    }

    @Test
    fun `a null String on the left prints null`() {
        val s = noText()
        assertEquals(s + "x", probe("val s = noText()\nreturn s + \"x\""))
    }

    @Test
    fun `a null in a template prints null`() {
        val h = none()
        assertEquals("[$h]", probe("val h = none()\nreturn \"[\$h]\""))
    }

    @Test
    fun `a null safe-call in a template prints null`() {
        assertEquals("[${pick(false)?.v}]", probe("return \"[\${pick(false)?.v}]\""))
    }

    @Test
    fun `toString of a null prints null`() {
        val h = none()
        assertEquals(h.toString() + "!", probe("val h = none()\nreturn h.toString() + \"!\""))
    }

    @Test
    fun `an elvis operand is concatenated whole`() {
        val h = none()
        assertEquals("x" + (h ?: 3) + "y", probe("val h = none()\nreturn \"x\" + (h ?: 3) + \"y\""))
    }

    @Test
    fun `an elvis in a template is concatenated whole`() {
        val s = noText()
        assertEquals("[${s ?: "d"}]", probe("val s = noText()\nreturn \"[\${s ?: \"d\"}]\""))
    }

    @Test
    fun `an if operand is concatenated whole`() {
        assertEquals(
            "x" + (if (flag(false)) 1 else 2) + "y",
            probe("return \"x\" + (if (flag(false)) 1 else 2) + \"y\""),
        )
    }

    @Test
    fun `a String if in a template is concatenated whole`() {
        assertEquals(
            "[${if (flag(false)) "a" else "b"}]",
            probe("return \"[\${if (flag(false)) \"a\" else \"b\"}]\""),
        )
    }

    @Test
    fun `a comparison operand prints its Boolean`() {
        assertEquals("x" + (1 < 2) + "y", probe("return \"x\" + (1 < 2) + \"y\""))
    }
}
