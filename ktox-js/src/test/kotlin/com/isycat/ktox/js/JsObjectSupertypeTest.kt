package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `object X : Base(args)` IS a Base — it carries the constructor's properties, answers an is-check,
 * and its own methods can read what the base gave it.
 *
 * EXECUTED, because a broken emission here is a well-formed empty value: every inherited property
 * reads undefined and every `as?` answers null, with nothing raised.
 */
class JsObjectSupertypeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-object-supertype").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertProbeAnswers(
        js: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\n" + js + "\n\n" +
                "const got = probe();\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + JSON.stringify(got)); process.exit(1); }\n"
        val scriptFile = File(tempDir, "object-supertype.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n\n$script")
    }

    @Test
    fun `an object carries the constructor properties its base declares`() {
        val js =
            transpile(
                """
                abstract class Effect(val wire: String, val turns: Int = 5)

                object Reflect : Effect("reflect")

                object Tailwind : Effect("tailwind", turns = 4)

                fun probe(): String = "${'$'}{Reflect.wire}/${'$'}{Reflect.turns}/${'$'}{Tailwind.wire}/${'$'}{Tailwind.turns}"
                """,
            )

        assertProbeAnswers(js, "reflect/5/tailwind/4")
    }

    @Test
    fun `an object's own method reads what its base constructor set`() {
        val js =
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

        assertProbeAnswers(js, "up:reflect")
    }

    @Test
    fun `an object answers an is-check for its base and for the interfaces it declares`() {
        val js =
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

        assertProbeAnswers(js, "true/true/true")
    }

    @Test
    fun `an inherited method runs on the object that inherited it`() {
        val js =
            transpile(
                """
                abstract class Effect(val wire: String) {
                    fun shout(): String = wire.uppercase()
                }

                object Reflect : Effect("reflect")

                fun probe(): String = Reflect.shout()
                """,
            )

        assertProbeAnswers(js, "REFLECT")
    }
}
