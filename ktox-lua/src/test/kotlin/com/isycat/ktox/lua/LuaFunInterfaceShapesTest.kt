package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The places a function value becomes a `fun interface` object, beyond a top-level argument
 * (LuaFunInterfaceVarargTest): a member call's argument and trailing lambda, a constructor argument, an infix call's
 * operand, a callable reference, a function value through the SAM constructor. The object has the interface's
 * default members and answers `is` for the interface. Executed under LuaJ; the expected value is the same Kotlin in
 * this JVM.
 */
class LuaFunInterfaceShapesTest {
    /** The probe, in this JVM: the expected value. */
    private object Mirror {
        fun interface Op {
            fun apply(x: Int): Int
        }

        fun interface Greeter {
            fun greet(name: String): String

            fun twice(name: String): String = greet(name) + "&" + greet(name)
        }

        class Registry {
            val ops = mutableListOf<Op>()

            fun add(op: Op): Registry {
                ops.add(op)
                return this
            }

            fun run(x: Int): Int {
                var v = x
                for (op in ops) v = op.apply(v)
                return v
            }
        }

        class Holder(
            val op: Op,
        )

        infix fun Int.through(op: Op): Int = op.apply(this)

        fun triple(x: Int): Int = x * 3

        fun probe(): String {
            val registry = Registry().add { it + 1 }.add(Op { x -> x * 10 }).add(::triple)
            val holder = Holder(op = { x: Int -> x - 1 })
            val f: (Int) -> Int = { x -> x * x }
            val fromValue = Op(f)
            val greeter = Greeter { name -> "hi " + name }
            val converted: Any = Op { it }
            return "" + registry.run(1) + "," + holder.op.apply(5) + "," + (4 through { it + 100 }) + "," +
                fromValue.apply(7) + "," + greeter.twice("bo") + "," + (converted is Op) + "," + (converted is Greeter)
        }
    }

    private val tempDir: File = Files.createTempDirectory("ktox-lua-fun-interface-shapes").toFile()

    private val source =
        """
        fun interface Op {
            fun apply(x: Int): Int
        }

        fun interface Greeter {
            fun greet(name: String): String

            fun twice(name: String): String = greet(name) + "&" + greet(name)
        }

        class Registry {
            val ops = mutableListOf<Op>()

            fun add(op: Op): Registry {
                ops.add(op)
                return this
            }

            fun run(x: Int): Int {
                var v = x
                for (op in ops) v = op.apply(v)
                return v
            }
        }

        class Holder(val op: Op)

        infix fun Int.through(op: Op): Int = op.apply(this)

        fun triple(x: Int): Int = x * 3

        fun probe(): String {
            val registry = Registry().add { it + 1 }.add(Op { x -> x * 10 }).add(::triple)
            val holder = Holder(op = { x: Int -> x - 1 })
            val f: (Int) -> Int = { x -> x * x }
            val fromValue = Op(f)
            val greeter = Greeter { name -> "hi " + name }
            val converted: Any = Op { it }
            return "" + registry.run(1) + "," + holder.op.apply(5) + "," + (4 through { it + 100 }) + "," +
                fromValue.apply(7) + "," + greeter.twice("bo") + "," + (converted is Op) + "," + (converted is Greeter)
        }
        """.trimIndent()

    private fun transpile(text: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(text) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `every place a function value becomes a fun interface object`() {
        val lua = transpile(source)
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        val got = runCatching { globals.get("probe").call().tojstring() }.getOrElse { "!! ${it.message}" }
        assertEquals(Mirror.probe(), got, lua)
    }

    @Test
    fun `a fun interface method whose vararg is not last is refused`() {
        val refused =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    fun interface Joiner {
                        fun join(vararg parts: String, sep: String): String
                    }

                    fun use(j: Joiner): String = j.join("a", "b", sep = "-")

                    fun probe(): String = use { parts, sep -> parts.joinToString(sep) }
                    """.trimIndent(),
                )
            }
        assertContains(refused.message.orEmpty(), "vararg parameter is not its last")
    }
}
