package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A file whose load-time code reads declarations further down it, EXECUTED under LuaJ. Kotlin initializes an object,
 * an enum and a file's top-level properties when they are first reached; Lua runs the file top to bottom, so an object
 * declared above the enum it reads indexed nil at load (roshandatingsim's IoOpening).
 */
class LuaLoadOrderTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-load-order").toFile()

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
    fun `load-time code reads declarations further down the file`() {
        assertProbe(
            """
            object Opening {
                val stage = Stage.START
                val label = Labels.name + ":" + stage.name + ":" + firstStage()
            }

            val DEFAULT_STAGE = Stage.END

            class Hero : Unit2("hero")

            fun firstStage(): String = Stage.values().first().name + Labels.name.length

            object Labels {
                val name = "opening"
            }

            open class Unit2(val kind: String)

            enum class Stage { START, END }

            fun probe(): String = Opening.label + "|" + Stage.END.ordinal + "|" + DEFAULT_STAGE.name + "|" + Hero().kind
            """,
            "opening:START:START7|1|END|hero",
        )
    }
}
