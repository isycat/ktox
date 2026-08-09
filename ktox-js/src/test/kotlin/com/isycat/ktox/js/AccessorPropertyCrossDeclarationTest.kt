package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A custom-accessor property reached from ANOTHER declaration, both halves.
 *
 * A `var x get() = … set(v) { … }` emits as `getX()`/`setX(v)` methods, never as an ES6 accessor —
 * which is why ktox-dota's object-view proxy forwards such properties through their accessor
 * methods rather than by name. Read and written from a SIBLING declaration, though:
 *
 *  - the WRITE lowered its callee to `setExpanded` and then died in the extern-member check —
 *    `Member call 'setExpanded' on extern type … resolved to NOTHING`. Loud, so nothing shipped;
 *  - the READ was not lowered at all, so `Obj.expanded` emitted a plain property access against a
 *    method that is the only thing carrying the value. That half is silently undefined.
 *
 * pocket2 KTOX-ISSUES #233. The receiver is an `object` extending a classpath extern, which is what
 * a `@PanoramaView` placed view is.
 */
class AccessorPropertyCrossDeclarationTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-accessor-cross-decl").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private val source =
        """
        import js.ExternPanel

        object ShopWindowView : ExternPanel() {
            private var open: Boolean = false

            var expanded: Boolean
                get() = open
                set(value) {
                    open = value
                    setHasClass("Expanded", value)
                }
        }

        object ShopButton {
            fun toggle() {
                ShopWindowView.expanded = !ShopWindowView.expanded
            }
        }
        """

    @Test
    fun `a cross-declaration WRITE reaches the property's setter`() {
        val js = transpile(source)
        val body = js.substringAfter("toggle()").substringBefore("\n    }")
        assertTrue(
            "setExpanded(" in body,
            "#233: the write must call the accessor method — a bare property write lands on a " +
                "name nothing defines:\n$js",
        )
    }

    @Test
    fun `a cross-declaration READ reaches the property's getter`() {
        val js = transpile(source)
        val body = js.substringAfter("toggle()").substringBefore("\n    }")
        assertTrue(
            "getExpanded()" in body,
            "#233: the read must call the accessor method — `ShopWindowView.expanded` is a plain " +
                "property access against a value only the getter carries, so it is undefined:\n$js",
        )
    }
}
