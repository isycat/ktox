package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `this` inside a value-position `when` or `if` in an EXTENSION function, EXECUTED under LuaJ.
 *
 * The JS twin (JsExtensionThisValueTest) is where `when (this)` in a value position lost the receiver; this pins the
 * same shapes here, where a value `when` is a closure over the `self` parameter.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaExtensionThisValueTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-extension-this").toFile()

    private enum class Mode { A, B }

    private fun Mode.describe(): String {
        val k =
            when (this) {
                Mode.A -> "a"
                Mode.B -> "b"
            }
        return k + "!"
    }

    private open class Shape

    private class Box(
        val side: Int,
    ) : Shape()

    private fun Shape.area(): Int =
        when (this) {
            is Box -> side * side
            else -> 0
        }

    private fun Mode.flag(): String {
        val f = if (this == Mode.A) "first" else "second"
        return f
    }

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
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    @Test
    fun `a when on this in an enum extension`() {
        assertEquals(
            Mode.A.describe() + "," + Mode.B.describe(),
            runProbe(
                """
                enum class Mode { A, B }

                fun Mode.describe(): String {
                    val k =
                        when (this) {
                            Mode.A -> "a"
                            Mode.B -> "b"
                        }
                    return k + "!"
                }

                fun probe(): String = Mode.A.describe() + "," + Mode.B.describe()
                """,
            ),
        )
    }

    @Test
    fun `a when on this in a class extension's expression body`() {
        assertEquals(
            "" + Box(3).area() + "," + Shape().area(),
            runProbe(
                """
                open class Shape

                class Box(val side: Int) : Shape()

                fun Shape.area(): Int =
                    when (this) {
                        is Box -> side * side
                        else -> 0
                    }

                fun probe(): String = "" + Box(3).area() + "," + Shape().area()
                """,
            ),
        )
    }

    @Test
    fun `an if on this in an enum extension`() {
        assertEquals(
            Mode.A.flag() + "," + Mode.B.flag(),
            runProbe(
                """
                enum class Mode { A, B }

                fun Mode.flag(): String {
                    val f = if (this == Mode.A) "first" else "second"
                    return f
                }

                fun probe(): String = Mode.A.flag() + "," + Mode.B.flag()
                """,
            ),
        )
    }
}
