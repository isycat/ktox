package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * An extension a class declares in its own body is lowered to the member taking its receiver - for a class ktox
 * EMITS. A class on the classpath that ktox emitted nothing for (fixtures.BindingScope, the shape of ktox-dota's layout
 * DSL) declares what something else gives a meaning to: its uses keep the spelling they were written with.
 *
 * Lowering them renamed `Label() bind ::title` under ktox-dota's view transpiler, which then met a `::title` it had
 * never been shown - 12 of its tests, found by its suite and by nothing here.
 */
class JsClasspathMemberExtensionTest {
    @Test
    fun `a use of an extension a classpath class declares in its body keeps its spelling`() {
        val dir = Files.createTempDirectory("ktox-js-classpath-member-extension").toFile()
        val file =
            File(dir, "Test.kt").apply {
                writeText(
                    """
                    import com.isycat.ktox.js.fixtures.bindings

                    fun probe(): Int = bindings { "a".bindTo("x") }.bound.size
                    """.trimIndent(),
                )
            }
        val js =
            KotlinToJsTranspiler().use { transpiler ->
                transpiler.transpile(file, allSourceFiles = listOf(file))
            }
        dir.deleteRecursively()
        assertFalse(js.contains("bindTo__"), "the use is not renamed after a lowering no declaration took:\n$js")
        assertContains(js, "bindTo(", message = "the use is a call of the name it was written with:\n$js")
    }
}
