package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The JS face of [com.isycat.ktox.lua.ExternViewMemberCallTest]: an EXTENSION BINDING is the
 * engine's own method under the engine's name, dispatched on its receiver, and a safe call to an
 * ordinary extension keeps a `false` result through its nil guard.
 */
class JsExtensionBindingCallTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-extension-binding-call").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `an extension binding dispatches on its receiver under the engine's name`() {
        val js =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                interface PureUnit

                interface DotaUnit : PureUnit

                val PureUnit.dota: DotaUnit get() = this as DotaUnit

                val PureUnit.hp: Int get() = this.dota.engineHealth()

                fun PureUnit.mend(amount: Int) {
                    this.dota.engineMend(amount, null)
                }

                fun PureUnit.isWounded(): Boolean = this.dota.engineHealth() < 2

                fun PureUnit?.unhurt(): Boolean = this?.isWounded() == false

                @NativeName("GetHealth")
                private fun DotaUnit.engineHealth(): Int = externalSource()

                @NativeName("Mend")
                private fun DotaUnit.engineMend(
                    amount: Int,
                    source: Any?,
                ): Unit = externalSource()

                fun probe(unit: PureUnit): String {
                    unit.mend(3)
                    return "" + unit.hp + ":" + unit.unhurt()
                }
                """,
            )
        assertFalse(js.contains("DotaUnit_"), "a binding has no free face to call:\n$js")
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "const handle = { hp: 4, GetHealth() { return this.hp; }, Mend(amount, source) { this.hp += amount; } };\n" +
                "console.log(String(probe(handle)));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n$js")
        assertEquals("7:true", result.output.trim(), js)
    }
}
