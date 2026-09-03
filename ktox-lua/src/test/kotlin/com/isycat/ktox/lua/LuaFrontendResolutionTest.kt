package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Where a spelling-based rule and Kotlin's scoping disagree, Kotlin's scoping wins. Executed
 * under LuaJ, because both failures were silent: a property read back off the instance it was
 * initializing (nil), and a member call routed into a same-named extension's free face.
 */
class LuaFrontendResolutionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-frontend-resolution").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a property initializer and an init block read the constructor parameter that shadows the member`() {
        assertEquals(
            "s1 s1!",
            probe(
                """
                class Step(id: String) {
                    var id: String = id
                        internal set

                    var echo = ""

                    init {
                        echo = id + "!"
                    }
                }

                fun probe(): String {
                    val s = Step("s1")
                    return s.id + " " + s.echo
                }
                """,
            ),
        )
    }

    @Test
    fun `a member call never routes to a same-named extension`() {
        assertEquals(
            "scope:x ext:x",
            probe(
                """
                class Scope {
                    fun label(what: String): String = "scope:" + what
                }

                class Step(val scope: Scope)

                fun Step.label(what: String): String = scope.label(what) + " ext:" + what

                fun probe(): String = Step(Scope()).label("x")
                """,
            ),
        )
    }
}
