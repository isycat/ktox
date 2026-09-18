package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.toolchain.ZigToolchain
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A rule core writes into TWO files still compiles when both reach one translation unit.
 *
 * A shared rule ([com.isycat.ktox.core.KtoxSharedRules]) is synthesized into every file that needs it, and a C++
 * header is included, not loaded once: two headers that each carry the rule put two definitions of the same function
 * in front of the compiler, which is an error no single-file test would ever show.
 */
class CppSharedRuleTwiceTest {
    @Test
    fun `two headers that both carry a shared rule build together`() {
        val dir = Files.createTempDirectory("ktox-cpp-shared-rule").toFile()
        try {
            val transpiler = KotlinToCppTranspiler()
            val headers =
                try {
                    listOf("First", "Second").map { name ->
                        val kt =
                            File(dir, "$name.kt").apply {
                                writeText(
                                    """
                                    fun ${name.lowercase()}Order(a: Int, b: Int): Int = a.compareTo(b)
                                    """.trimIndent(),
                                )
                            }
                        name to transpiler.transpile(kt, allSourceFiles = listOf(kt))
                    }
                } finally {
                    transpiler.close()
                }
            headers.forEach { (name, cpp) -> File(dir, "$name.hpp").writeText(cpp) }
            val runtime =
                javaClass.getResourceAsStream("/ktox-lib.hpp")
                    ?: error("ktox-lib.hpp is not on the test classpath")
            runtime.use { File(dir, "ktox-lib.hpp").writeBytes(it.readBytes()) }
            val main =
                File(dir, "main.cpp").apply {
                    writeText(
                        """
                        |#include <iostream>
                        |#include "First.hpp"
                        |#include "Second.hpp"
                        |int main() {
                        |    std::cout << firstOrder(1, 3) << "," << secondOrder(3, 1);
                        |    return 0;
                        |}
                        |
                        """.trimMargin(),
                    )
                }
            val tc = CppExecutionHarness.toolchain
            val exe = ZigToolchain.programFile(dir, "twice")
            val (code, log) = tc.run(tc.compileCommand(main, dir, exe, "c++20"), dir, timeoutSeconds = 900)
            assertEquals(0, code, "two headers carrying the same shared rule did not compile:\n$log")
            val (runCode, out) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 60)
            assertEquals("" + 1.compareTo(3) + "," + 3.compareTo(1), out.trim(), "exit $runCode")
        } finally {
            dir.deleteRecursively()
        }
    }
}
