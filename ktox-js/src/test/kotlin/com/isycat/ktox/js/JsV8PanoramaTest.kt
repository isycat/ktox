package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for the V8/Panorama-specific output target.
 *
 * Panorama JS files are loaded as inline scripts — no `import`/`require` statements are emitted.
 * Global Dota/Panorama bindings are provided by the V8 engine at runtime and referenced via
 * `@NativeName` or `@ReplaceReferencesWithLiteral` on the Kotlin side.
 */
class JsV8PanoramaTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler(useV8 = true)
        tempDir = Files.createTempDirectory("ktox-js-v8-test").toFile()
    }

    private val DOTA_SKIPS = setOf("com.isycat.dota.panorama.")

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String, skipPackages: Set<String> = DOTA_SKIPS): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file), skipImportPackages = skipPackages)
    }

    @Test
    fun `v8 target emits no import statements for dota packages`() {
        val js = transpileSource(
            """
            import com.isycat.dota.panorama.Panel
            
            fun onActivate() {
                val panel = Panel()
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("import "), "V8 target must not emit import statements")
        assertFalse(js.contains("require("), "V8 target must not emit require calls")
    }

    @Test
    fun `v8 target emits no import for panorama packages`() {
        val js = transpileSource(
            """
            import com.isycat.dota.panorama.ui.Panel
            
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
                    println(id);
                }
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("import "), "V8 target must not emit import statements")
    }
}
