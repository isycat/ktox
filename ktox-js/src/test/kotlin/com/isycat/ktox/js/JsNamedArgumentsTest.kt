package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

class JsNamedArgumentsTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-named-args-test").toFile()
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
    fun `Named arguments are rearranged to correct order`() {
        val js = transpileSource(
            """
            fun foo(a: Int, b: Int, c: Int) {}

            fun test() {
                foo(c = 3, a = 1, b = 2)
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test() {
                foo(1, 2, 3);
            }
            """.trimIndent(),
            message = "Should reorder named args: $js",
        )
    }

    @Test
    fun `Constructor named arguments are rearranged`() {
        val js = transpileSource(
            """
            class Person(val name: String, val age: Int)

            fun test() {
                val p = Person(age = 25, name = "Bob")
            }
            """.trimIndent(),
        )
        // Person("Bob", 25) — name first, age second (matches declaration order)
        assertContains(
            js,
            """
            function test() {
                const p = new Person("Bob", 25);
            }
            """.trimIndent(),
            message = "Should reorder constructor named args: $js",
        )
    }

    @Test
    fun `Positional arguments are passed through unchanged`() {
        val js = transpileSource(
            """
            fun bar(x: Int, y: Int) {}

            fun test() {
                bar(10, 20)
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test() {
                bar(10, 20);
            }
            """.trimIndent(),
            message = "Positional args should be unchanged: $js",
        )
    }
}
