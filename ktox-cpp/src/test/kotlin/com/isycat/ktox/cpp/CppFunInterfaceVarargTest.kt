package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

private fun interface Command {
    fun run(
        name: String,
        vararg args: String,
    ): String
}

private class Echo(
    val prefix: String,
) : Command {
    override fun run(
        name: String,
        vararg args: String,
    ): String = prefix + name + args.joinToString("/")
}

private fun invoke(command: Command): String = command.run("cmd", "a", "b") + ";" + command.run("solo")

/**
 * A `fun interface` value is called through its method whether it is a lambda or a class instance, and a lambda for
 * a vararg method takes the arguments as the method does, EXECUTED under zig c++. The lua and JS twins
 * (LuaFunInterfaceVarargTest, JsFunInterfaceVarargTest) also hand the value to a native.
 *
 * The expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppFunInterfaceVarargTest {
    @Test
    fun `a fun interface value is called through its method, with a vararg`() {
        CppExecutionHarness.assertProbe(
            """
            fun interface Command {
                fun run(name: String, vararg args: String): String
            }

            class Echo(val prefix: String) : Command {
                override fun run(name: String, vararg args: String): String = prefix + name + args.joinToString("/")
            }

            fun invoke(command: Command): String = command.run("cmd", "a", "b") + ";" + command.run("solo")

            fun probe(): String =
                invoke { name, args -> name + args.size + args.joinToString(",") } + "|" +
                    invoke(Command { name, args -> name.uppercase() + args.size }) + "|" +
                    invoke(Echo(">"))
            """.trimIndent() + "\n",
            invoke { name, args -> name + args.size + args.joinToString(",") } + "|" +
                invoke(Command { name, args -> name.uppercase() + args.size }) + "|" +
                invoke(Echo(">")),
        )
    }
}
