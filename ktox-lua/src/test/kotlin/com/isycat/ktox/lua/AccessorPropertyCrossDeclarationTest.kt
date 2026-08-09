package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The lua half of pocket2 KTOX-ISSUES #233 — the decision is core's, so both targets carry it.
 *
 * A `var x get() = … set(v) { … }` emits as `getX()`/`setX(v)`. Read or written from a SIBLING
 * declaration whose receiver extends a classpath extern, the write lowered to `setX` and then died
 * in the extern-member check (`resolved to NOTHING`) because nothing on the classpath root carries
 * that name — the accessor is SOURCE. The read half is the silent one: a plain field access against
 * a value only the getter holds.
 */
class AccessorPropertyCrossDeclarationTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-accessor-cross-decl").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private val source =
        """
        object ShopWindowView : RenamedNPC {
            override val unitName: String get() = "shop"

            private var open: Boolean = false

            var expanded: Boolean
                get() = open
                set(value) {
                    open = value
                }
        }

        object ShopButton {
            fun toggle() {
                ShopWindowView.expanded = !ShopWindowView.expanded
            }
        }
        """

    @Test
    fun `both halves of a cross-declaration accessor property reach their accessors`() {
        val lua = transpile(source)
        val body = lua.substringAfter("function ShopButton.toggle()").substringBefore("\nend")
        assertTrue(
            "setExpanded(" in body,
            "#233: the write must call the setter accessor:" + "\n" + lua,
        )
        assertTrue(
            "getExpanded(" in body,
            "#233: the read must call the getter accessor — a bare field read is nil:" + "\n" + lua,
        )
    }
}
