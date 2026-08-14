package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `class W(d: I) : I by d` answers I's members through the delegate.
 *
 * EXECUTED, because the emitted class LOOKED fine: the `by` clause was dropped whole, so the
 * constructor discarded its delegate and the class table carried none of the interface's members —
 * a class that publicly implements an interface and answers every call to it with a nil index.
 */
class LuaSupertypeDelegationTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-supertype-delegation").toFile()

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
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a delegated method answers through the delegate`() {
        assertEquals(
            "HI",
            probe(
                """
                interface Greeter {
                    fun greet(): String
                }

                class Loud : Greeter {
                    override fun greet(): String = "HI"
                }

                class Wrapper(g: Greeter) : Greeter by g

                fun probe(): String = Wrapper(Loud()).greet()
                """,
            ),
        )
    }

    @Test
    fun `a delegated property answers through the delegate`() {
        assertEquals(
            "bob",
            probe(
                """
                interface HasName {
                    val name: String
                }

                class Impl : HasName {
                    override val name: String = "bob"
                }

                class Wrapper(d: HasName) : HasName by d

                fun probe(): String = Wrapper(Impl()).name
                """,
            ),
        )
    }

    @Test
    fun `a delegating class used through the interface type still forwards`() {
        assertEquals(
            "HI",
            probe(
                """
                interface Greeter {
                    fun greet(): String
                }

                class Loud : Greeter {
                    override fun greet(): String = "HI"
                }

                class Wrapper(g: Greeter) : Greeter by g

                fun useIt(x: Greeter): String = x.greet()

                fun probe(): String = useIt(Wrapper(Loud()))
                """,
            ),
        )
    }

    @Test
    fun `an explicit override wins over the delegate`() {
        assertEquals(
            "quiet/HI",
            probe(
                """
                interface Greeter {
                    fun greet(): String
                    fun shout(): String
                }

                class Loud : Greeter {
                    override fun greet(): String = "HI"
                    override fun shout(): String = "HEY"
                }

                class Wrapper(g: Greeter) : Greeter by g {
                    override fun shout(): String = "quiet"
                }

                fun probe(): String {
                    val w = Wrapper(Loud())
                    return "${'$'}{w.shout()}/${'$'}{w.greet()}"
                }
                """,
            ),
        )
    }

    @Test
    fun `the delegate expression is evaluated exactly once`() {
        assertEquals(
            "1",
            probe(
                """
                interface Greeter {
                    fun greet(): String
                }

                class Loud : Greeter {
                    override fun greet(): String = "HI"
                }

                var built = 0

                fun make(): Greeter {
                    built += 1
                    return Loud()
                }

                class Wrapper : Greeter by make()

                fun probe(): String {
                    val w = Wrapper()
                    w.greet()
                    w.greet()
                    return built.toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `a member inherited by the delegated interface forwards too`() {
        assertEquals(
            "HI",
            probe(
                """
                interface Greeter {
                    fun greet(): String
                }

                interface LoudGreeter : Greeter

                class Loud : LoudGreeter {
                    override fun greet(): String = "HI"
                }

                class Wrapper(g: LoudGreeter) : LoudGreeter by g

                fun probe(): String = Wrapper(Loud()).greet()
                """,
            ),
        )
    }
}
