package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * A check against a class the RUNTIME defines - a library class whose class-level `@NativeName` names it ([js.HostEntity],
 * [js.HostUnit]) - asks the runtime's class of that name, the global the prelude binds. Checked by the Kotlin name, the
 * `instanceof` read a name nothing declares (a ReferenceError), and `as?` passed every value through.
 */
class JsNativeClassCheckTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-native-class").toFile()

    private fun assertProbe(
        source: String,
        call: String,
        expected: String,
    ): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + PRELUDE + "\n" + js + "\n" +
                "const got = String($call);\n" +
                "if (got !== \"$expected\") { console.log(\"probe answered \" + got); process.exit(1); }\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}\n$js")
        return js
    }

    @Test
    fun `is, as and filterIsInstance against a runtime class ask the runtime's class of its name`() {
        val js =
            assertProbe(
                """
                import js.HostEntity
                import js.HostUnit

                fun kind(v: Any?): String =
                    when (v) {
                        is HostUnit -> "unit " + v.name()
                        is HostEntity -> "entity " + v.name()
                        else -> "other"
                    }

                fun probe(unit: Any?, entity: Any?, plain: Any?, nothing: Any?): String {
                    val checks =
                        listOf(unit is HostUnit, unit is HostEntity, entity is HostUnit, entity !is HostUnit, plain is HostEntity, nothing is HostEntity)
                    val casts =
                        listOf(unit as? HostUnit, entity as? HostUnit, entity as? HostEntity, plain as? HostEntity, nothing as? HostEntity)
                            .map { it?.name() ?: "-" }
                    val found = listOf(unit, entity, plain, nothing).filterIsInstance<HostEntity>().map { it.name() }
                    return "${'$'}checks ${'$'}casts ${'$'}{kind(unit)} / ${'$'}{kind(entity)} / ${'$'}{kind(plain)} ${'$'}found"
                }
                """,
                "probe(new CHost_Unit(\"axe\"), new CHost_Entity(\"tree\"), {}, null)",
                "[true, true, false, true, false, false] [axe, -, tree, -, -] unit axe / entity tree / other [axe, tree]",
            )
        assertContains(js, "ktox_isNative(unit, \"CHost_Unit\")")
    }

    @Test
    fun `an event payload is a plain record, which no runtime class is asked about`() {
        // A data class's values are literals, and its class-level name is the event's: `as?` answers the value, as it
        // always did (docs/known-limitations.md, `as?` on an extern class).
        assertProbe(
            """
            import js.HostSpawned

            fun probe(plain: Any?): String = "" + ((plain as? HostSpawned) != null)
            """,
            "probe({ id: 1 })",
            "true",
        )
    }

    private companion object {
        val PRELUDE =
            """
            globalThis.CHost_Entity = class { constructor(label) { this.label = label; } GetName() { return this.label; } };
            globalThis.CHost_Unit = class extends CHost_Entity {};
            """.trimIndent()
    }
}
