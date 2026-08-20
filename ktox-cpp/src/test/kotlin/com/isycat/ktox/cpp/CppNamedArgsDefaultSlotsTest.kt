package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Named arguments that SKIP defaulted parameters must keep their declared slots. C++ applies no
 * default at the call site, so an interior skipped slot materializes its declared default inline; a
 * function's trailing skipped slots are dropped (its emitted C++ signature carries `= default`), but
 * a CONSTRUCTOR (no C++ ctor defaults) materializes trailing ones too. Classpath callees whose true
 * default is unknowable value-initialize (`{}`), never the mock's synthetic `null`.
 * (Parity with the lua/js fixes: `Payload("t", name = "n")` had emitted `Payload("t", "n")`.)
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
    fun `named arg skipping interior defaults materializes them inline`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            data class Payload(val token: String, val value: Int = 0, val value2: Int = 0, val name: String = "")

            fun test(): Payload = Payload("t", name = "n")
            """.trimIndent(),
        )
        val cpp = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            cpp.contains("std::make_shared<Payload>(\"t\", 0, 0, \"n\")"),
            "interior skipped slots must inline their defaults:\n$cpp",
        )
    }

    @Test
    fun `constructor materializes trailing defaults too (no C++ ctor defaults)`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            data class Payload(val token: String, val value: Int = 0, val name: String = "")

            fun t1(): Payload = Payload("t", value = 5)
            fun t2(): Payload = Payload("t")
            """.trimIndent(),
        )
        val cpp = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(cpp.contains("std::make_shared<Payload>(\"t\", 5, \"\")"), "trailing ctor default must materialize:\n$cpp")
        assertTrue(cpp.contains("std::make_shared<Payload>(\"t\", 0, \"\")"), "all omitted ctor defaults materialize:\n$cpp")
    }

    @Test
    fun `function calls skipping middle defaults materialize them, dropping trailing`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            fun greet(who: String, punct: String = "!", times: Int = 1): String = who + punct + times

            fun mid(): String = greet("hi", times = 3)
            fun tail(): String = greet("hi")
            """.trimIndent(),
        )
        val cpp = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(cpp.contains("greet(\"hi\", \"!\", 3)"), "skipped middle function defaults inline:\n$cpp")
        // Trailing omitted defaults drop — the emitted C++ function signature supplies them.
        assertTrue(cpp.contains("greet(\"hi\")"), "trailing function defaults drop:\n$cpp")
    }

    @Test
    fun `classpath callee value-initializes a skipped interior default, never std nullopt`() {
        // The symbol index marks the fixture in-program; its real defaults are not in source, so an
        // interior skip must value-initialize (`{}`), NOT emit the mock's synthetic null (std::nullopt).
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            import com.isycat.ktox.cpp.fixtures.AnnouncePayload

            fun test(): AnnouncePayload = AnnouncePayload("t", name = "n")
            """.trimIndent(),
        )
        val cpp =
            transpiler.transpile(
                file,
                symbolIndex =
                    mapOf("com.isycat.ktox.cpp.fixtures.AnnouncePayload" to "fixtures/AnnouncePayload"),
                allSourceFiles = listOf(file),
            )
        assertTrue(cpp.contains("AnnouncePayload(\"t\", {}, {}, \"n\")"), "classpath skip must value-init:\n$cpp")
        assertTrue(!cpp.contains("std::nullopt"), "must never emit the mock's synthetic null:\n$cpp")
    }

    @Test
    fun `materializing a default that references another parameter fails loudly`() {
        // `b = a * 2` cannot be reproduced at a call site that skips b — `a` is out of scope there.
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            fun mk(a: Int, b: Int = a * 2, c: Int = 9): Int = a + b + c

            fun test(): Int = mk(1, c = 3)
            """.trimIndent(),
        )
        assertFailsWith<KtoxUnsupportedException> {
            transpiler.transpile(file, allSourceFiles = listOf(file))
        }
    }
}
