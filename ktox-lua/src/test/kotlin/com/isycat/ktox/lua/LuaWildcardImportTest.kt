package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * A wildcard import loads what it brings in, EXECUTED under LuaJ.
 *
 * `import pkg.*` names no file, and the require emission skipped it outright - so a module reached only through the
 * wildcard was never required, and its function was a nil global at the call unless some other file had loaded it.
 * Core stamps each wildcard import with the top-level declarations of that package the file references, as the
 * frontend bound them (WILDCARD_IMPORT_TARGETS); lua requires each declaring module, as the same import written out
 * one name at a time would.
 */
class LuaWildcardImportTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-wildcard-import").toFile()

    @Test
    fun `a wildcard import requires the modules of the declarations it brings in`() {
        val transpiler = KotlinToLuaTranspiler()
        val util =
            File(tempDir, "pkg/Util.kt").apply {
                parentFile.mkdirs()
                writeText(
                    """
                    package pkg

                    fun helper(): Int = 7

                    class Box(val n: Int)
                    """.trimIndent(),
                )
            }
        val other =
            File(tempDir, "pkg/Other.kt").apply {
                writeText(
                    """
                    package pkg

                    fun unused(): Int = 0
                    """.trimIndent(),
                )
            }
        val test =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    import pkg.*

                    fun probe(): String = "" + helper() + "|" + Box(3).n
                    """.trimIndent(),
                )
            }
        val all = listOf(util, other, test)
        val (utilLua, testLua) =
            try {
                transpiler.transpile(util, allSourceFiles = all) to transpiler.transpile(test, allSourceFiles = all)
            } finally {
                transpiler.close()
            }
        assertContains(testLua, "ktox_require(\"pkg/Util\")", message = "the module the wildcard reaches is required:\n$testLua")
        assertEquals(false, testLua.contains("pkg/Other"), "a module the file never touches is not required:\n$testLua")
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        for ((name, lua) in listOf("Util.lua" to utilLua, "Test.lua" to testLua)) {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") || it.startsWith("ktox_require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, name).call()
        }
        assertEquals("7|3", globals.get("probe").call().tojstring())
    }
}
