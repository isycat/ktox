package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A SOURCE class whose accessors carry @get:/@set:NativeName, EXECUTED on V8. The use sites called `h.GetHp()` and
 * `h.SetHp(v)` (core resolves them from the annotation) while the class defined neither and skipped the field's
 * initializer: `TypeError: h.GetHp is not a function`. The property keeps its backing field and the class defines
 * the accessors under the annotated names, a bodied getter under its.
 */
class JsNativeAccessorNamesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-native-accessors").toFile()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToJsTranspiler(useV8 = true)
            val js =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val result =
                V8TestEngine.run(
                    listOf("\"use strict\";", "var $ = { Msg: function () {} };", KtoxJsRuntime.all, js, "console.log(String(probe()));", "").joinToString(System.lineSeparator()),
                )
            if (result.exitCode == 0) result.output.trim() else "!! ${result.output.take(500)}\n--- js:\n$js"
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    @Test
    fun `annotated accessors execute`() {
        assertEquals(
            "30|hero|y!",
            probe(
                """
                import com.isycat.ktox.annotations.NativeName

                class Hero {
                    @get:NativeName("GetHp")
                    @set:NativeName("SetHp")
                    var hp: Int = 10

                    @get:NativeName("GetName")
                    val name: String
                        get() = "hero"

                    @get:NativeName("GetLabel")
                    @set:NativeName("SetLabel")
                    var label: String = "x"
                        set(value) {
                            field = value + "!"
                        }
                }

                fun probe(): String {
                    val h = Hero()
                    h.hp += 5
                    h.hp = h.hp * 2
                    h.label = "y"
                    return "" + h.hp + "|" + h.name + "|" + h.label
                }
                """,
            ),
        )
    }

    @Test
    fun `annotated accessors are defined under their names`() {
        val file = File(tempDir, "Names.kt").apply { writeText("""
                import com.isycat.ktox.annotations.NativeName

                class Hero {
                    @get:NativeName("GetHp")
                    @set:NativeName("SetHp")
                    var hp: Int = 10

                    @get:NativeName("GetName")
                    val name: String
                        get() = "hero"

                    @get:NativeName("GetLabel")
                    @set:NativeName("SetLabel")
                    var label: String = "x"
                        set(value) {
                            field = value + "!"
                        }
                }

                fun probe(): String {
                    val h = Hero()
                    h.hp += 5
                    h.hp = h.hp * 2
                    h.label = "y"
                    return "" + h.hp + "|" + h.name + "|" + h.label
                }
""".trimIndent()) }
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val out = try { transpiler.transpile(file, allSourceFiles = listOf(file)) } finally { transpiler.close() }
        kotlin.test.assertTrue(out.contains("GetHp() {") && out.contains("SetHp(value) {") && out.contains("GetName() {") && out.contains("SetLabel(value) {") && out.contains("this.hp = 10;"), "the class must define the annotated accessors:" + System.lineSeparator() + out)
    }

    @Test
    fun `an object's annotated accessors execute`() {
        assertEquals(
            "30|hero|y!",
            probe(
                """
                import com.isycat.ktox.annotations.NativeName

                object Config {
                    @get:NativeName("GetHp")
                    @set:NativeName("SetHp")
                    var hp: Int = 10

                    @get:NativeName("GetName")
                    val name: String
                        get() = "hero"

                    @get:NativeName("GetLabel")
                    @set:NativeName("SetLabel")
                    var label: String = "x"
                        set(value) {
                            field = value + "!"
                        }
                }

                fun probe(): String {
                    Config.hp += 5
                    Config.hp = Config.hp * 2
                    Config.label = "y"
                    return "" + Config.hp + "|" + Config.name + "|" + Config.label
                }
                """,
            ),
        )
    }
}
