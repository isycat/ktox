package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `class W(d: I) : I by d` answers I's members through the delegate.
 *
 * EXECUTED, because the emitted class LOOKED fine: the `by` clause was dropped whole, so the
 * constructor discarded its delegate and the class carried none of the interface's members — a
 * class that publicly implements an interface and answers every call to it with undefined.
 */
class JsSupertypeDelegationTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-supertype-delegation").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val lib =
            KotlinToJsTranspiler::class.java.classLoader
                .getResourceAsStream("ktox_panorama.js")
                ?.readBytes()
                ?.decodeToString()
                ?: File("../ktox-panorama/src/main/resources/ktox_panorama.js").readText()
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "supertype-delegation.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `a delegated method answers through the delegate`() {
        assertProbe(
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
            "HI",
        )
    }

    @Test
    fun `a delegated property answers through the delegate`() {
        assertProbe(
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
            "bob",
        )
    }

    @Test
    fun `a delegating class used through the interface type still forwards`() {
        assertProbe(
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
            "HI",
        )
    }

    @Test
    fun `an explicit override wins over the delegate`() {
        assertProbe(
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
                    return w.shout() + "/" + w.greet()
                }
            """,
            "quiet/HI",
        )
    }

    @Test
    fun `the delegate expression is evaluated exactly once`() {
        assertProbe(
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
            "1",
        )
    }
}
