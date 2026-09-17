package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `x!!` on null throws NullPointerException, so a clause naming it takes the failure — a nullable String and a
 * nullable object alike. Executed on V8; the expected value is the same Kotlin in this JVM. Twins:
 * LuaNotNullAssertionTest, CppNotNullAssertionTest.
 */
class JsNotNullAssertionTest {
    private object Mirror {
        class Box(
            val n: Int,
        )

        fun find(k: Int): Box? = if (k > 0) Box(k) else null

        fun label(s: String?): String =
            try {
                s!!.length.toString()
            } catch (e: NullPointerException) {
                "npe"
            } catch (e: Exception) {
                "other"
            }

        fun count(k: Int): String =
            try {
                find(k)!!.n.toString()
            } catch (e: NullPointerException) {
                "npe"
            }

        fun probe(): String = label(null) + "," + label("abc") + "," + count(0) + "," + count(4)
    }

    @Test
    fun `a failed non-null assertion is a NullPointerException`() {
        val source =
            """
            class Box(val n: Int)

            fun find(k: Int): Box? = if (k > 0) Box(k) else null

            fun label(s: String?): String =
                try {
                    s!!.length.toString()
                } catch (e: NullPointerException) {
                    "npe"
                } catch (e: Exception) {
                    "other"
                }

            fun count(k: Int): String =
                try {
                    find(k)!!.n.toString()
                } catch (e: NullPointerException) {
                    "npe"
                }

            fun probe(): String = label(null) + "," + label("abc") + "," + count(0) + "," + count(4)
            """.trimIndent()
        val dir = Files.createTempDirectory("ktox-js-not-null").toFile()
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(dir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
                dir.deleteRecursively()
            }
        val expected = Mirror.probe()
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "let got;\ntry { got = String(probe()); } catch (e) { got = \"!! \" + e; }\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}\n$js")
    }
}
