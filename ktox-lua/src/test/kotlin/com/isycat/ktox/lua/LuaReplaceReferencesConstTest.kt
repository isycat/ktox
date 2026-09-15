package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `@ReplaceReferencesWithLiteral` EXECUTED under LuaJ with its value spelled as a `const val`, a template of one, or a
 * literal with escapes, which is all an annotation argument may be. Only the argument's first literal piece was read:
 * a constant answered nothing, so no reference was replaced and each one read an undefined global (roshandatingsim's
 * `@ReplaceReferencesWithLiteral(QUESTKIT_CLIENT_READY)` event key reached the engine as nil), and an escape cut the
 * value short.
 */
class LuaReplaceReferencesConstTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-replace-references-const").toFile()

    @Test
    fun `a replaced reference answers the constant its annotation names`() {
        val transpiler = KotlinToLuaTranspiler()
        val emitted =
            try {
                val files =
                    listOf(
                        File(tempDir, "Events.kt").apply {
                            writeText(
                                """
                                package quest

                                const val CLIENT_READY = "questkit_client_ready"
                                """.trimIndent(),
                            )
                        },
                        File(tempDir, "Keys.kt").apply {
                            writeText(
                                """
                                package shared

                                import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
                                import com.isycat.ktox.annotations.externalSource
                                import quest.CLIENT_READY

                                @ReplaceReferencesWithLiteral(CLIENT_READY)
                                val READY: String = externalSource()

                                @ReplaceReferencesWithLiteral("${'$'}{CLIENT_READY}_ack")
                                val ACK: String = externalSource()

                                @ReplaceReferencesWithLiteral("say \"hi\"")
                                val QUOTED: String = externalSource()

                                fun probe(): String = READY + "|" + READY.length + "|" + ACK + "|" + QUOTED
                                """.trimIndent(),
                            )
                        },
                    )
                files.map { it.nameWithoutExtension to transpiler.transpile(it, allSourceFiles = files) }
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        // The emitted files open with `require`s; everything they need is already in these globals.
        globals.load("require = function() end", "stub.lua").call()
        val actual =
            runCatching {
                emitted.forEach { (name, lua) -> globals.load(lua, "$name.lua").call() }
                globals.load("return tostring(probe())", "probe.lua").call().tojstring()
            }.getOrElse { "!! ${it.message}" }
        assertEquals(
            "questkit_client_ready|21|questkit_client_ready_ack|say \"hi\"",
            actual,
            "probe() under LuaJ:\n" + emitted.joinToString("\n") { it.second },
        )
    }
}
