package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Constructing a CLASSPATH-ONLY Kotlin data class (a types-jar value shape, e.g. an engine-event
 * payload like DotaLinkClicked) must render as an OBJECT LITERAL — the class definition never
 * reaches the emitted program, so `new X(...)` would throw a ReferenceError at runtime.
 */
class JsExternalDataLiteralTest {
    private fun transpile(source: String): String {
        val tempDir = Files.createTempDirectory("ktox-js-ext-data-test").toFile()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source) }
            return KotlinToJsTranspiler(useV8 = true)
                .use { it.transpile(file, allSourceFiles = listOf(file)) }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `positional construction renders an object literal keyed by param names`() {
        val js =
            transpile(
                """
                import com.isycat.ktox.js.fixtures.LinkPayload

                fun fire(send: (Any) -> Unit) {
                    send(LinkPayload("item_x", true, 1))
                }
                """.trimIndent(),
            )
        assertTrue(js.contains("{ link: \"item_x\", nav: true, shop: 1 }"), "object literal expected:\n$js")
        assertFalse(js.contains("new LinkPayload"), "the class must never be constructed:\n$js")
    }

    @Test
    fun `named arguments map to their parameter's key in argument order`() {
        val js =
            transpile(
                """
                import com.isycat.ktox.js.fixtures.LinkPayload

                fun fire(send: (Any) -> Unit) {
                    send(LinkPayload(shop = 2, link = "y", nav = false))
                }
                """.trimIndent(),
            )
        assertTrue(js.contains("{ shop: 2, link: \"y\", nav: false }"), "named args must keep their keys:\n$js")
    }

    @Test
    fun `an index-known classpath class constructs normally`() {
        // A sibling module's jar bundles its transpiled output; the symbol index knows the FQN, so
        // the class IS in the program and ordinary construction stands.
        val tempDir = Files.createTempDirectory("ktox-js-ext-data-indexed").toFile()
        try {
            val file =
                File(tempDir, "Indexed.kt").apply {
                    writeText(
                        """
                        import com.isycat.ktox.js.fixtures.LinkPayload

                        fun fire(send: (Any) -> Unit) {
                            send(LinkPayload("item_x", true, 1))
                        }
                        """.trimIndent(),
                    )
                }
            val js =
                KotlinToJsTranspiler(useV8 = true).use {
                    it.transpile(
                        file,
                        symbolIndex = mapOf("com.isycat.ktox.js.fixtures.LinkPayload" to "fixtures/LinkPayload"),
                        allSourceFiles = listOf(file),
                    )
                }
            assertTrue(js.contains("new LinkPayload(\"item_x\", true, 1)"), "index-known classes construct normally:\n$js")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `source-defined data classes keep ordinary constructor emission`() {
        val js =
            transpile(
                """
                data class Local(val a: Int, val b: String)

                fun make(): Local = Local(1, "x")
                """.trimIndent(),
            )
        assertTrue(js.contains("new Local(1, \"x\")"), "source classes ARE emitted — construct normally:\n$js")
    }
}
