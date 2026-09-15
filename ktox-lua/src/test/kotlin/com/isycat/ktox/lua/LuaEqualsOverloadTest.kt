package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `==` calls `equals(other: Any?)`, the override every class inherits, and nothing else, EXECUTED under LuaJ. A member
 * `fun equals(other: Word)` is an overload that only an explicit `a.equals(b)` reaches. Core counted any member named
 * `equals` as structural equality, so it emitted a structural comparer for such a class and routed its `==` sites
 * through it: a comparer whose table walk answers `true` for two records with equal fields, where Kotlin compares
 * identity.
 */
class LuaEqualsOverloadTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-equals-overload").toFile()

    /** Runs `probe()` and answers the emitted Lua. */
    private fun assertProbe(
        source: String,
        expected: String,
    ): String {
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
        return lua
    }

    @Test
    fun `an equals overload is not the equals that == calls`() {
        val lua = assertProbe(EQUALS_OVERLOAD_SOURCE, "false,true,true,false|true,true")
        assertFalse("Word.__ktox_eq" in lua, "a class that only overloads equals compares by identity:\n$lua")
        assertTrue("Tag.__ktox_eq" in lua, "a class that overrides equals keeps its structural comparer:\n$lua")
    }

    private companion object {
        const val EQUALS_OVERLOAD_SOURCE = """
            class Word(val s: String) {
                fun equals(other: Word): Boolean = other.s == s
            }

            class Tag(val s: String) {
                override fun equals(other: Any?): Boolean = other is Tag && other.s == s
            }

            fun probe(): String {
                val a = Word("hi")
                val b = Word("hi")
                val words = listOf(a)
                val tags = listOf(Tag("x"))
                return "" + (a == b) + "," + (a != b) + "," + a.equals(b) + "," + words.contains(b) +
                    "|" + (Tag("x") == Tag("x")) + "," + tags.contains(Tag("x"))
            }
            """
    }
}
