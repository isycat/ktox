package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #41: a lambda literal in the MIDDLE of an argument list was silently
 * DROPPED (`Game.addCommand(name, { ... }, "", 0)` → `Game.AddCommand(name, "", 0)`) — the
 * engine then misbinds or errors. Every argument must survive, in order.
 */
class JsMidArgLambdaTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-midarg-lambda-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `lambda literal in the middle of an argument list survives`() {
        val js =
            transpileSource(
                """
                fun addCommand(name: String, callback: () -> Unit, hint: String, flags: Int) {
                }

                fun use() {
                    addCommand("cmd", { }, "", 0)
                }
                """,
            )
        assertTrue(
            js.contains(Regex("""addCommand\("cmd",\s*\(\)\s*=>\s*\{\s*\},\s*"",\s*0\)""")) ||
                js.contains("addCommand(\"cmd\", () => {"),
            "the mid-list lambda argument must survive:\n$js",
        )
        assertTrue(
            !js.contains("addCommand(\"cmd\", \"\", 0)"),
            "the lambda argument must NOT be dropped:\n$js",
        )
    }

    @Test
    fun `trailing-syntax lambda on a method call emits exactly once`() {
        // pocket2 KTOX-ISSUES #52 (regression of the #41 fix): PSI valueArguments CONCATENATES
        // the parenthesized list with trailing-syntax lambda arguments, so the trailing block
        // rendered in place AND was re-appended — `p.setPanelEvent("x") { … }` became
        // `SetPanelEvent("x", fn, fn)` and the Panorama engine rejected the arity.
        val js =
            transpileSource(
                """
                class Panel {
                    fun setPanelEvent(event: String, callback: () -> Unit) {
                    }
                }

                fun use(p: Panel) {
                    p.setPanelEvent("onactivate") {
                        println("clicked")
                    }
                }
                """,
            )
        val lambdaCount = Regex("""\(\)\s*=>\s*\{""").findAll(js.substringAfter("use")).count()
        assertTrue(
            lambdaCount == 1,
            "the trailing lambda must emit exactly once, found $lambdaCount:\n$js",
        )
    }

    @Test
    fun `trailing-syntax lambda after a mid-list lambda emits each exactly once`() {
        // Both #41 and #52 at the same call site: the parenthesized lambda stays in place,
        // the trailing block comes last, and NEITHER duplicates.
        val js =
            transpileSource(
                """
                class Panel {
                    fun bind(name: String, first: () -> Unit, hint: String, last: () -> Unit) {
                    }
                }

                fun use(p: Panel) {
                    p.bind("x", { }, "hint") { }
                }
                """,
            )
        val lambdaCount = Regex("""\(\)\s*=>\s*\{""").findAll(js.substringAfter("use")).count()
        assertTrue(
            lambdaCount == 2,
            "expected exactly 2 lambda emissions (mid-list + trailing), found $lambdaCount:\n$js",
        )
        assertTrue(
            js.contains("\"hint\""),
            "the argument after the mid-list lambda must survive:\n$js",
        )
    }

    @Test
    fun `method call with mid-list lambda argument survives`() {
        val js =
            transpileSource(
                """
                class Game {
                    fun addCommand(name: String, callback: () -> Unit, hint: String, flags: Int) {
                    }
                }

                fun use(g: Game) {
                    g.addCommand("cmd", { }, "", 0)
                }
                """,
            )
        assertTrue(
            !js.contains("addCommand(\"cmd\", \"\", 0)"),
            "the lambda argument must NOT be dropped:\n$js",
        )
    }
}
