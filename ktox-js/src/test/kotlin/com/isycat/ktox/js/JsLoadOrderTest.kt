package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A file whose load-time code reads declarations further down it, EXECUTED on V8. Kotlin initializes an object, an
 * enum and a file's top-level properties when they are first reached; a script runs top to bottom, and a class read
 * before its declaration is a ReferenceError. The Lua twin indexed nil at load (roshandatingsim's IoOpening).
 */
class JsLoadOrderTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-load-order").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script = "\"use strict\";\n" + KtoxJsRuntime.all + "\n" + js + "\nconsole.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        assertEquals(expected, result.output.trim(), "probe() on V8:\n$js")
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
