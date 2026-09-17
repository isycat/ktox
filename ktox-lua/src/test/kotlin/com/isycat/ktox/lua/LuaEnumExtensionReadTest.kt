package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An extension function on an enum reading the entry's `ordinal`, `name` or a constructor property BARE, EXECUTED under
 * LuaJ.
 *
 * The JS twin (JsEnumExtensionReadTest) is where the bare read lost the entry; core spells it `this.x`, typed with
 * the receiver, for every target, so this pins the same shapes here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaEnumExtensionReadTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-enum-extension-read").toFile()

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
