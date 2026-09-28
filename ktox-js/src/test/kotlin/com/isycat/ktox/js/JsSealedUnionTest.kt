package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Sealed value-class unions (#132): the typed replacement for TS `Integer | "item"`.
 * Emission contract — declarations elide, construction and `.value` reads erase to
 * identity (a zero-arg call takes the DEFAULT), and `is` (expression AND when-branch)
 * discriminates by typeof.
 */
class JsSealedUnionTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-sealed-union").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `sealed value-class unions erase and discriminate by typeof`() {
        val js =
            transpileSource(
                """
                sealed interface Status

                @JvmInline
                value class Item(val value: String = "item") : Status

                @JvmInline
                value class Count(val value: Int) : Status

                fun describe(s: Status): String =
                    when (s) {
                        is Item -> "item:" + s.value
                        is Count -> "count:" + (s.value + 1)
                    }

                fun make(n: Int?): Status = if (n != null) Count(n) else Item()
                """,
            )
        // By the underlying value's KIND (core's VALUE_CLASS_KIND): an Int-backed class is the whole-number kind.
        assertContains(js, "ktox_isKind(s, \"string\")", message = "is Item must typeof-discriminate:\n$js")
        assertContains(js, "ktox_isKind(s, \"int\")", message = "is Count must typeof-discriminate:\n$js")
        assertFalse(js.contains("instanceof Item") || js.contains("instanceof Count"),
            "no instanceof may survive on erased values:\n$js")
        assertFalse(js.contains("new Item") || js.contains("new Count"),
            "value-class construction must erase to the raw value:\n$js")
        assertContains(js, "\"item\"", message = "zero-arg construction must take the default:\n$js")
    }
}
