package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * pocket2 KTOX-ISSUES #231: a `::class` literal passed to a `KClass` parameter of a NATIVE
 * (`@NativeName`) member must lower to the class's registered simple-name STRING LITERAL — the
 * native API takes the registered name, and emitting the class reference instead
 * (`p.BLoadLayoutSnippet(UnitCardContents)`) hands the engine a JS class object.
 *
 * The typed overload exists so a class RENAME breaks the call at compile time instead of
 * silently at runtime; it is only sound if it emits EXACTLY what the string form emits.
 */
class JsNativeKClassArgTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-native-kclass-arg-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `class literal to a native KClass parameter emits the simple-name string literal`() {
        val js = transpileSource(
            """
            import js.ExternSnippetPanel

            class UnitCardContents

            fun test(p: ExternSnippetPanel) {
                p.loadLayoutSnippet("UnitCardContents")
                p.loadLayoutSnippet(UnitCardContents::class)
            }
            """.trimIndent(),
        )
        // BOTH forms must emit the identical native call — the typed form IS the string form.
        assertEquals(
            2,
            Regex("""p\.BLoadLayoutSnippet\("UnitCardContents"\);""").findAll(js).count(),
            "typed KClass form must emit exactly what the string form emits, got:\n$js",
        )
        assertFalse(
            js.contains("BLoadLayoutSnippet(UnitCardContents)"),
            "must not feed the class reference into the native API, got:\n$js",
        )
    }

    @Test
    fun `bare implicit-this call to an inherited native KClass parameter lowers the same way`() {
        // The #182 shape combined with #231: inside a class extending the extern, the bare call
        // has no receiver expression — the KClass-literal lowering must still find the inherited
        // member through the implicit-this extern root.
        val js = transpileSource(
            """
            import js.ExternSnippetPanel

            class UnitCardContents

            class CardView : ExternSnippetPanel() {
                fun refresh() {
                    loadLayoutSnippet(UnitCardContents::class)
                }
            }
            """.trimIndent(),
        )
        assertContains(js, """BLoadLayoutSnippet("UnitCardContents")""", false, "got:\n$js")
        assertFalse(
            js.contains("BLoadLayoutSnippet(UnitCardContents)"),
            "must not feed the class reference into the native API, got:\n$js",
        )
    }
}
