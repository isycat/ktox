package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A jump-elvis in a value position whose statement evaluates something BEFORE it, EXECUTED on V8.
 *
 * The lua twin (LuaLiftedElvisOrderTest) has the account; the lifting is core's, so it reaches this backend too.
 *
 * Core lifts `x ?: return` out of an expression into a statement of its own, because no target can return from inside
 * an expression. Kotlin evaluates what comes before the elvis first: in `note("a") + (m[k] ?: return -1)` the note is
 * taken whether or not the elvis returns, and before the map is read. The same holds for earlier call arguments, a
 * call's receiver, the earlier parts of a string template and an indexed target's array and index.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case, and every case calls
 * its function once with a key that is present and once with one that is not.
 */
class JsLiftedElvisOrderTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-lifted-elvis-order").toFile()

    private val prelude =
        """
        class Acc(val base: Int) {
            fun add(v: Int): Int = base * 10 + v
        }

        class Probe {
            val log = mutableListOf<String>()

            fun note(s: String): Int {
                log.add(s)
                return s.length
            }

            fun pair(a: Int, b: Int): Int = a * 100 + b

            fun acc(n: Int): Acc {
                log.add("acc")
                return Acc(n)
            }
        """.trimIndent()

    private val bodies =
        mapOf(
            "sum" to "fun f(m: Map<String, Int>, k: String): Int = note(\"left\") + (m[k] ?: return -1)",
            "args" to "fun f(m: Map<String, Int>, k: String): Int = pair(note(\"first\"), m[k] ?: return -2)",
            "receiver" to "fun f(m: Map<String, Int>, k: String): Int = acc(note(\"recv\")).add(m[k] ?: return -3)",
            "template" to "fun f(m: Map<String, Int>, k: String): String = \"\${note(\"t\")}:\${m[k] ?: return \"none\"}\"",
            "index" to
                "fun f(m: Map<String, Int>, k: String): Int {\n" +
                "    val xs = IntArray(3)\n" +
                "    xs[note(\"i\")] = m[k] ?: return -4\n" +
                "    return xs[1]\n" +
                "}",
            "pure" to "fun f(m: Map<String, Int>, k: String): Int {\n    val base = 5\n    return base + (m[k] ?: return -5)\n}",
        )

    private fun sourceFor(case: String): String =
        prelude + "\n\n" + bodies.getValue(case).prependIndent("    ") + "\n\n" +
            "    fun run(): String {\n" +
            "        val m = mapOf(\"x\" to 7)\n" +
            "        return \"\" + f(m, \"x\") + \",\" + f(m, \"y\") + \"|\" + log.joinToString(\",\")\n" +
            "    }\n" +
            "}\n\n" +
            "fun probe(): String = Probe().run()\n"

    private class Acc(
        val base: Int,
    ) {
        fun add(v: Int): Int = base * 10 + v
    }

    private abstract class Jvm {
        val log = mutableListOf<String>()

        fun note(s: String): Int {
            log.add(s)
            return s.length
        }

        fun pair(
            a: Int,
            b: Int,
        ): Int = a * 100 + b

        fun acc(n: Int): Acc {
            log.add("acc")
            return Acc(n)
        }

        abstract fun f(
            m: Map<String, Int>,
            k: String,
        ): Any

        fun run(): String {
            val m = mapOf("x" to 7)
            return "" + f(m, "x") + "," + f(m, "y") + "|" + log.joinToString(",")
        }
    }

    private val jvm =
        mapOf(
            "sum" to
                object : Jvm() {
                    override fun f(
                        m: Map<String, Int>,
                        k: String,
                    ): Int = note("left") + (m[k] ?: return -1)
                },
            "args" to
                object : Jvm() {
                    override fun f(
                        m: Map<String, Int>,
                        k: String,
                    ): Int = pair(note("first"), m[k] ?: return -2)
                },
            "receiver" to
                object : Jvm() {
                    override fun f(
                        m: Map<String, Int>,
                        k: String,
                    ): Int = acc(note("recv")).add(m[k] ?: return -3)
                },
            "template" to
                object : Jvm() {
                    override fun f(
                        m: Map<String, Int>,
                        k: String,
                    ): String = "${note("t")}:${m[k] ?: return "none"}"
                },
            "index" to
                object : Jvm() {
                    override fun f(
                        m: Map<String, Int>,
                        k: String,
                    ): Int {
                        val xs = IntArray(3)
                        xs[note("i")] = m[k] ?: return -4
                        return xs[1]
                    }
                },
            "pure" to
                object : Jvm() {
                    override fun f(
                        m: Map<String, Int>,
                        k: String,
                    ): Int {
                        val base = 5
                        return base + (m[k] ?: return -5)
                    }
                },
        )

    private fun probe(case: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(sourceFor(case)) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result =
            V8TestEngine.run(
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    js,
                    "console.log(String(probe()));",
                    "",
                ).joinToString(System.lineSeparator()),
            )
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output} // $js"
    }

    private fun check(case: String) = assertEquals(jvm.getValue(case).run(), probe(case))

    @Test
    fun `an operand before a lifted return-elvis runs first, and runs when it returns`() = check("sum")

    @Test
    fun `an earlier call argument runs first`() = check("args")

    @Test
    fun `a call receiver runs first`() = check("receiver")

    @Test
    fun `an earlier template part runs first`() = check("template")

    @Test
    fun `an indexed target's index runs first`() = check("index")

    @Test
    fun `a local val before the elvis is read where it stands`() = check("pure")
}
