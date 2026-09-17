package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Subtrees core MOVES while it rewrites keep the frontend's analysis, EXECUTED under LuaJ.
 *
 * A destructuring initializer, a `by lazy` initializer, a class delegation's delegate and a flattened
 * `Outer.Nested(…)` call were each moved into a declaration core built and then inserted as a COPY, which the frontend
 * never analyzed. The C++ twin (CppMovedSubtreeTest) shows it as a wrong concatenation; here each case also compares two
 * data-class values the frontend must type, `q(n) == q(n)`, which is structural only while the types are known.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each rewrite is its own case.
 */
class LuaMovedSubtreeTest {
    private object Jvm {
        data class P(
            val s: String,
            val k: Int,
        )

        data class Q(
            val v: Int,
        )

        fun q(n: Int): Q = Q(n)

        class Outer {
            class Nested(
                val s: String,
                val same: Boolean,
            )
        }

        interface Named {
            fun name(): String
        }

        class Impl(
            val s: String,
            val same: Boolean,
        ) : Named {
            override fun name(): String = s + "/" + same
        }

        class Wrap(
            n: Int,
        ) : Named by Impl("w" + n, q(n) == q(n))

        class Lazy(
            val n: Int,
        ) {
            val v: String by lazy { "z" + n + "/" + (q(n) == q(n)) }
        }

        fun destructured(n: Int): String {
            val (s, k) = P("x" + n, if (q(n) == q(n)) 1 else 0)
            return s + "/" + k
        }

        fun flattened(n: Int): String {
            val o = Outer.Nested("y" + n, q(n) == q(n))
            return o.s + "/" + o.same
        }

        fun delegated(n: Int): String = Wrap(n).name()

        fun lazily(n: Int): String = Lazy(n).v
    }
    private val common =
        """
        data class Q(val v: Int)

        fun q(n: Int): Q = Q(n)
        """.trimIndent()

    // Each case carries only its own declarations, so a shape one backend cannot build fails only its own case.
    private val cases =
        mapOf(
            "destructured" to
                """
                data class P(val s: String, val k: Int)

                fun destructured(n: Int): String {
                    val (s, k) = P("x" + n, if (q(n) == q(n)) 1 else 0)
                    return s + "/" + k
                }
                """,
            "flattened" to
                """
                class Outer {
                    class Nested(val s: String, val same: Boolean)
                }

                fun flattened(n: Int): String {
                    val o = Outer.Nested("y" + n, q(n) == q(n))
                    return o.s + "/" + o.same
                }
                """,
            "delegated" to
                """
                interface Named {
                    fun name(): String
                }

                class Impl(val s: String, val same: Boolean) : Named {
                    override fun name(): String = s + "/" + same
                }

                class Wrap(n: Int) : Named by Impl("w" + n, q(n) == q(n))

                fun delegated(n: Int): String = Wrap(n).name()
                """,
            "lazily" to
                """
                class Lazy(val n: Int) {
                    val v: String by lazy { "z" + n + "/" + (q(n) == q(n)) }
                }

                fun lazily(n: Int): String = Lazy(n).v
                """,
        )

    private fun sourceFor(call: String): String =
        common + "\n\n" + cases.getValue(call).trimIndent() + "\n\nfun probe(): String = $call(1) + \"|\" + $call(2)\n"

    private val tempDir: File = Files.createTempDirectory("ktox-lua-moved-subtree").toFile()

    private fun assertProbe(
        call: String,
        expected: String,
    ) {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(sourceFor(call)) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        val answer = runCatching { globals.get("probe").call().tojstring() }.getOrElse { "!! ${it.message}\n\n$lua" }
        assertEquals(expected, answer, lua)
    }

    @Test
    fun `a destructured initializer keeps its types`() = assertProbe("destructured", Jvm.destructured(1) + "|" + Jvm.destructured(2))

    @Test
    fun `a flattened nested-class call keeps its types`() = assertProbe("flattened", Jvm.flattened(1) + "|" + Jvm.flattened(2))

    @Test
    fun `a class delegation's delegate keeps its types`() = assertProbe("delegated", Jvm.delegated(1) + "|" + Jvm.delegated(2))

    @Test
    fun `a lazy delegate's initializer keeps its types`() = assertProbe("lazily", Jvm.lazily(1) + "|" + Jvm.lazily(2))
}
