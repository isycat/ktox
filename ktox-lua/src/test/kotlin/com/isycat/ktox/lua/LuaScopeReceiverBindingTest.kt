package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A receiver-binding block (`apply { }`, a `T.() -> R` lambda) binds ITS receiver without
 * taking the enclosing one away. Executed under LuaJ, because both failures were silent: a
 * bare write to the block receiver's field was a global write, and inside an instance method
 * the block's `self` hijacked every bare call to the class's own members.
 */
class LuaScopeReceiverBindingTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-scope-receiver").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a bare write inside apply lands on the block's receiver`() {
        assertEquals(
            "ab cd",
            probe(
                """
                class Box {
                    var label = ""
                }

                fun top(): String {
                    val a = Box().apply { label = "a" }
                    val b = Box()
                    b.apply { label = label + "b" }
                    return a.label + b.label
                }

                class Owner {
                    fun run(): String {
                        val c = Box().apply { label = "c" }
                        val d = Box()
                        d.apply { label = label + "d" }
                        return c.label + d.label
                    }
                }

                fun probe(): String = top() + " " + Owner().run()
                """,
            ),
        )
    }

    @Test
    fun `the frontend decides between the block's receiver and the class's own member of the same name`() {
        assertEquals(
            "module:1 scope:2",
            probe(
                """
                class Row

                fun Row.variant(condition: () -> Boolean): String = "row"

                class Scope {
                    val notes = mutableListOf<String>()

                    fun add(s: String) {
                        notes.add(s)
                    }

                    fun own(): String = "scope:" + notes.size
                }

                fun build(script: Scope.() -> Unit): Scope {
                    val s = Scope()
                    s.script()
                    return s
                }

                abstract class Base {
                    var takes = 0

                    fun variant(condition: () -> Boolean) {
                        if (condition()) takes++
                    }
                }

                class Module : Base() {
                    val built =
                        build {
                            add("a")
                            variant { true }
                            add("b")
                        }
                }

                fun probe(): String {
                    val m = Module()
                    return "module:" + m.takes + " " + m.built.own()
                }
                """,
            ),
        )
    }

    @Test
    fun `a block inside an instance method keeps the class's own members reachable`() {
        assertEquals(
            "p:one!,p:two,!,p:p:applied!<t>!",
            probe(
                """
                class Box {
                    var label = ""

                    fun tag(s: String): String = "<" + s + ">"
                }

                class Scope {
                    val items = mutableListOf<String>()

                    fun add(s: String) {
                        items.add(s)
                    }
                }

                fun build(script: Scope.() -> Unit): Scope {
                    val s = Scope()
                    s.script()
                    return s
                }

                class Owner(val prefix: String) {
                    val stamp = "!"

                    fun mark(s: String): String = prefix + s + stamp

                    fun run(): String {
                        val box = Box().apply { label = mark("applied") + tag("t") }
                        val built =
                            build {
                                add(mark("one"))
                                add(prefix + "two")
                                this.add(stamp)
                                items.add(mark(box.label))
                            }
                        return built.items.joinToString(",")
                    }
                }

                fun probe(): String = Owner("p:").run()
                """,
            ),
        )
    }
}
