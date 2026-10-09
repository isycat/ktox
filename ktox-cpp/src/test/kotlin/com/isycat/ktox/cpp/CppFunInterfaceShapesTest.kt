package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.runner.RunWith

/**
 * The places a function value becomes a `fun interface` object, beyond a top-level argument
 * (CppFunInterfaceVarargTest): a member call's argument and trailing lambda, a constructor argument, an infix call's
 * operand, a callable reference, a function value through the SAM constructor. EXECUTED under zig c++; the expected
 * value is the same Kotlin in this JVM.
 *
 * C++ interface members are all pure virtual, so an interface with default members has no adapter object: a
 * conversion to one is refused (the lua and JS twins carry the defaults).
 */
@RunWith(CppProbeBatch::class)
class CppFunInterfaceShapesTest {
    /** The probe, in this JVM: the expected value. */
    private object Mirror {
        fun interface Op {
            fun apply(x: Int): Int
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
            return "" + registry.run(1) + "," + holder.op.apply(5) + "," + (4 through { it + 100 }) + "," + fromValue.apply(7)
        }
    }

    @Test
    fun `every place a function value becomes a fun interface object`() {
        CppExecutionHarness.assertProbe(
            """
            fun interface Op {
                fun apply(x: Int): Int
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
                return "" + registry.run(1) + "," + holder.op.apply(5) + "," + (4 through { it + 100 }) + "," + fromValue.apply(7)
            }
            """.trimIndent() + "\n",
            Mirror.probe(),
        )
    }

    @Test
    fun `a conversion to a fun interface with default members is refused`() {
        val dir = Files.createTempDirectory("ktox-cpp-fun-interface-defaults").toFile()
        val transpiler = KotlinToCppTranspiler()
        try {
            val file =
                File(dir, "Test.kt").apply {
                    writeText(
                        """
                        fun interface Greeter {
                            fun greet(name: String): String

                            fun twice(name: String): String = greet(name) + greet(name)
                        }

                        fun probe(): String = Greeter { name -> "hi " + name }.twice("bo")
                        """.trimIndent(),
                    )
                }
            val refused = assertFailsWith<KtoxUnsupportedException> { transpiler.transpile(file, allSourceFiles = listOf(file)) }
            assertContains(refused.message.orEmpty(), "no default members")
        } finally {
            transpiler.close()
            dir.deleteRecursively()
        }
    }
}
