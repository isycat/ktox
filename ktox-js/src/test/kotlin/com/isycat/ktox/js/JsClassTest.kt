package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class JsClassTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-class-test").toFile()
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
    fun `simple class with constructor params`() {
        val js = transpileSource(
            """
            class Counter(var count: Int = 0) {
                fun increment() { count++ }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class Counter {
                constructor(count = 0) {
                    this.count = count;
                }
                increment() {
                    count++;
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `class with inheritance`() {
        val js = transpileSource(
            """
            open class Animal(val name: String)
            class Dog(name: String) : Animal(name)
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class Animal {
                constructor(name) {
                    this.name = name;
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class Dog extends Animal {
                constructor(name) {
                    super(name);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `interface not emitted at runtime`() {
        val js = transpileSource(
            """
            interface Printable {
                fun print()
            }
            """.trimIndent(),
        )
        assertContains(js, "// interface Printable (not emitted; JS has no interface runtime representation)")
        assertFalse(js.contains("class Printable"), "interfaces must not emit class declarations")
    }

    @Test
    fun `enum class emitted as frozen object`() {
        val js = transpileSource(
            """
            enum class Color {
                RED, GREEN, BLUE
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            const Color = Object.freeze({
                RED: "RED",
                GREEN: "GREEN",
                BLUE: "BLUE",
            });
            """.trimIndent(),
        )
    }

    @Test
    fun `class without constructor params`() {
        val js = transpileSource(
            """
            class Empty
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class Empty {
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `class with body properties and methods`() {
        val js = transpileSource(
            """
            class Person(val name: String) {
                fun greet(): String {
                    return "Hello, " + name
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class Person {
                constructor(name) {
                    this.name = name;
                }
                greet() {
                    return "Hello, " + name;
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `object singleton emitted as frozen object`() {
        val js = transpileSource(
            """
            object Registry {
                val entries = mutableListOf<String>()
            }
            """.trimIndent(),
        )
        assertContains(js, "const Registry = Object.freeze(")
    }
}
