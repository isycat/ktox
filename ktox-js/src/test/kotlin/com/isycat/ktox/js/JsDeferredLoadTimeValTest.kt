package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The panorama face of LuaDeferredLoadTimeValTest: a companion's and an object's val holding class
 * references, in a script that runs BEFORE the script declaring those classes (panorama orders scripts only by `extends`).
 * A class declared later in the page is out of reach until its script runs: evaluated where it was written, the reference
 * threw a ReferenceError as the page loaded. Core initializes such a val on its first read, as Kotlin does.
 */
class JsDeferredLoadTimeValTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-deferred-vals").toFile()

    @AfterTest
    fun cleanUp() {
        tempDir.deleteRecursively()
    }

    private val movesSource =
        """
        package demo

        class PsychUp(val name: String) {
            fun count(): Int = SHARPENERS.size

            fun copies(kind: Any): Boolean = SHARPENERS.contains(kind)

            companion object {
                val SHARPENERS = listOf(Focus::class, Cheer::class, Laser::class)
                val LIMIT = 3
            }
        }

        object Registry {
            val kinds = listOf(Cheer::class, Laser::class)

            fun size(): Int = kinds.size
        }

        fun report(): String {
            val p = PsychUp("up")
            return "" + p.count() + "," + p.copies(Cheer::class) + "," + Registry.size() + "," + PsychUp.SHARPENERS.size +
                "," + PsychUp.LIMIT
        }
        """

    private val conditionsSource =
        """
        package demo

        open class Focus

        class Cheer : Focus()

        class Laser : Focus()
        """

    @Test
    fun `class references a script holds load before the classes it names and still read every class`() {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val (moves, conditions) =
            try {
                val files =
                    mapOf("Moves.kt" to movesSource, "Conditions.kt" to conditionsSource)
                        .mapValues { (name, source) -> File(tempDir, name).apply { writeText(source.trimIndent()) } }
                transpiler.transpile(files.getValue("Moves.kt"), allSourceFiles = files.values) to
                    transpiler.transpile(files.getValue("Conditions.kt"), allSourceFiles = files.values)
            } finally {
                transpiler.close()
            }
        val result =
            V8TestEngine.run(
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    moves,
                    conditions,
                    // And the public NAMES, as hand-written panorama code reads them.
                    "console.log(report() + \"|\" + PsychUp.SHARPENERS.length + \",\" + Registry.kinds.length);",
                    "",
                )
                    .joinToString(System.lineSeparator()),
            )
        assertEquals("3,true,2,3,3|3,2", result.output.trim(), "exit ${result.exitCode}; moves:\n$moves")
    }
}
