package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A top-level `val` whose getter the host provides (`external get`, bound by `@get:NativeName("GetWorldMinX")`, as the
 * dota bindings declare the world bounds) reads as a CALL of the host's function: `GetWorldMinX()`. The bare name is
 * the function itself, always truthy and not a number - `worldMinX + 1` added a function. lua pins the same
 * (ExternValGlobalTest).
 */
class JsExternValGlobalTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @BeforeTest
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-extern-val").toFile()
    }

    @AfterTest
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `a top-level extern val global reads as a getter call`() {
        val js =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                @get:NativeName("GetWorldMinX")
                val worldMinX: Float
                    external get

                @get:NativeName("IsServer")
                val isServer: Boolean
                    external get

                fun clampX(x: Float): Float = if (x < worldMinX) worldMinX else x

                fun onThink(): Boolean {
                    if (isServer) {
                        return true
                    }
                    return false
                }
                """,
            )
        assertTrue(js.contains("GetWorldMinX()"), "an extern val read must call its getter:\n$js")
        assertFalse(js.contains(Regex("""GetWorldMinX[^(]|GetWorldMinX$""")), "no bare GetWorldMinX token (a function value):\n$js")
        assertTrue(js.contains("IsServer()"), "an extern val read in a condition must call its getter:\n$js")
        assertFalse(js.contains(Regex("""IsServer[^(]|IsServer$""")), "no bare IsServer token (always truthy):\n$js")
    }
}
