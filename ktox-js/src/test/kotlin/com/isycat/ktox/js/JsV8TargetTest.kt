package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for the V8-specific output target.
 *
 * V8-embedded JS files are loaded as inline scripts — no `import`/`require` statements are emitted.
 * Global engine bindings are provided by the embedding at runtime and referenced via
 * `@NativeName` or `@ReplaceReferencesWithLiteral` on the Kotlin side.
 */
class JsV8TargetTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-js-v8-test").toFile()
    }

    private val ENGINE_SKIPS = setOf("com.example.engine.")

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun transpileSource(
        source: String,
        skipPackages: Set<String> = ENGINE_SKIPS,
        envConfig: JsEnvConfig = JsEnvConfig(),
    ): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return KotlinToJsTranspiler(useV8 = true, envConfig = envConfig)
            .use { it.transpile(file, allSourceFiles = listOf(file), skipImportPackages = skipPackages) }
    }

    @Test
    fun `v8 target emits no import statements for engine packages`() {
        val js = transpileSource(
            """
            import com.example.engine.Panel
            
            fun onActivate() {
                val panel = Panel()
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("import "), "V8 target must not emit import statements")
        assertFalse(js.contains("require("), "V8 target must not emit require calls")
    }

    @Test
    fun `v8 target emits no import for nested engine packages`() {
        val js = transpileSource(
            """
            import com.example.engine.ui.Panel
            
            fun setup() {}
            """.trimIndent(),
        )
        assertFalse(js.contains("import "), "V8 target must not emit import statements")
    }

    @Test
    fun `v8 target basic function transpilation works`() {
        val js = transpileSource(
            """
            fun onActivate() {
                val panel = "some_panel"
            }
            """.trimIndent(),
            skipPackages = emptySet(),
        )
        assertContains(
            js,
            """
            function onActivate() {
                const panel = "some_panel";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `v8 target emits no import for kotlin standard library`() {
        val js = transpileSource(
            """
            import kotlin.collections.listOf
            
            fun use() {
                val items = listOf("a", "b")
            }
            """.trimIndent(),
            skipPackages = emptySet(),
        )
        assertFalse(js.contains("import "), "V8 target must not emit import statements for stdlib")
    }

    @Test
    fun `v8 target produces inline script output for class`() {
        val js = transpileSource(
            """
            class PanoramaPanel(val id: String) {
                fun activate() {
                    println(id)
                }
            }
            """.trimIndent(),
            skipPackages = emptySet(),
        )
        assertContains(
            js,
            """
            class PanoramaPanel {
                constructor(id) {
                    this.id = id;
                }
                activate() {
                    console.log(this.id);
                }
                toString() { return "PanoramaPanel"; }
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("import "), "V8 target must not emit import statements")
    }

    @Test
    fun `v8 target println maps to console log by default`() {
        val js = transpileSource(
            """
            fun test() {
                println("hello v8")
            }
            """.trimIndent(),
            skipPackages = emptySet(),
        )
        // V8 target defaults to console.log — Panorama-specific $.Msg is configured by ktox-panorama
        assertContains(js, """console.log("hello v8")""")
        assertFalse(js.contains("println("), "println must be remapped in V8 output")
    }

    @Test
    fun `v8 target safe call uses ternary not optional chaining`() {
        val js = transpileSource(
            """
            fun test(s: String?) {
                val len = s?.length
            }
            """.trimIndent(),
            skipPackages = emptySet(),
        )
        // V8 does not support optional chaining (ES2020)
        assertFalse(js.contains("?."), "V8 must not use optional chaining")
        assertContains(js, "s != null")
    }

    @Test
    fun `JsEnvConfig routes println to custom function`() {
        val panoramaConfig = JsEnvConfig(
            printlnFunctionName = "$.Msg",
            printFunctionName = "$.Msg",
            useOptionalChaining = false,
        )
        val js = transpileSource(
            """
            fun test() {
                println("hello panorama")
                print("no newline")
            }
            """.trimIndent(),
            skipPackages = emptySet(),
            envConfig = panoramaConfig,
        )
        assertContains(js, """$.Msg("hello panorama")""")
        assertContains(js, """$.Msg("no newline")""")
        assertFalse(js.contains("console.log"), "Custom config must override default console.log")
        assertFalse(js.contains("println("), "println must be remapped")
        assertFalse(js.contains("print("), "print must be remapped")
    }

    @Test
    fun `JsEnvConfig with useOptionalChaining emits ES2020 syntax`() {
        val modernConfig = JsEnvConfig(useOptionalChaining = true)
        val js = transpileSource(
            """
            fun test(s: String?) {
                val len = s?.length
            }
            """.trimIndent(),
            skipPackages = emptySet(),
            envConfig = modernConfig,
        )
        assertContains(js, "?.")
        assertFalse(js.contains("s != null"), "Modern config must not emit ternary for safe calls")
    }

    // ── companion lib detection ────────────────────────────────────────────

    @Test
    fun `detectStdlibLibs returns empty set for plain source without sequences`() {
        val transpiler = KotlinToJsTranspiler()
        transpiler.use {
            val file = File(tempDir, "NoPanorama.kt").apply {
                writeText(
                    """
                    fun onActivate() {
                        val x = 1 + 2
                    }
                    """.trimIndent(),
                )
            }
            val parsed = transpiler.parseFile(file)
            val libs = KotlinToJsTranspiler.detectStdlibLibs(listOf(parsed))
            assertFalse(
                "ktox_panorama" in libs,
                "ktox_panorama must not be added by detectStdlibLibs",
            )
            assertFalse(
                "ktox_sequence" in libs,
                "ktox_sequence must not appear without sequence usage",
            )
        }
    }

    @Test
    fun `detectStdlibLibs names no sequence library when sequences are used`() {
        val transpiler = KotlinToJsTranspiler()
        transpiler.use {
            val file = File(tempDir, "WithSeq.kt").apply {
                writeText(
                    """
                    fun test(t: List<Int>): List<Int> = t.asSequence().toList()
                    """.trimIndent(),
                )
            }
            val parsed = transpiler.parseFile(file)
            val libs = KotlinToJsTranspiler.detectStdlibLibs(listOf(parsed))
            assertFalse("ktox_panorama" in libs, "ktox_panorama must not be added by detectStdlibLibs")
            // A sequence is the runtime library's, which every build deploys as it deploys any library's.
            assertFalse("ktox_sequence" in libs, "the hand-written sequence library is no more")
        }
    }
}
