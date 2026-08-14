package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `x is SomeInterface` answers off the membership list its class records.
 *
 * EXECUTED, because the failure was not a wrong answer but a dead script: an interface is not a JS
 * value, so the emitted `x instanceof Marker` referenced a name that was never declared and the
 * ReferenceError took everything after it with it.
 */
class JsInterfaceMembershipTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-interface-membership").toFile()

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
        val file = File(tempDir, "interface-membership.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `an is check against an implemented interface is true`() {
        assertProbe(
            """
                interface Marker
                class Impl : Marker
                class Other

                fun probe(): String {
                    val a: Any = Impl()
                    val b: Any = Other()
                    return (a is Marker).toString() + "/" + (b is Marker).toString()
                }
            """,
            "true/false",
        )
    }

    @Test
    fun `an interface inherited through a superclass counts`() {
        assertProbe(
            """
                interface Marker
                open class Base : Marker
                class Sub : Base()

                fun probe(): String {
                    val a: Any = Sub()
                    return (a is Marker).toString()
                }
            """,
            "true",
        )
    }

    @Test
    fun `an object implementing an interface answers for itself`() {
        assertProbe(
            """
                interface Marker
                object Only : Marker

                fun probe(): String {
                    val a: Any = Only
                    return (a is Marker).toString()
                }
            """,
            "true",
        )
    }

    @Test
    fun `a safe cast to an interface keeps the value or nulls`() {
        assertProbe(
            """
                interface Marker {
                    val tag: String
                }
                class Impl : Marker {
                    override val tag: String = "t"
                }
                class Other

                fun probe(): String {
                    val a: Any = Impl()
                    val b: Any = Other()
                    return ((a as? Marker)?.tag ?: "none") + "/" + ((b as? Marker)?.tag ?: "none")
                }
            """,
            "t/none",
        )
    }
}
