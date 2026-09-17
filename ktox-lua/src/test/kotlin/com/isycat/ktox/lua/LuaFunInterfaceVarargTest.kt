package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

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
 * a vararg method takes the arguments spread, as the method does: Kotlin calls it with the arguments listed, and so
 * does a native that is handed it (Dota's `Convars:RegisterCommand` calls its callback as
 * `callback(name, arg1, arg2, …)`). Executed under LuaJ.
 */
class LuaFunInterfaceVarargTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-fun-interface-vararg").toFile()

    @Test
    fun `a fun interface value is called through its method, with a vararg spread`() {
        val source =
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.externalSource

            fun interface Command {
                fun run(name: String, vararg args: String): String
            }

            class Echo(val prefix: String) : Command {
                override fun run(name: String, vararg args: String): String = prefix + name + args.joinToString("/")
            }

            @NativeName("EngineRegister")
            fun engineRegister(name: String, command: Command): String = externalSource()

            fun invoke(command: Command): String = command.run("cmd", "a", "b") + ";" + command.run("solo")

            fun probe(): String =
                invoke { name, args -> name + args.size + args.joinToString(",") } + "|" +
                    invoke(Command { name, args -> name.uppercase() + args.size }) + "|" +
                    invoke(Echo(">")) + "|" +
                    engineRegister("e") { name, args -> name + args.size + args.joinToString("+") } + "|" +
                    engineRegister("f", Echo("#"))
            """.trimIndent()
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        // The native calls the command it is handed, as a function, with the arguments spread.
        globals.load("function EngineRegister(name, command) return command(name, \"x\", \"y\") end", "engine.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        val got = runCatching { globals.get("probe").call().tojstring() }.getOrElse { "!! ${it.message}" }

        // The same Kotlin, evaluated here; the native's call is the method called with the arguments listed.
        val native: (String, Command) -> String = { name, command -> command.run(name, "x", "y") }
        val expected =
            invoke { name, args -> name + args.size + args.joinToString(",") } + "|" +
                invoke(Command { name, args -> name.uppercase() + args.size }) + "|" +
                invoke(Echo(">")) + "|" +
                native("e", Command { name, args -> name + args.size + args.joinToString("+") }) + "|" +
                native("f", Echo("#"))
        assertEquals(expected, got, lua)
    }
}
