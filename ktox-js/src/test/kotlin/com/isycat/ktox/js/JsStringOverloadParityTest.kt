package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * THE String/Char surface guarantee, keyed by OVERLOAD and joined to a Kotlin-parity runtime table:
 * every probe below must either answer what the REAL Kotlin stdlib answered in this JVM, or be
 * REJECTED at transpile time with a message naming the member.
 *
 * [JsStringMemberSurfaceTest] is keyed by NAME, which is why twenty WRONG ANSWERS passed it
 * (pocket2 KTOX-ISSUES #235). A name-keyed check cannot see that `s.indexOf(x, ignoreCase = true)`
 * emitted `s.indexOf(x, true)` — the flag landing in JS's search-POSITION slot, so the search starts
 * at index 1 and the answer is -1 rather than 1. The decision that was missing is the OVERLOAD, so
 * that is what this table is keyed by: eight `trim` spellings, five `split`s, both `toInt`s.
 *
 * Expected values are produced by writing the same expression twice — once as SOURCE for the
 * transpiler, once as Kotlin the test JVM evaluates — so the right-hand side is the stdlib's own
 * answer rather than the author's recollection of it.
 *
 * Each probe is transpiled ALONE, so a rejection is attributed to exactly one overload; the
 * survivors are then executed together under node.
 */
class JsStringOverloadParityTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler(useV8 = true)
        tempDir = Files.createTempDirectory("ktox-js-string-overload").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    /**
     * Every probe: the Kotlin EXPRESSION SOURCE, and the value that same expression produced in this
     * JVM. A probe that reads a list/char through `joinToString`/`toString` is testing the whole
     * expression — the answer is still Kotlin's, which is the only thing being asserted.
     */
    private val probes: List<Pair<String, Any?>> = STRING_SURFACE_PROBES

    @Test
    fun `every String and Char overload is Kotlin-correct or rejected by name`() {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val failures = mutableListOf<String>()
        for ((expr, expected) in probes) {
            val js =
                try {
                    transpile("fun probe() = $expr")
                } catch (e: KtoxUnsupportedException) {
                    // A rejection is a legitimate answer — the loud half of the contract. It has to be
                    // ACTIONABLE though: an author cannot fix a call the message names no member of.
                    val message = e.message.orEmpty()
                    if (membersOf(expr).none { it in message }) {
                        failures += "$expr  ->  rejected without naming a member: ${message.take(200)}"
                    }
                    continue
                }
            runProbe(js, expr, expected)?.let { failures += it }
        }
        assertTrue(
            failures.isEmpty(),
            "${failures.size} of ${probes.size} String/Char overloads answer something other than " +
                "Kotlin's answer and are not rejected either:\n" + failures.joinToString("\n") { "  $it" },
        )
    }

    /**
     * Runs ONE probe in its own node process. Per-probe rather than batched because an emission can
     * be invalid JS outright — `7.digitToChar()` emits `7.digitToChar()`, a SyntaxError that takes
     * the whole file, so a batch would report one failure for a hundred working probes.
     */
    private fun runProbe(
        js: String,
        expr: String,
        expected: Any?,
    ): String? {
        val script =
            js + "\n\n" + HARNESS + "\nchk(${jsString(expr)}, probe, ${jsLiteral(expected)});\n" +
                "if (F.length) console.log(F.join(\"\\n\"));\n"
        val scriptFile = File(tempDir, "overload-parity.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        if (process.waitFor() != 0) {
            return "$expr  ->  the emitted JS did not even run: ${output.lines().take(4).joinToString(" / ")}"
        }
        return output.takeIf { it.isNotBlank() }
    }

    private companion object {
        /**
         * Collects EVERY disagreement rather than dying on the first: the point of the table is the
         * shape of the hole, and one `process.exit` per run would report it a probe at a time.
         *
         * `undefined` counts as Kotlin's null because that is the emitter's own nullability model —
         * every emitted null check is `== null`, which admits both.
         */
        private val HARNESS =
            """
            const F = [];
            function eq(a, b) {
              if (b === null) return a === null || a === undefined;
              return a === b;
            }
            function chk(label, fn, want) {
              let got;
              try { got = fn(); } catch (e) { F.push(label + "  ->  THREW " + (e && e.message)); return; }
              if (!eq(got, want)) F.push(label + "  ->  " + JSON.stringify(got) + "   want " + JSON.stringify(want));
            }
            """.trimIndent()

        /** Every member the overload names — a rejection must cite at least one of them. */
        fun membersOf(expr: String): List<String> =
            Regex("""\.([A-Za-z][A-Za-z0-9]*)""").findAll(expr).map { it.groupValues[1] }.toList()

        fun jsLiteral(v: Any?): String =
            when (v) {
                null -> "null"
                is String -> jsString(v)
                is Char -> jsString(v.toString())
                is Boolean -> v.toString()
                is Byte, is Short, is Int, is Long -> v.toString()
                is Double, is Float -> v.toString()
                else -> error("no JS literal for ${v::class}")
            }

        fun jsString(s: String): String =
            buildString {
                append('"')
                for (c in s) {
                    when (c) {
                        '"' -> append("\\\"")
                        '\\' -> append("\\\\")
                        '\n' -> append("\\n")
                        '\r' -> append("\\r")
                        '\t' -> append("\\t")
                        else -> append(c)
                    }
                }
                append('"')
            }
    }
}
