package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * An anonymous `object : X { … }` IS an X — constructed by the base, carrying the interface names
 * `is` consults, the materialized interface defaults and the field-backed accessors, exactly as a
 * named `object` is. One with nothing to inherit stays a byte-stable plain table (the engine
 * options-bag idiom).
 *
 * EXECUTED, because the broken emission was a well-formed empty table: `o.twice()` was a nil call,
 * `o.n` nil, every `is` false — nothing raised anywhere.
 */
class LuaObjectExpressionSupertypeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-object-expression").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `an object expression carries the state and methods of its class supertype`() {
        val lua =
            transpile(
                """
                open class Base(val n: Int) {
                    fun twice(): Int = n * 2
                }

                fun probe(): String {
                    val o = object : Base(21) { val extra = 1 }
                    return "" + o.twice() + "/" + o.n + "/" + o.extra
                }
                """,
            )
        assertEquals("42/21/1", probe(lua), "the base constructor never ran:\n$lua")
    }

    @Test
    fun `interface defaults are materialized onto an object expression`() {
        val lua =
            transpile(
                """
                interface Greeter {
                    val who: String
                    fun greet(): String = "hi " + who
                }

                fun probe(): String {
                    val g = object : Greeter { override val who: String = "bob" }
                    return g.greet()
                }
                """,
            )
        assertEquals("hi bob", probe(lua), "the default was not materialized:\n$lua")
    }

    @Test
    fun `interface defaults reach a field-backed abstract property through its accessor`() {
        val lua =
            transpile(
                """
                interface Greeter {
                    val who: String
                    fun greet(): String = "hi " + who
                }

                class Named(override val who: String) : Greeter

                fun probe(): String {
                    val g = object : Greeter { override val who: String = "bob" }
                    return g.greet() + "/" + Named("amy").greet()
                }
                """,
            )
        assertEquals("hi bob/hi amy", probe(lua), "the anonymous object carries no accessor:\n$lua")
    }

    @Test
    fun `is answers for the extended class and the implemented interface`() {
        val lua =
            transpile(
                """
                interface Marker

                open class Base(val n: Int)

                fun probe(): String {
                    val m: Any = object : Marker {}
                    val b: Any = object : Base(1) {}
                    return "${'$'}{m is Marker}/${'$'}{b is Base}/${'$'}{b is Marker}"
                }
                """,
            )
        assertEquals("true/true/false", probe(lua), "membership or the base chain is missing:\n$lua")
    }

    @Test
    fun `an override reads its own member, an inherited one, and dispatches super`() {
        val lua =
            transpile(
                """
                open class Base(val n: Int) {
                    open fun label(): String = "base" + n
                }

                fun probe(): String {
                    val o = object : Base(7) {
                        val tag: String = "t"
                        override fun label(): String = super.label() + "/" + tag + "/" + n
                    }
                    return o.label()
                }
                """,
            )
        assertEquals("base7/t/7", probe(lua), "member bodies are not owned by the object:\n$lua")
    }

    @Test
    fun `an object expression with nothing to inherit stays a plain table`() {
        val lua =
            transpile(
                """
                fun probe(): String {
                    val o = object { val a = 1; val b = 2 }
                    return "" + o.a + o.b
                }
                """,
            )
        assertEquals("12", probe(lua))
        // The engine options-bag guard: a literal handed to a native call must keep the plain
        // table shape — the declared keys and nothing else.
        assertContains(lua, "a = 1")
        assertFalse(lua.contains("(function()"), "the plain-table branch grew an IIFE:\n$lua")
    }

    @Test
    fun `a defaulted parameter on an object-expression member survives`() {
        val lua =
            transpile(
                """
                fun probe(): String {
                    val x = object { fun add(a: Int, b: Int = 10): Int = a + b }
                    return "" + x.add(1) + "/" + x.add(1, 2)
                }
                """,
            )
        assertEquals("11/3", probe(lua), "the default local was not emitted:\n$lua")
    }

    @Test
    fun `an init block inside an object expression runs in declaration order`() {
        val lua =
            transpile(
                """
                fun probe(): String {
                    val o = object {
                        var n = 1
                        init { n = n + 41 }
                    }
                    return "" + o.n
                }
                """,
            )
        assertEquals("42", probe(lua), "the init block was dropped:\n$lua")
    }

    @Test
    fun `an accessor-bodied property member answers through its accessor`() {
        // A getter-only property (no field, no setter body) is the accessor it is read through; it was refused.
        val lua =
            transpile(
                """
                interface Greeter {
                    val who: String
                    fun greet(): String = "hi " + who
                }

                fun probe(): String {
                    var calls = 0
                    val g = object : Greeter { override val who: String get() = "bob" + (++calls) }
                    return g.greet() + "/" + g.who
                }
                """,
            )
        assertEquals("hi bob1/bob2", probe(lua), "the getter must run at every read:\n$lua")
    }

    @Test
    fun `colliding members of an object expression are rejected loudly`() {
        // Overloads are told apart by their parameter types; two members naming ONE native name
        // are the collision that remains.
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import com.isycat.ktox.annotations.NativeName

                    fun probe(): String {
                        val x =
                            object {
                                @NativeName("f")
                                fun g(a: Int): Int = a

                                @NativeName("f")
                                fun h(a: Int, b: Int): Int = a + b
                            }
                        return "" + x.g(1)
                    }
                    """,
                )
            }
        assertContains(ex.message.orEmpty(), "f")
    }

    @Test
    fun `overloads of an object expression emit and route under their own names`() {
        val lua =
            transpile(
                """
                fun probe(): String {
                    val x =
                        object {
                            fun f(a: Int): Int = a
                            fun f(a: Int, b: Int): Int = a + b
                        }
                    return "" + x.f(1) + x.f(2, 3)
                }
                """,
            )
        assertContains(lua, "f_Int = function(self, a)", message = "the one-parameter overload takes its own key:\n$lua")
        assertContains(lua, "f_Int_Int = function(self, a, b)", message = "…and so does the two-parameter one:\n$lua")
        assertContains(lua, "x:f_Int(1)", message = "the one-argument call reaches its overload:\n$lua")
        assertContains(lua, "x:f_Int_Int(2, 3)", message = "the two-argument call reaches its overload:\n$lua")
    }

    @Test
    fun `an external member of an object expression is rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    fun probe(): String {
                        val x = object { external fun hook(): Int }
                        return "ok"
                    }
                    """,
                )
            }
        assertContains(ex.message.orEmpty(), "external")
    }

    @Test
    fun `a member body capturing an enclosing member is rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    interface Ticker { fun tick() }

                    class Holder {
                        var count = 0

                        fun listener(): Ticker =
                            object : Ticker {
                                override fun tick() {
                                    count = count + 1
                                }
                            }
                    }

                    fun probe(): String = "" + Holder().listener()
                    """,
                )
            }
        assertContains(ex.message.orEmpty(), "count")
    }

    @Test
    fun `a property initializer reading a sibling member is rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    fun probe(): String {
                        val o = object { val a = 1; val b = a + 1 }
                        return "" + o.b
                    }
                    """,
                )
            }
        assertContains(ex.message.orEmpty(), "a")
    }

    @Test
    fun `an enclosing local is not a capture`() {
        val lua =
            transpile(
                """
                open class Base(val n: Int)

                fun probe(): String {
                    val bonus = 5
                    val o = object : Base(2) { val total = bonus + 1 }
                    return "" + o.total + "/" + o.n
                }
                """,
            )
        assertEquals("6/2", probe(lua), "an enclosing LOCAL must stay a plain upvalue:\n$lua")
    }

    @Test
    fun `an own member reads an abstract property without a named receiver`() {
        // A NAMED implementor flips isAbstractMember on, so the bare `who` read inside the
        // anonymous object's own member routes through an accessor — whose receiver template used
        // to render the object's (null) name as the literal text `null:`.
        val lua =
            transpile(
                """
                interface Greeter {
                    val who: String
                    fun greet(): String = "hi " + who
                }

                class Named(override val who: String) : Greeter

                fun probe(): String {
                    val g = object : Greeter {
                        override val who: String = "bob"
                        fun own(): String = "own:" + who
                    }
                    return g.own() + "/" + Named("x").greet()
                }
                """,
            )
        assertEquals("own:bob/hi x", probe(lua), "the anonymous object has no name to qualify with:\n$lua")
        assertFalse(lua.contains("null:"), "the accessor receiver rendered a null name:\n$lua")
    }

    @Test
    fun `a generic supertype strips its type arguments from the constructor call`() {
        val lua =
            transpile(
                """
                open class Box<T>(val v: T)

                fun probe(): String {
                    val o = object : Box<Int>(1) {}
                    return "" + o.v
                }
                """,
            )
        assertEquals("1", probe(lua), "`Box<Int>:new(1)` is not lua:\n$lua")
        assertContains(lua, "Box:new(1)")
    }

    @Test
    fun `the expression-body override regression stays green on the instance path`() {
        val lua =
            transpile(
                """
                interface Greeter {
                    fun name(): String
                    fun shout(): String = name() + "!"
                }

                fun probe(): String {
                    val g = object : Greeter { override fun name(): String = "x" }
                    return g.shout()
                }
                """,
            )
        assertEquals("x!", probe(lua), "the materialized default cannot reach the override:\n$lua")
        assertTrue(lua.contains("(function()"), "an inheriting object expression must construct:\n$lua")
    }
}
