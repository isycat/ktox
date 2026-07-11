package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * pocket2 KTOX-ISSUES #70 (C++ parity with the JS #69 fix): Kotlin allows the `_` placeholder to
 * REPEAT in one lambda parameter list and destructuring, but C++ rejects duplicate parameter
 * names and duplicate structured-binding identifiers ("redeclaration of '_'"). Later
 * placeholders uniquify positionally (`_, __1, __2`).
 */
class CppUnderscoreParamTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-underscore-param").toFile()
    }

    @After fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(src: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(src.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `repeated underscore lambda params uniquify positionally`() {
        val cpp =
            transpile(
                """
                fun listen(cb: (String, Int, Boolean) -> Unit) {}

                fun f() {
                    listen { _, _, _ -> }
                }
                """,
            )
        assertContains(cpp, "_, auto __1, auto __2")
    }

    @Test
    fun `repeated underscore destructuring entries uniquify positionally`() {
        val cpp =
            transpile(
                """
                fun f(pairs: Map<String, Int>) {
                    for ((_, _) in pairs) {
                    }
                }
                """,
            )
        assertContains(cpp, "[_, __1]")
    }
}
