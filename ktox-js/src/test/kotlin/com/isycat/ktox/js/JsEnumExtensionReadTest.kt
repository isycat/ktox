package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An extension function on an enum reading the entry's `ordinal`, `name` or a constructor property BARE, EXECUTED on
 * V8.
 *
 * Inside `fun Mode.k() = ordinal + 1` the bare name is the receiver's, so it reads the entry. An entry is a bare value
 * here, and its `ordinal`, `name` and constructor properties live in tables keyed by it; a read through `this.` has
 * to know the receiver is an entry to go there. The bare read went out as a field read on the value instead
 * (`self.ordinal`), undefined, and arithmetic on it answered NaN, silently.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class JsEnumExtensionReadTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-enum-extension-read").toFile()

    private enum class Mode { A, B }

    private enum class Tier(
        val weight: Int,
    ) {
        LOW(1),
        HIGH(5),
    }

    private fun Mode.k(x: Int): Int = ordinal + x

    private fun Mode.label(): String = name.lowercase() + "!"

    private fun Tier.scaled(x: Int): Int = weight * x

    private fun Tier.explicit(): Int = this.weight + this.ordinal

    private fun runProbe(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result =
            V8TestEngine.run(
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    js,
                    "console.log(String(probe()));",
                    "",
                ).joinToString(System.lineSeparator()),
            )
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output} // $js"
    }

    @Test
    fun `a bare ordinal in an extension`() {
        assertEquals(
            "" + Mode.A.k(1) + "," + Mode.B.k(1),
            runProbe(
                """
                enum class Mode { A, B }

                fun Mode.k(x: Int): Int = ordinal + x

                fun probe(): String = "" + Mode.A.k(1) + "," + Mode.B.k(1)
                """,
            ),
        )
    }

    @Test
    fun `a bare name in an extension`() {
        assertEquals(
            Mode.A.label() + "," + Mode.B.label(),
            runProbe(
                """
                enum class Mode { A, B }

                fun Mode.label(): String = name.lowercase() + "!"

                fun probe(): String = Mode.A.label() + "," + Mode.B.label()
                """,
            ),
        )
    }

    @Test
    fun `a bare constructor property in an extension`() {
        assertEquals(
            "" + Tier.LOW.scaled(3) + "," + Tier.HIGH.scaled(3),
            runProbe(
                """
                enum class Tier(val weight: Int) {
                    LOW(1),
                    HIGH(5),
                }

                fun Tier.scaled(x: Int): Int = weight * x

                fun probe(): String = "" + Tier.LOW.scaled(3) + "," + Tier.HIGH.scaled(3)
                """,
            ),
        )
    }

    @Test
    fun `an explicit this read in an extension`() {
        assertEquals(
            "" + Tier.LOW.explicit() + "," + Tier.HIGH.explicit(),
            runProbe(
                """
                enum class Tier(val weight: Int) {
                    LOW(1),
                    HIGH(5),
                }

                fun Tier.explicit(): Int = this.weight + this.ordinal

                fun probe(): String = "" + Tier.LOW.explicit() + "," + Tier.HIGH.explicit()
                """,
            ),
        )
    }
}
