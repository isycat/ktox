package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A builtin receiver's members named without `this` inside an extension EXECUTED under LuaJ. `size` in
 * `fun <T> List<T>.lastItem(): T = this[size - 1]` emitted as a bare global, nil (roshandatingsim's EngineRandom).
 */
class LuaExtensionImplicitReceiverMemberTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-extension-implicit-member").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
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
    }

    @Test
    fun `an extension reads its builtin receiver's members without naming it`() {
        assertProbe(
            """
            fun <T> List<T>.lastItem(): T = this[size - 1]

            fun String.shout(): String = uppercase() + length

            fun <K, V> Map<K, V>.sizeLabel(): String = "n=" + size + (if (isEmpty()) "!" else "")

            fun probe(): String =
                listOf(1, 2, 3).lastItem().toString() + "|" + "ab".shout() + "|" + mapOf(1 to 2).sizeLabel() + "|" +
                    listOf(4, 5).run { size } + "|" + with("xyz") { length }
            """,
            "3|AB2|n=1|2|3",
        )
    }
}
