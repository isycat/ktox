package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class JsNativeNameTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-nativename-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `NativeName on function renames call sites`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("GameUI_ActivateGameUI")
            fun activateGameUI() {}

            fun use() {
                activateGameUI()
            }
            """.trimIndent(),
        )
        // The call site should use the native name.
        assertContains(js, "GameUI_ActivateGameUI()")
    }

    @Test
    fun `NativeName on external function renames call sites`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("GameUI_ActivateGameUI")
            external fun activateGameUI()

            fun use() {
                activateGameUI()
            }
            """.trimIndent(),
        )
        // The call site should use the native name.
        assertContains(js, "GameUI_ActivateGameUI()")
    }

    @Test
    fun `NativeName renames function declaration`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("nativeGetHealth")
            fun getHealth(): Int {
                return 100
            }
            """.trimIndent(),
        )
        // The declaration uses the native name.
        assertContains(js, "function nativeGetHealth()")
    }

    @Test
    fun `NativeName on class renames the class`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("CDOTABaseNPC")
            class Hero(val health: Int)
            """.trimIndent(),
        )
        assertContains(js, "class CDOTABaseNPC {")
        assertFalse(js.contains("class Hero"), "Original class name must not appear")
    }

    @Test
    fun `ReplaceReferencesWithLiteral suppresses declaration and replaces references`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral

            @ReplaceReferencesWithLiteral("GameEvents.Subscribe")
            val gameEventsSubscribe: Any = TODO()

            fun use() {
                val fn = gameEventsSubscribe
            }
            """.trimIndent(),
        )
        // Reference should be inlined as the literal value.
        assertContains(js, "GameEvents.Subscribe")
        // The `const gameEventsSubscribe = ...` declaration should NOT appear.
        assertFalse(js.contains("const gameEventsSubscribe"), "Declaration must be suppressed")
    }
}
