package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** TEMPORARY probe — interface delegation (`by`). Delete before finishing. */
class ZzDelegationProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-deleg-probe").toFile()

    private val dumpDir: File =
        File(
            "C:\\Users\\ellac\\AppData\\Local\\Temp\\claude\\D--w-pocket2\\" +
                "55fc3814-e9d2-4813-98d3-08e6180a9f0d\\scratchpad\\luadump",
        ).apply { mkdirs() }

    private fun dumpName(): String =
        Thread
            .currentThread()
            .stackTrace
            .first { it.className == javaClass.name && it.methodName != "probe" && it.methodName != "dumpName" }
            .methodName
            .replace(Regex("[^A-Za-z0-9]"), "_")

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(
        cases: List<Pair<String, Any?>>,
        prelude: String = "",
    ) {
        val kotlin =
            prelude + "\n" +
                cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val lua =
            runCatching { transpile(kotlin) }
                .getOrElse { throw AssertionError("TRANSPILE FAILED: ${it::class.simpleName}: ${it.message}\n\n$kotlin") }
        File(dumpDir, "${dumpName()}.lua").writeText(lua)
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            javaClass.getResource(name)?.let { globals.load(it.readText(), name).call() }
        }
        val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
        runCatching { globals.load(body, "Test.lua").call() }
            .getOrElse { throw AssertionError("LOAD FAILED: ${it.message}\n\n$lua") }
        val bad = StringBuilder()
        for ((i, case) in cases.withIndex()) {
            val (expr, kotlinAnswer) = case
            val actual =
                runCatching { globals.load("return tostring(case$i())", "case.lua").call().tojstring() }
                    .getOrElse { "!! RAISED: ${it.message?.take(200)}" }
            val want = kotlinAnswer?.toString() ?: "nil"
            if (actual != want) bad.append("\n  [$expr]  kotlin=$want  lua=$actual")
        }
        if (bad.isNotEmpty()) {
            println("=== LUA EMITTED ===\n$lua\n=== END ===")
            assertEquals("", bad.toString(), "divergences")
        }
    }

    // ---- JVM-side proof the probe Kotlin is valid and what it answers ----

    interface HasName {
        val name: String
    }

    class Impl : HasName {
        override val name: String = "bob"
    }

    class W(d: HasName) : HasName by d

    interface Greeter {
        fun greet(): String
    }

    class Loud : Greeter {
        override fun greet(): String = "HI"
    }

    class Wrapper(g: Greeter) : Greeter by g

    class WrapperVal(val g: Greeter) : Greeter by g

    @Test
    fun `jvm baseline`() {
        assertEquals("bob", W(Impl()).name)
        assertEquals("HI", Wrapper(Loud()).greet())
        assertEquals("HI", WrapperVal(Loud()).greet())
    }

    // ---- transpiled behaviour ----

    @Test
    fun `delegated property by ctor param`() {
        probe(
            prelude =
                """
                interface HasName {
                    val name: String
                }

                class Impl : HasName {
                    override val name: String = "bob"
                }

                class W(d: HasName) : HasName by d
                """.trimIndent(),
            cases = listOf("W(Impl()).name" to "bob"),
        )
    }

    @Test
    fun `delegated method by ctor param`() {
        probe(
            prelude =
                """
                interface Greeter {
                    fun greet(): String
                }

                class Loud : Greeter {
                    override fun greet(): String = "HI"
                }

                class Wrapper(g: Greeter) : Greeter by g
                """.trimIndent(),
            cases = listOf("Wrapper(Loud()).greet()" to "HI"),
        )
    }

    @Test
    fun `delegated method by val ctor param`() {
        probe(
            prelude =
                """
                interface Greeter {
                    fun greet(): String
                }

                class Loud : Greeter {
                    override fun greet(): String = "HI"
                }

                class Wrapper(val g: Greeter) : Greeter by g
                """.trimIndent(),
            cases = listOf("Wrapper(Loud()).greet()" to "HI"),
        )
    }

    @Test
    fun `delegated used polymorphically through interface type`() {
        probe(
            prelude =
                """
                interface Greeter {
                    fun greet(): String
                }

                class Loud : Greeter {
                    override fun greet(): String = "HI"
                }

                class Wrapper(g: Greeter) : Greeter by g

                fun useIt(x: Greeter): String = x.greet()
                """.trimIndent(),
            cases = listOf("useIt(Wrapper(Loud()))" to "HI"),
        )
    }

    @Test
    fun `delegation with an explicit override still present`() {
        probe(
            prelude =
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
                """.trimIndent(),
            cases = listOf("Wrapper(Loud()).shout()" to "quiet", "Wrapper(Loud()).greet()" to "HI"),
        )
    }
}
