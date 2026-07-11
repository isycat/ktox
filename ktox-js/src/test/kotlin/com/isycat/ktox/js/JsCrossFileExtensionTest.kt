package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * JS parity for pocket2 KTOX-ISSUES #16: extension-function call sites resolved only within
 * the DECLARING file, so a cross-file call emitted method dispatch (`receiver.fn(...)`) —
 * a runtime TypeError. Extensions now route across every file visible under Kotlin's scoping
 * rules; a name visible on several receiver types disambiguates by the receiver's inferred
 * type and rejects loudly when it can't.
 */
class JsCrossFileExtensionTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-cross-file-ext-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    /** Writes each (name → source) pair and transpiles [mainName] with all files visible. */
    private fun transpile(
        mainName: String,
        files: Map<String, String>,
    ): String {
        val onDisk = files.mapValues { (name, source) -> File(tempDir, name).apply { writeText(source.trimIndent()) } }
        return transpiler.transpile(onDisk.getValue(mainName), allSourceFiles = onDisk.values)
    }

    @Test
    fun `cross-file extension call emits the scoped free call`() {
        val js =
            transpile(
                "Caller.kt",
                mapOf(
                    "StringExtensions.kt" to
                        """
                        fun String.shout(): String = this + "!"
                        """,
                    "Caller.kt" to
                        """
                        fun greet(name: String): String {
                            return name.shout()
                        }
                        """,
                ),
            )
        assertTrue(js.contains("String_N_ext_shout(name)"), "cross-file extension must route to the scoped free call:\n$js")
    }

    @Test
    fun `same name on two receiver types picks by the receiver's inferred type`() {
        val js =
            transpile(
                "Caller.kt",
                mapOf(
                    "IntExtensions.kt" to
                        """
                        fun Int.pretty(): String = "#" + this
                        """,
                    "StringExtensions.kt" to
                        """
                        fun String.pretty(): String = "'" + this + "'"
                        """,
                    "Caller.kt" to
                        """
                        fun label(s: String): String {
                            return s.pretty()
                        }
                        """,
                ),
            )
        assertTrue(js.contains("String_N_ext_pretty(s)"), "typed receiver must pick the matching extension:\n$js")
    }

    @Test
    fun `ambiguous extension on an untypeable receiver rejects loudly`() {
        val error =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    "Caller.kt",
                    mapOf(
                        "IntExtensions.kt" to
                            """
                            fun Int.pretty(): String = "#" + this
                            """,
                        "StringExtensions.kt" to
                            """
                            fun String.pretty(): String = "'" + this + "'"
                            """,
                        "Caller.kt" to
                            """
                            fun label(a: Int, b: Int): String {
                                return (a + b).pretty()
                            }
                            """,
                    ),
                )
            }
        assertTrue("pretty" in (error.message ?: ""), "error names the ambiguous extension: ${error.message}")
    }

    @Test
    fun `JAR-declared extension routes to the bundled scoped function`() {
        // A Maven-distributed ktox library bundles `String_N_ext_compiledShout` in its
        // transpiled JS; the consumer's call site must route there (KTOX-ISSUES #16, jar parity).
        val js =
            transpile(
                "Caller.kt",
                mapOf(
                    "Caller.kt" to
                        """
                        import game.compiledShout

                        fun greet(name: String): String {
                            return name.compiledShout()
                        }
                        """,
                ),
            )
        assertTrue(
            js.contains("String_N_ext_compiledShout(name)"),
            "jar extension call must route to the scoped free function:\n$js",
        )
    }

    @Test
    fun `private extensions in other files stay invisible`() {
        val js =
            transpile(
                "Caller.kt",
                mapOf(
                    "Hidden.kt" to
                        """
                        private fun String.shout(): String = this + "!"
                        """,
                    "Caller.kt" to
                        """
                        class Speaker {
                            fun shout(): String = "hi"
                        }
                        fun greet(s: Speaker): String {
                            return s.shout()
                        }
                        """,
                ),
            )
        assertTrue(js.contains("s.shout()"), "member call must not route to a file-private extension:\n$js")
    }
}
