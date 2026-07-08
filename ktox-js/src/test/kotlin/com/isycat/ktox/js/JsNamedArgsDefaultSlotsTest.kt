package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Named arguments that SKIP defaulted parameters must keep their declared slots — interior omitted
 * slots become `undefined` so the JS default parameter value applies. Covers source-defined classes
 * AND classes consumed from a jar (resolved via Kotlin reflection metadata, not java reflection's
 * `argN`). The real-world shape: `Announcement(token, name = bossToken)` from a shared-module jar
 * emitted `new Announcement(token, bossToken)`, landing the name in the `value` slot.
 */
class JsNamedArgsDefaultSlotsTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-namedslots").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `named arg skipping defaults keeps its slot for a source-defined class`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            data class Payload(val token: String, val value: Int = 0, val value2: Int = 0, val name: String = "")

            fun test(): Payload = Payload("t", name = "n")
            """.trimIndent(),
        )
        val js = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            js.contains("Payload(\"t\", undefined, undefined, \"n\")"),
            "skipped defaulted slots must be explicit undefineds:\n$js",
        )
    }

    @Test
    fun `named arg skipping defaults keeps its slot for a jar-classpath class`() {
        // symbolIndex marks the fixture as in-program (a sibling module's jar bundles its js), so
        // it constructs normally — parameter names/defaults must come from Kotlin metadata.
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            import com.isycat.ktox.js.fixtures.AnnouncePayload

            fun test(): AnnouncePayload = AnnouncePayload("t", name = "n")
            """.trimIndent(),
        )
        val js =
            transpiler.transpile(
                file,
                symbolIndex =
                    mapOf("com.isycat.ktox.js.fixtures.AnnouncePayload" to "fixtures/AnnouncePayload"),
                allSourceFiles = listOf(file),
            )
        assertTrue(
            js.contains("AnnouncePayload(\"t\", undefined, undefined, \"n\")"),
            "jar-classpath callee params must resolve via Kotlin metadata:\n$js",
        )
    }

    @Test
    fun `trailing omitted defaults emit no placeholder arguments`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            data class Payload(val token: String, val value: Int = 0, val name: String = "")

            fun test(): Payload = Payload("t", value = 5)
            """.trimIndent(),
        )
        val js = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            js.contains("Payload(\"t\", 5)"),
            "trailing omitted defaults need no argument at all:\n$js",
        )
    }

    @Test
    fun `trailing lambda after an omitted interior default keeps the lambda in its own slot`() {
        // foo(0) { } with a defaulted MIDDLE param must emit foo(0, undefined, () => ...),
        // never foo(0, () => ...) — the lambda must not collapse into the defaulted slot.
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            fun foo(a: Int, b: Int = 1, block: () -> Unit) { block() }

            fun test() = foo(0) { }
            """.trimIndent(),
        )
        val js = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(
            js.contains("foo(0, undefined,"),
            "the interior defaulted slot must survive as undefined so the lambda keeps its slot:\n$js",
        )
    }
}
