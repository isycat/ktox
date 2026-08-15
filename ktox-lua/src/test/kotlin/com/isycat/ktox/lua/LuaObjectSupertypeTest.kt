package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `object X : Base(args)` IS a Base — it carries the constructor's properties, answers an is-check,
 * and its own methods can read what the base gave it.
 *
 * EXECUTED, because the broken emission is a well-formed empty table: `object ReflectScreen :
 * ScreenEffect(REFLECT, Physical)` emitted `ReflectScreen = {}`, so every property read answered nil,
 * every `as? ScreenEffect` answered null, and a registry of eleven such objects reported an empty
 * field. Nothing raised anywhere.
 */
class LuaObjectSupertypeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-object-supertype").toFile()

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
    fun `an object carries the constructor properties its base declares`() {
        val lua =
            transpile(
                """
                abstract class Effect(val wire: String, val turns: Int = 5)

                object Reflect : Effect("reflect")

                object Tailwind : Effect("tailwind", turns = 4)

                fun probe(): String = "${'$'}{Reflect.wire}/${'$'}{Reflect.turns}/${'$'}{Tailwind.wire}/${'$'}{Tailwind.turns}"
                """,
            )

        assertEquals("reflect/5/tailwind/4", probe(lua), "the base constructor never ran:\n$lua")
    }

    @Test
    fun `an object's own method reads what its base constructor set`() {
        val lua =
            transpile(
                """
                abstract class Effect(val wire: String) {
                    abstract fun describe(): String
                }

                object Reflect : Effect("reflect") {
                    override fun describe(): String = "up:" + wire
                }

                fun probe(): String = Reflect.describe()
                """,
            )

        assertEquals("up:reflect", probe(lua), "the inherited property read did not bind to the object:\n$lua")
    }

    @Test
    fun `an object answers an is-check for its base and for the interfaces it declares`() {
        val lua =
            transpile(
                """
                interface RefusesCrits

                abstract class Effect(val wire: String)

                abstract class Screen(wire: String) : Effect(wire)

                object Reflect : Screen("reflect")

                object LuckyChant : Effect("luckychant"), RefusesCrits

                fun probe(): String {
                    val base = Reflect as? Effect
                    val parent = Reflect as? Screen
                    val marker = LuckyChant as? RefusesCrits
                    return "${'$'}{base != null}/${'$'}{parent != null}/${'$'}{marker != null}"
                }
                """,
            )

        assertEquals("true/true/true", probe(lua), "an object did not answer for what it is:\n$lua")
    }

    @Test
    fun `an inherited method runs on the object that inherited it`() {
        val lua =
            transpile(
                """
                abstract class Effect(val wire: String) {
                    fun shout(): String = wire.uppercase()
                }

                object Reflect : Effect("reflect")

                fun probe(): String = Reflect.shout()
                """,
            )

        assertEquals("REFLECT", probe(lua), "the base's method did not reach the object:\n$lua")
    }

    @Test
    fun `an object's override calls an inherited method bare and it dispatches to itself`() {
        val lua =
            transpile(
                """
                abstract class Effect(val wire: String) {
                    protected fun tag(): String = "[${'$'}wire]"

                    open fun describe(): String = "?"
                }

                object Reflect : Effect("reflect") {
                    // The bare call to the INHERITED tag(): it emitted as a nil global before
                    // (pocket2 KTOX-ISSUES #260 — Sandstorm's residual calling chip()).
                    override fun describe(): String = tag() + "up"
                }

                fun probe(): String = Reflect.describe()
                """,
            )

        assertEquals("[reflect]up", probe(lua), "the inherited call did not bind to the singleton:\n$lua")
    }

    @Test
    fun `a when branch that answers Unit emits a no-op, not a bare name`() {
        val lua =
            transpile(
                """
                fun label(x: Int?): String {
                    var out = "none"
                    when (x) {
                        1 -> out = "one"
                        null -> Unit
                        else -> out = "many"
                    }
                    return out
                }

                fun probe(): String = label(1) + "/" + label(null) + "/" + label(5)
                """,
            )

        assertEquals("one/none/many", probe(lua), "the Unit branch was emitted as a bare name:\n$lua")
    }

    @Test
    fun `an extension on an object reaches its members without shifting their arguments`() {
        val lua =
            transpile(
                """
                object Clock {
                    fun at(
                        hour: Int,
                        minute: Int,
                    ): String = "${'$'}hour:${'$'}minute"
                }

                fun Clock.noon(): String = at(12, 0)

                fun probe(): String = Clock.noon()
                """,
            )

        assertEquals("12:0", probe(lua), "the object's member was called through a shifted self:\n$lua")
    }
}
