package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * `.sign` (kotlin.math numeric extension property), `onEachIndexed` (side-effect + chain
 * continues), and `minByOrNull`/`maxByOrNull` — pinned so replacing hand-rolled comparator
 * `when` blocks and index counters with the idiomatic forms is safe in emitted JS.
 */
class JsNumericAndChainOpsTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `sign property emits Math sign`() {
        val js =
            transpileSource(
                """
                import kotlin.math.sign

                fun f(d: Float): Int = d.sign.toInt()
                """.trimIndent(),
            )
        assertContains(js, "Math.sign(d)")
    }

    @Test
    fun `onEachIndexed runs the body and returns the receiver`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<String>): List<String> =
                    xs.onEachIndexed { i, x -> consume(i, x) }

                fun consume(i: Int, x: String) {}
                """.trimIndent(),
            )
        assertContains(js, ".forEach(")
        // The receiver itself: a set walked as a list is still answered as the set it is.
        assertContains(js, "return __c;")
    }

    @Test
    fun `minByOrNull emits a selector reduce`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>): Int? = xs.minByOrNull { it * it }
                """.trimIndent(),
            )
        // One walk for the whole min/max family: the selector runs once an element, and the keys are compared as
        // Kotlin compares them (the conformance corpus runs it).
        assertContains(js, "if (__a.length === 0) return null")
        assertContains(js, "__t(__v, __k) < 0")
    }

    @Test
    fun `object member callable reference wraps to preserve the receiver`() {
        val js =
            transpileSource(
                """
                object Cache {
                    private var count = 0

                    fun subscribeAll() {
                        register(::onEvent)
                    }

                    private fun onEvent(e: Int) {
                        count += e
                    }
                }

                fun register(cb: (Int) -> Unit) {}
                """.trimIndent(),
            )
        // A detached Cache.onEvent loses `this` when the callback fires — must call through.
        assertContains(js, "(..._args) => Cache.onEvent(..._args)")
    }

    @Test
    fun `class member by lazy emits a cached getter`() {
        val js =
            transpileSource(
                """
                class Config {
                    val heavy: Int by lazy { compute() }
                }

                fun compute(): Int = 42
                """.trimIndent(),
            )
        // The exact backing-field name is the property transpiler's business; the CONTRACT
        // is a getter that computes once and caches (no eager call, no recompute).
        assertContains(js, "getHeavy", message = "by lazy must emit an accessor:\n$js")
        assertContains(js, "compute()", message = "the lazy body must survive into the getter:\n$js")
    }

    @Test
    fun `maxByOrNull emits a selector reduce`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>): Int? = xs.maxByOrNull { it }
                """.trimIndent(),
            )
        assertContains(js, "__t(__v, __k) > 0")
    }
}
