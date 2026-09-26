package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A compound assignment or a `++`/`--` through a SAFE call, EXECUTED on V8.
 *
 * The twin of LuaSafeTargetCompoundTest: JS wrote `(h != null ? h.hp : null) = …`, an invalid assignment target,
 * so the module did not parse. Core lowers the statement into `?.let`, the shape every target renders.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsSafeTargetCompoundTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-safe-target").toFile()

    private fun probeFile(source: String): String {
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
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output}\n$js"
    }

    private class H(var hp: Int)

    private class Tank {
        var stored: Int = 0
        var hp: Int
            get() = stored
            set(value) {
                stored = value
            }
    }

    @Test
    fun `a safe compound assignment and a safe step act once, skip a null, and answer as Kotlin does`() {
        var picks = 0
        val shared = H(10)
        fun pick(): H? {
            picks += 1
            return shared
        }
        val h: H? = H(5)
        val none: H? = null
        h?.hp++
        none?.hp++
        h?.hp += 10
        none?.hp += 10
        val old = h?.hp++
        val missing = none?.hp++
        pick()?.hp++
        pick()?.hp += 2
        val edge: H? = H(Int.MAX_VALUE)
        edge?.hp++
        val t: Tank? = Tank()
        t?.hp += 5
        val tOld = t?.hp++
        val tNone: Tank? = null
        tNone?.hp += 5
        assertEquals(
            "${h?.hp}|${none?.hp}|$old|$missing|${shared.hp}|$picks|${edge?.hp}|${t?.hp}|$tOld|${tNone?.hp}",
            probeFile(
                """
                class H(var hp: Int)

                class Tank {
                    var stored: Int = 0
                    var hp: Int
                        get() = stored
                        set(value) {
                            stored = value
                        }
                }

                var picks = 0
                val shared = H(10)

                fun pick(): H? {
                    picks += 1
                    return shared
                }

                fun probe(): String {
                    val h: H? = H(5)
                    val none: H? = null
                    h?.hp++
                    none?.hp++
                    h?.hp += 10
                    none?.hp += 10
                    val old = h?.hp++
                    val missing = none?.hp++
                    pick()?.hp++
                    pick()?.hp += 2
                    val edge: H? = H(Int.MAX_VALUE)
                    edge?.hp++
                    val t: Tank? = Tank()
                    t?.hp += 5
                    val tOld = t?.hp++
                    val tNone: Tank? = null
                    tNone?.hp += 5
                    return "${'$'}{h?.hp}|${'$'}{none?.hp}|${'$'}old|${'$'}missing|${'$'}{shared.hp}|${'$'}picks|${'$'}{edge?.hp}|${'$'}{t?.hp}|${'$'}tOld|${'$'}{tNone?.hp}"
                }
                """,
            ),
        )
    }
}
