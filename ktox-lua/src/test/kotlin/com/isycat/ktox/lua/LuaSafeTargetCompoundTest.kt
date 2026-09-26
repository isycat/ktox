package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A compound assignment or a `++`/`--` through a SAFE call, EXECUTED under LuaJ.
 *
 * `h?.hp += 5` and `h?.hp++` are Kotlin: the receiver evaluated once, nothing happening when it is null, a step's
 * value `Int?`. Every target wrote the read form of the safe call where an assignment target was wanted, which did
 * not load here (a syntax error). Core lowers the statement into `?.let`, the shape every target renders, with the
 * original statement inside it - so the Int wrap and a read step's value travel along. Js/CppSafeTargetCompoundTest
 * run the same shapes.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaSafeTargetCompoundTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-safe-target").toFile()

    private fun probeFile(source: String): String {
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
        }.getOrElse { "!! ${it.message}\n$lua" }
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
