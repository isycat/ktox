package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The places a function value becomes a `fun interface` object, beyond a top-level argument
 * (JsFunInterfaceVarargTest): a member call's argument and trailing lambda, a constructor argument, an infix call's
 * operand, a callable reference, a function value through the SAM constructor. The object has the interface's
 * default members and answers `is` for the interface. Executed on V8; the expected value is the same Kotlin in this
 * JVM. (The refusal of a vararg that is not last is core's, pinned in LuaFunInterfaceShapesTest.)
 */
class JsFunInterfaceShapesTest {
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

    private val tempDir: File = Files.createTempDirectory("ktox-js-fun-interface-shapes").toFile()

    @Test
    fun `every place a function value becomes a fun interface object`() {
        val source =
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
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val expected = Mirror.probe()
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "let got;\ntry { got = String(probe()); } catch (e) { got = \"!! \" + e; }\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}\n$js")
    }
}
