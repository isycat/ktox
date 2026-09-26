package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * The lua face of CppSmartCastNullableTest: a nullable reference smart-cast to non-null, read where the non-null value is wanted, EXECUTED under LuaJ. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class LuaSmartCastNullableTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-smart-cast-nullable").toFile()

    private fun probe(source: String): String =
        runCatching {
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
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    private fun label(x: String?): String = if (x == null) "-" else x

    private fun ifExpressionProbe(): String = label(null) + "|" + label("v")

    private fun orDash(x: String?): String {
        if (x == null) return "-"
        return x
    }

    private fun returnProbe(): String = orDash(null) + "|" + orDash("v")

    private fun sizeOf(x: String?): Int = if (x != null) x.length else -1

    private fun memberProbe(): String = "" + sizeOf(null) + "|" + sizeOf("abc")

    private fun tagged(x: Int?): String = if (x != null) "n" + x else "none"

    private fun concatProbe(): String = tagged(null) + "|" + tagged(4)

    private class Box(val v: Int)

    private fun read(b: Box?): Int = if (b != null) b.v else -1

    private fun pointerProbe(): String = "" + read(null) + "|" + read(Box(3))

    @Test
    fun `the else branch of an if expression reads the narrowed value`() {
        assertEquals(
            ifExpressionProbe(),
            probe(
                """
                fun label(x: String?): String = if (x == null) "-" else x

                fun probe(): String = label(null) + "|" + label("v")
                """,
            ),
        )
    }

    @Test
    fun `a return after a null check reads the narrowed value`() {
        assertEquals(
            returnProbe(),
            probe(
                """
                fun orDash(x: String?): String {
                    if (x == null) return "-"
                    return x
                }

                fun probe(): String = orDash(null) + "|" + orDash("v")
                """,
            ),
        )
    }

    @Test
    fun `a member read after a null check reads the narrowed value`() {
        assertEquals(
            memberProbe(),
            probe(
                """
                fun sizeOf(x: String?): Int = if (x != null) x.length else -1

                fun probe(): String = "" + sizeOf(null) + "|" + sizeOf("abc")
                """,
            ),
        )
    }

    @Test
    fun `a concatenation after a null check reads the narrowed value`() {
        assertEquals(
            concatProbe(),
            probe(
                """
                fun tagged(x: Int?): String = if (x != null) "n" + x else "none"

                fun probe(): String = tagged(null) + "|" + tagged(4)
                """,
            ),
        )
    }

    @Test
    fun `a narrowed class reference is read as it is`() {
        assertEquals(
            pointerProbe(),
            probe(
                """
                class Box(val v: Int)

                fun read(b: Box?): Int = if (b != null) b.v else -1

                fun probe(): String = "" + read(null) + "|" + read(Box(3))
                """,
            ),
        )
    }
}
