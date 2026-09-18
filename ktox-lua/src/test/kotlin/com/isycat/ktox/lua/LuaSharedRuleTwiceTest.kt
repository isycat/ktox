package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A rule core writes into TWO modules still works when both are loaded.
 *
 * A shared rule ([com.isycat.ktox.core.KtoxSharedRules]) is synthesized into every file that needs it, so two modules
 * that both compare numbers each carry a definition of it. lua loads a module once and the definitions are the same
 * text, so the second is a harmless redefinition - but that is a claim worth executing rather than assuming, since
 * C++ (whose headers are included, not loaded) needed a guard for exactly this.
 */
class LuaSharedRuleTwiceTest {
    @Test
    fun `two modules that both carry a shared rule load and answer`() {
        val dir = Files.createTempDirectory("ktox-lua-shared-rule").toFile()
        val transpiler = KotlinToLuaTranspiler()
        val modules =
            try {
                listOf("First", "Second").map { name ->
                    val kt =
                        File(dir, "$name.kt").apply {
                            writeText("fun ${name.lowercase()}Order(a: Int, b: Int): Int = a.compareTo(b)\n")
                        }
                    transpiler.transpile(kt, allSourceFiles = listOf(kt))
                }
            } finally {
                transpiler.close()
                dir.deleteRecursively()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        modules.forEachIndexed { index, lua ->
            val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
            globals.load(body, "Module$index.lua").call()
        }
        assertEquals(
            "" + 1.compareTo(3) + "," + 3.compareTo(1),
            globals.get("firstOrder").call(org.luaj.vm2.LuaValue.valueOf(1), org.luaj.vm2.LuaValue.valueOf(3)).tojstring() +
                "," + globals.get("secondOrder").call(org.luaj.vm2.LuaValue.valueOf(3), org.luaj.vm2.LuaValue.valueOf(1)).tojstring(),
        )
    }
}
