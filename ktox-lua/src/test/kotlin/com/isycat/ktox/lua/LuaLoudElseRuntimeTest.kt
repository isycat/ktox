package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The `else` core writes for an answered else-less `when` names the subject in its message, and the written read
 * is a node the frontend never typed. Lua's `..` takes a string or a number only, so a sealed class's instance — a
 * table — must ride through `ktox_tostring` as the emitter's own else once printed it, and the branch must raise
 * Kotlin's NoWhenBranchMatchedException, not lua's "attempt to concatenate a table value". No valid Kotlin
 * reaches an exhaustive when's else, so the corpus cannot execute it: this calls the emitted function with a
 * value no branch takes.
 */
class LuaLoudElseRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-loud-else").toFile()

    @Test
    fun `a sealed class subject no branch takes raises NoWhenBranchMatched with the subject printed`() {
        val source =
            """
            sealed class Shape
            class Circle(val r: Int) : Shape()
            class Square(val side: Int) : Shape()

            fun area(shape: Shape): Int =
                when (shape) {
                    is Circle -> shape.r * 3
                    is Square -> shape.side * shape.side
                }

            fun probe(): Int = area(Circle(4)) + area(Square(2))
            """
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Shapes.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        globals.load("require = function() end", "stub.lua").call()
        globals.load(lua, "Shapes.lua").call()
        val probe =
            """
            local ok, err = pcall(area, {})
            if ok then return "answered" end
            if type(err) ~= "table" then return "raw: " .. tostring(err) end
            return tostring(err.__ktox_exception) .. "|" .. tostring(err.message)
            """
        val raised = globals.load(probe, "probe.lua").call().tojstring()
        assertTrue(
            raised.startsWith("NoWhenBranchMatchedException|NoWhenBranchMatched: "),
            "the else raises Kotlin's exception with the subject printed, got: $raised\n$lua",
        )
        assertEquals("16", globals.load("return tostring(probe())", "probe-value.lua").call().tojstring())
        assertTrue("ktox_tostring(shape)" in lua, "the subject prints through ktox_tostring:\n$lua")
    }
}
