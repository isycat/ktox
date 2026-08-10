package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * pocket2 KTOX-ISSUES #231 item 2 (the graft surface): a `::class` literal OUTSIDE the
 * native-KClass-parameter special case lowers to the CLASS REFERENCE — core's shared lowering
 * (ktox targets have no runtime KClass object; `Foo::class` IS the class's global). The JS
 * dispatch only knew the native special case (see [JsNativeKClassArgTest]); everywhere else a
 * class literal fell through to transpileOther and threw KtoxUnsupportedException — which is
 * exactly what killed `graft(View::class, panel)` call sites.
 */
class JsClassLiteralArgumentTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-class-literal-arg-test").toFile()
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
    fun `class literal to a user function lowers to the class reference`() {
        val js = transpileSource(
            """
            class CardView

            fun bindView(cls: Any, panel: Any): Any = cls

            fun test(panel: Any): Any {
                return bindView(CardView::class, panel)
            }
            """.trimIndent(),
        )
        assertContains(js, "bindView(CardView, panel)", false, "got:\n$js")
    }

    @Test
    fun `class literal in value position lowers to the class reference`() {
        val js = transpileSource(
            """
            class CardView

            fun pick(): Any {
                val viewClass = CardView::class
                return viewClass
            }
            """.trimIndent(),
        )
        assertContains(js, "viewClass = CardView;", false, "got:\n$js")
    }
}
