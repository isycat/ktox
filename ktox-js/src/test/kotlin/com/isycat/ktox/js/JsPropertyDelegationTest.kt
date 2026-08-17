package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Property delegation (`by`) beyond `lazy`: custom source-declared delegates and map-backed
 * properties WORK; everything the lowering cannot do faithfully fails the BUILD.
 *
 * EXECUTED under node with ONLY the plain runtime (ktox_lib.js) loaded — the map arm's
 * `ktox_getValue` must resolve outside panorama.
 */
class JsPropertyDelegationTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-property-delegation").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val js = transpile(source)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "property-delegation.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `a custom delegate routes member and top-level reads through getValue`() {
        // The top-level half also pins the old `const topTag;` — a SyntaxError that lost the
        // whole module at load.
        assertProbe(
            """
                import kotlin.reflect.KProperty

                class Const(private val v: String) {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "${'$'}v:${'$'}{property.name}"
                }

                class Tagged {
                    val tag: String by Const("real")
                }

                val topTag: String by Const("top")

                fun probe(): String = Tagged().tag + "/" + topTag
            """,
            "real:tag/top:topTag",
        )
    }

    @Test
    fun `a delegated var write runs setValue`() {
        assertProbe(
            """
                import kotlin.reflect.KProperty

                class Box {
                    var stored: String = "init"

                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = stored

                    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
                        stored = "set:${'$'}value"
                    }
                }

                class Mutable {
                    val box = Box()
                    var slot: String by box
                }

                fun probe(): String {
                    val m = Mutable()
                    val before = m.slot
                    m.slot = "x"
                    return before + "/" + m.slot
                }
            """,
            "init/set:x",
        )
    }

    @Test
    fun `a map-backed property reads the value and a miss throws`() {
        assertProbe(
            """
                class Mapped(private val src: Map<String, String>) {
                    val mapped: String by src
                }

                class Missing(private val src: Map<String, String>) {
                    val absent: String by src
                }

                fun probe(): String {
                    val hit = Mapped(mapOf("mapped" to "m")).mapped
                    var missed = "?"
                    try {
                        missed = Missing(mapOf("other" to "x")).absent
                    } catch (e: Exception) {
                        missed = "THREW"
                    }
                    return hit + "/" + missed
                }
            """,
            "m/THREW",
        )
    }

    @Test
    fun `a companion custom delegate emits a static accessor`() {
        val js =
            transpile(
                """
                import kotlin.reflect.KProperty

                class Const(private val v: String) {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
                }

                class Registry {
                    companion object {
                        val entry: String by Const("e")
                    }
                }

                fun probe(): String = Registry.entry
                """,
            )
        assertContains(js, "static getEntry()", message = "companion accessor must be static:\n$js")
        assertProbe(
            """
                import kotlin.reflect.KProperty

                class Const(private val v: String) {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
                }

                class Registry {
                    companion object {
                        val entry: String by Const("e")
                    }
                }

                fun probe(): String = Registry.entry
            """,
            "e",
        )
    }

    @Test
    fun `lateinit stays a plain undefined field with no accessor routing`() {
        // Pins the RECORDED decision: lateinit reads answer undefined where Kotlin throws — the
        // hasDelegate() routing must not capture it.
        assertProbe(
            """
                class Late {
                    lateinit var name: String
                }

                fun probe(): String {
                    val n: String? = Late().name
                    return if (n == null) "undef" else n
                }
            """,
            "undef",
        )
    }

    @Test
    fun `a delegated local is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.reflect.KProperty

                    class Const(private val v: String) {
                        operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
                    }

                    fun probe(): String {
                        val v: String by Const("loc")
                        return v
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "LOCAL")
    }

    @Test
    fun `Delegates observable is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.Delegates

                    class Observed {
                        var log = ""
                        var watched: String by Delegates.observable("init") { _, old, new -> log = old + ">" + new }
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "kotlin.properties.Delegates")
    }

    @Test
    fun `a KProperty member other than name is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.reflect.KProperty

                    class Reflective {
                        operator fun getValue(thisRef: Any?, property: KProperty<*>): String =
                            property.returnType.toString()
                    }

                    class User {
                        val x: String by Reflective()
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "returnType")
    }
}
