package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Names Kotlin allows and lua does not, EXECUTED under LuaJ.
 *
 * A local named like one of ktox's own runtime helpers (`val ktox_tostring = 5`) shadowed the global the next
 * string template called ("attempt to call number"); a top-level function or property named with a lua reserved
 * word (`fun end()`) could not be declared at all. Core renames both the way it already renamed reserved locals -
 * and a reference from ANOTHER file follows the declaration, since each file respells by the same rule.
 * Js/CppReservedDeclarationNamesTest run their own targets' words.
 */
class LuaReservedDeclarationNamesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-reserved-declarations").toFile()

    /** Transpiles every file, loads them in order, and calls `probe`. */
    private fun probeFiles(vararg files: Pair<String, String>): String {
        val transpiler = KotlinToLuaTranspiler()
        val written = files.map { (name, src) -> File(tempDir, name).apply { writeText(src.trimIndent()) } }
        val chunks =
            try {
                written.map { transpiler.transpile(it, allSourceFiles = written) }
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            for ((i, lua) in chunks.withIndex()) {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, written[i].name).call()
            }
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message}\n${chunks.joinToString("\n----\n")}" }
    }

    @Test
    fun `a top-level declaration keeps a name only another target reserves`() {
        // `register` is a C++ keyword and `delete` a JS one; lua carries both, and the engine side calls a module's
        // top-level functions by name, so neither renames here.
        val transpiler = KotlinToLuaTranspiler()
        val file = File(tempDir, "Face.kt").apply { writeText("fun register(): Int = 7\n\nfun delete(): Int = 8\n\nfun probe(): Int = register() + delete()\n") }
        val lua = try { transpiler.transpile(file, allSourceFiles = listOf(file)) } finally { transpiler.close() }
        assertEquals(true, lua.contains("function register()") && lua.contains("function delete()") && lua.contains("register() + delete()"), lua)
    }

    @Test
    fun `a ktox-named local and reserved-word top-level declarations load, across files`() {
        assertEquals(
            "[1, 2]|5|3|7|4",
            probeFiles(
                "Defs.kt" to """
                fun end(): Int = 7

                val function: Int = 4
                """,
                "Test.kt" to """
                fun probe(): String {
                    val ktox_tostring = 5
                    val xs = listOf(1, 2)
                    val local = 3
                    return "${'$'}xs|${'$'}ktox_tostring|${'$'}local|${'$'}{end()}|${'$'}function"
                }
                """,
            ),
        )
    }
}
