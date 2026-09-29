package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * An extension a class declares in its own body is lowered to the member taking its receiver - for a class ktox
 * EMITS. A class on the classpath that ktox emitted nothing for (fixtures.BindingScope, the shape of ktox-dota's layout
 * DSL) declares what something else gives a meaning to: its uses keep the spelling they were written with.
 */
class LuaClasspathMemberExtensionTest {
    @Test
    fun `a use of an extension a classpath class declares in its body keeps its spelling`() {
        val dir = Files.createTempDirectory("ktox-lua-classpath-member-extension").toFile()
        val file =
            File(dir, "Test.kt").apply {
                writeText(
                    """
                    import com.isycat.ktox.lua.fixtures.bindings

                    fun probe(): Int = bindings { "a".bindTo("x") }.bound.size
                    """.trimIndent(),
                )
            }
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        dir.deleteRecursively()
        assertFalse(lua.contains("bindTo__"), "the use is not renamed after a lowering no declaration took:\n$lua")
        assertContains(lua, "bindTo(", message = "the use is a call of the name it was written with:\n$lua")
    }
}
