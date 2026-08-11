package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/** JS parity for pocket2 KTOX-ISSUES #249 — see the lua `EnumDefaultedPropertyTest`. */
class JsEnumDefaultedPropertyTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-enum-defaulted-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `a defaulted constructor property lands in the sidecar for every entry`() {
        val js =
            transpileSource(
                """
                enum class Layer(
                    val wire: String,
                    val turns: Int = 5,
                    val implemented: Boolean = true,
                ) {
                    SKY("sky"),
                    FLOOR("floor"),
                    ROOM("room", 3),
                    ;
                }
                """,
            )
        assertContains(js, "Layer.__ktox_prop_turns = { [Layer.SKY]: 5, [Layer.FLOOR]: 5, [Layer.ROOM]: 3 };")
        assertContains(
            js,
            "Layer.__ktox_prop_implemented = { [Layer.SKY]: true, [Layer.FLOOR]: true, [Layer.ROOM]: true };",
        )
    }
}
