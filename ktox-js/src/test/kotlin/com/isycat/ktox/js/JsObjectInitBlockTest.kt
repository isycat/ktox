package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * `init { … }` blocks of a plain `object` must RUN — emitted as a generated `__ktoxInit__()`
 * member invoked right after the literal. Dropping them silently shipped objects whose event
 * registrations never happened (the singleton looked fine and did nothing).
 */
class JsObjectInitBlockTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-test").toFile()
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
    fun `object init block emits and is invoked`() {
        val js =
            transpileSource(
                """
                object Cache {
                    private var seeded = false

                    init {
                        seed()
                    }

                    fun seed() {
                        seeded = true
                    }
                }
                """.trimIndent(),
            )
        assertContains(js, "__ktoxInit__()")
        assertContains(js, "Cache.__ktoxInit__();")
        // Object members qualify with the singleton's global name — safe here because
        // __ktoxInit__ is invoked AFTER the const binding exists.
        assertContains(js, "Cache.seed()")
    }

    @Test
    fun `object without init block emits no init member`() {
        val js =
            transpileSource(
                """
                object Plain {
                    fun f() {}
                }
                """.trimIndent(),
            )
        kotlin.test.assertFalse(js.contains("__ktoxInit__"))
    }
}
