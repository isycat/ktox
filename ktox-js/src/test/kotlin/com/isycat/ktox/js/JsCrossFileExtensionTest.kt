package com.isycat.ktox.js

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
    fun `typealias receiver extensions declare AND route on the EXPANDED base type`() {
        // #127: a lib extension on `typealias VectorWeak = List<Float>` emitted its
        // definition as `VectorWeak_N_ext_*` while consumers (routing through the COMPILED
        // signature, alias erased) called `List_N_ext_*` - an undefined function at runtime.
        // Both faces must key on the alias EXPANSION.
        val js =
            transpile(
                "Caller.kt",
                mapOf(
                    "Vec.kt" to
                        """
                        typealias Vec = List<Float>

                        fun Vec.distanceSquared2d(other: Vec): Float {
                            val dx = this[0] - other[0]
                            val dy = this[1] - other[1]
                            return dx * dx + dy * dy
                        }
                        """,
                    "Caller.kt" to
                        """
                        fun far(a: List<Float>, b: List<Float>): Boolean {
                            return a.distanceSquared2d(b) > 100f
                        }
                        """,
                ),
            )
        assertTrue(
            js.contains("List_N_ext_distanceSquared2d(a, b)"),
            "#127: the call site must use the alias-EXPANDED face:\n$js",
        )
        assertTrue(
            !js.contains("VectorWeak_N_ext_") && !js.contains("Vec_N_ext_"),
            "#127: no alias-named face may survive anywhere:\n$js",
        )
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
    fun `an extension reached by single-name import routes across the package boundary`() {
        // Package-crossing is the whole of this: the same declaration called from the same package
        // routes, so the case looked covered. Reached by the `import pkg.helper` a different package
        // needs, the call emitted method dispatch on a receiver that has no such method.
        val js =
            transpile(
                "Caller.kt",
                mapOf(
                    "Helpers.kt" to
                        """
                        package com.example.util

                        class Node

                        fun Node.describe(): String = "node"
                        """,
                    "Caller.kt" to
                        """
                        package com.example.app

                        import com.example.util.Node
                        import com.example.util.describe

                        fun label(n: Node): String {
                            return n.describe()
                        }
                        """,
                ),
            )
        assertTrue(js.contains("Node_N_ext_describe(n)"), "imported extension must route to its free face:\n$js")
    }

    @Test
    fun `ambiguous extension on a receiver only the frontend can type routes by its choice`() {
        // No name-based rule types `a + b`; the frontend does, and its choice rides on the call
        // (CALL_EXTENSION_RECEIVER_BASE). This used to reject loudly — the honest answer while
        // nothing could type the receiver, and a wrong one now that something can.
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
                        fun label(a: Int, b: Int): String {
                            return (a + b).pretty()
                        }
                        """,
                ),
            )
        assertTrue(js.contains("return Int_N_ext_pretty((((a + b) | 0)));"), "the frontend's receiver type picks the extension:\n$js")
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
