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
                    this.count = ((this.count + 1) | 0);
                }
                toString() { return "Counter"; }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `custom exception class extends the JS Error, and typed catches match it`() {
        // Kotlin stdlib exception bases have no JS runtime class — `extends Exception`
        // threw "Exception is not defined" AT SCRIPT LOAD, killing the whole file
        // (pocket2 shared/errors.js). Both faces map to the platform Error: the class
        // header and the multi-catch instanceof discrimination.
        val js = transpileSource(
            """
            open class PocketError(override val message: String) : Exception(message)
            class PlayerError(message: String, val playerId: Int) : PocketError(message)

            fun guard(block: () -> Unit): String {
                try {
                    block()
                } catch (e: PlayerError) {
                    return e.message
                } catch (e: Exception) {
                    return "other"
                }
                return "ok"
            }
            """.trimIndent(),
        )
        assertContains(js, "class PocketError extends Error", message = "stdlib base must map to Error:\n$js")
        assertContains(js, "class PlayerError extends PocketError", message = "custom base stays itself:\n$js")
        assertContains(js, "__e instanceof PlayerError", message = "typed clause keeps the custom class:\n$js")
        assertContains(
            js,
            "ktox_exception_matches(__e, \"Exception\")",
            message = "an Exception clause TYPE-MATCHES now; `instanceof Error` was the same test for every " +
                "Kotlin type, so the first clause took whatever was thrown:\n$js",
        )
        assertFalse(
            js.contains("extends Exception") || js.contains("instanceof Exception"),
            "Exception has no JS runtime class:\n$js",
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
                toString() { return "Animal"; }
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
                toString() { return "Dog"; }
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
                RED, GREEN, BLUE;

                companion object {
                    fun first(): Color = Color.RED
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            const Color = {
                RED: "RED",
                GREEN: "GREEN",
                BLUE: "BLUE",
                values: function() { return [Color.RED, Color.GREEN, Color.BLUE]; },
                valueOf: function(name) { for (const e of Color.values()) { if (Color.__ktox_name[e] === name) return e; } throw ktox_exception("IllegalArgumentException", "No enum constant Color." + name, { IllegalArgumentException: true, RuntimeException: true, Exception: true, Throwable: true }); },
                first() {
                    return Color.RED;
                },
            };
            Color.__ktox_ordinal = { [Color.RED]: 0, [Color.GREEN]: 1, [Color.BLUE]: 2 };
            Color.__ktox_name = { [Color.RED]: "RED", [Color.GREEN]: "GREEN", [Color.BLUE]: "BLUE" };
            Object.freeze(Color);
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
                toString() { return "Empty"; }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `val x = x reads the member, not the local being declared`() {
        // The `val tag` does not shadow the `tag` in its own initializer — that reads the member (this.tag).
        val js = transpileSource(
            """
            class Holder {
                val tag = "member"
                fun describe(): String {
                    val tag = tag
                    return tag
                }
            }
            """.trimIndent(),
        )
        assertContains(js, "const tag = this.tag;")
    }

    @Test
    fun `a local function shadows a member property of the same name`() {
        // A local `fun tag()` shadows the member `val tag`, so the bare call must resolve to the local
        // function, not `this.tag()` (which would call a String).
        val js = transpileSource(
            """
            class Holder {
                val tag = "member"
                fun run(): String {
                    fun tag(): String { return "local" }
                    return tag()
                }
            }
            """.trimIndent(),
        )
        assertContains(js, "return tag();")
    }

    @Test
    fun `body property referenced in a method is this-qualified`() {
        // A bare reference to a class body property inside a method must become `this.prop` — a bare
        // identifier would be a ReferenceError at runtime.
        val js = transpileSource(
            """
            class Holder {
                val potato = "potato"
                fun describe(): String {
                    return "got " + potato
                }
            }
            """.trimIndent(),
        )
        assertContains(js, "this.potato")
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
                    return "Hello, " + this.name;
                }
                toString() { return "Person"; }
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
        // Frozen AFTER the literal binds, not around it: __ktoxInit__ and every deferred property
        // initializer WRITE to the object, and a freeze around the literal refuses those writes.
        assertContains(js, "const Registry = {")
        assertContains(js, "Object.freeze(Registry);")
        assertFalse(js.contains("const Registry = { {"), "must not emit double-nested blocks")
    }

    @Test
    fun `object with const properties emits key-value pairs`() {
        val js = transpileSource(
            """
            object AddonInfo {
                const val NAME = "ktoxtest"
                const val VERSION = "1.0.0"
            }
            """.trimIndent(),
        )
        val expected = """
            const AddonInfo = {
                NAME: "ktoxtest",
                VERSION: "1.0.0",
                toString() { return "AddonInfo"; },
            };
            Object.freeze(AddonInfo);
        """.trimIndent().trim()
        assertContains(js.trimIndent().trim(), expected)
        assertFalse(js.contains("static NAME"), "object properties must not use static keyword")
    }

    @Test
    fun `object with function emits method shorthand`() {
        val js = transpileSource(
            """
            object Greeter {
                fun greet(): String = "hello"
            }
            """.trimIndent(),
        )
        val expected = """
            const Greeter = {
                greet() {
                    return "hello";
                },
                toString() { return "Greeter"; },
            };
            Object.freeze(Greeter);
        """.trimIndent().trim()
        assertContains(js.trimIndent().trim(), expected)
        assertFalse(js.contains("function greet"), "object methods must not use function keyword")
    }

    @Test
    fun `object method accessing own properties uses this prefix`() {
        val js = transpileSource(
            """
            object AddonInfo {
                const val NAME = "ktoxtest"
                const val VERSION = "1.0.0"
                fun getWelcomeMessage(): String = "Hello from ${'$'}NAME v${'$'}VERSION!"
            }
            """.trimIndent(),
        )
        val expected = """
            const AddonInfo = {
                NAME: "ktoxtest",
                VERSION: "1.0.0",
                getWelcomeMessage() {
                    return `Hello from ${'$'}{this.NAME} v${'$'}{this.VERSION}!`;
                },
                toString() { return "AddonInfo"; },
            };
            Object.freeze(AddonInfo);
        """.trimIndent().trim()
        assertContains(js.trimIndent().trim(), expected)
    }
}
