package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A named infix is a CALL to whatever the frontend bound it to — a member, an extension (on
 * whichever receiver, whichever overload), or a stdlib operator — and the emitted call names the
 * same function the declaration emitted. Executed under LuaJ, because the failures these guard
 * were all silent at transpile time: the Lua `or` answering the left operand, a bare source name
 * that was a nil global, a lambda whose receiver was never bound.
 */
class LuaUserInfixResolutionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-user-infix").toFile()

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
    fun `a member named like an operator is the member, and the operator stays the operator`() {
        assertEquals(
            "true a|b a>b a|b",
            probe(
                """
                class Row(val text: String) {
                    infix fun or(other: Row): Row = Row(text + "|" + other.text)

                    infix fun then(other: Row): Row = Row(text + ">" + other.text)
                }

                fun probe(): String {
                    val a = Row("a")
                    val b = Row("b")
                    val flags = true or false
                    return "" + flags + " " + (a or b).text + " " + (a then b).text + " " + a.or(b).text
                }
                """,
            ),
        )
    }

    @Test
    fun `an extension named like an operator is the extension where the frontend binds it`() {
        assertEquals(
            "true P(p,q)",
            probe(
                """
                infix fun Any.or(other: Any): String = "P(" + this + "," + other + ")"

                fun probe(): String {
                    val flags = true or false
                    return "" + flags + " " + ("p" or "q")
                }
                """,
            ),
        )
    }

    @Test
    fun `same-named extensions on different receivers route by the receiver`() {
        assertEquals(
            "io: hi bob says yo io: dot bob says dotted",
            probe(
                """
                class Speaker(val name: String)

                infix fun Speaker.says(line: String): String = name + ": " + line

                infix fun String.says(line: String): String = this + " says " + line

                fun probe(): String {
                    val s = Speaker("io")
                    return (s says "hi") + " " + ("bob" says "yo") + " " + s.says("dot") + " " + "bob".says("dotted")
                }
                """,
            ),
        )
    }

    @Test
    fun `overloads on one receiver are told apart by a function-type parameter`() {
        assertEquals(
            "io: hi io~ later io: dot io~ dotlater",
            probe(
                """
                class Speaker(val name: String)

                infix fun Speaker.says(line: String): String = name + ": " + line

                infix fun Speaker.says(line: () -> String): String = name + "~ " + line()

                fun probe(): String {
                    val s = Speaker("io")
                    return (s says "hi") + " " + (s says { "later" }) + " " + s.says("dot") + " " + s.says { "dotlater" }
                }
                """,
            ),
        )
    }

    @Test
    fun `a receiver lambda binds its receiver, however the caller invokes it`() {
        assertEquals(
            "one,io: two,three,four five",
            probe(
                """
                class Speaker(val name: String)

                infix fun Speaker.says(line: String): String = name + ": " + line

                class Scope {
                    val items = mutableListOf<String>()
                    val speaker = Speaker("io")

                    fun add(s: String) {
                        items.add(s)
                    }
                }

                fun build(script: Scope.() -> Unit): Scope {
                    val s = Scope()
                    s.script()
                    return s
                }

                fun buildToo(script: Scope.() -> Unit): Scope {
                    val s = Scope()
                    script(s)
                    return s
                }

                fun probe(): String {
                    val built =
                        build {
                            add("one")
                            add(speaker says "two")
                            this.add("three")
                            items.add("four")
                        }
                    val again = buildToo { add("five") }
                    return built.items.joinToString(",") + " " + again.items.joinToString(",")
                }
                """,
            ),
        )
    }
}
