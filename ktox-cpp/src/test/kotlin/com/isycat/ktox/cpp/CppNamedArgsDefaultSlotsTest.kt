package com.isycat.ktox.cpp

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Named arguments that SKIP defaulted parameters must keep their declared slots. C++ cannot skip
 * middle arguments, so each interior skipped slot materializes its declared default expression
 * inline; trailing skipped slots are dropped. (Parity with the lua/js fixes for the same shape:
 * `Payload("t", name = "n")` had emitted `Payload("t", "n")` — a type error at the value slot.)
 */
class CppNamedArgsDefaultSlotsTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @org.junit.Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-namedslots").toFile()
    }

    @org.junit.After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `named arg skipping defaults materializes the skipped defaults inline`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            data class Payload(val token: String, val value: Int = 0, val value2: Int = 0, val name: String = "")

            fun test(): Payload = Payload("t", name = "n")
            """.trimIndent(),
        )
        val cpp = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            cpp.contains("Payload(\"t\", 0, 0, \"n\")"),
            "interior skipped slots must inline their defaults:\n$cpp",
        )
    }

    @Test
    fun `trailing omitted defaults emit no arguments`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            data class Payload(val token: String, val value: Int = 0, val name: String = "")

            fun test(): Payload = Payload("t", value = 5)
            """.trimIndent(),
        )
        val cpp = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            cpp.contains("Payload(\"t\", 5)"),
            "trailing omitted defaults need no argument:\n$cpp",
        )
    }

    @Test
    fun `function calls skipping middle defaults materialize them too`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            fun greet(who: String, punct: String = "!", times: Int = 1): String = who + punct + times

            fun test(): String = greet("hi", times = 3)
            """.trimIndent(),
        )
        val cpp = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            cpp.contains("greet(\"hi\", \"!\", 3)"),
            "skipped middle function defaults must inline:\n$cpp",
        )
    }
}
