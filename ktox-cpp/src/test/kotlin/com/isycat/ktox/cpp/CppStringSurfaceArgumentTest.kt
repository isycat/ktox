package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxInvalidEmissionException
import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every String/Char overload in [STRING_SURFACE_PROBES] either REJECTS or keeps all of its arguments, in C++ that compiles.
 *
 * The answers are the conformance corpus's (ktox-conformance's `stringsurface` programs run every expression here in every
 * backend against the JVM). This pins what an emission is made of: `s.startsWith('.')` dropped its Char argument in BOTH
 * other backends and emitted `startsWith("")`, which is true for every input. An argument that vanishes is the shape of
 * that whole family of defects, and an emitted literal is enough to see it.
 *
 * Every emission is compiled (core's KtoxEmissionCheck). The expressions in [UNCOMPILED] emit C++ that does not compile
 * today; the list may only shrink, and one that compiles has to leave it.
 *
 * A rejection is a legitimate answer and the loud half of the contract; it only has to name a member so
 * an author can act on it. What is not acceptable is emitting a call that quietly forgot what it was
 * asked about.
 */
class CppStringSurfaceArgumentTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-string-args").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `no String or Char overload silently drops an argument`() {
        val failures = mutableListOf<String>()
        val uncompiled = mutableSetOf<String>()
        for ((expr, _) in STRING_SURFACE_PROBES) {
            val cpp =
                try {
                    transpile("fun probe() = $expr")
                } catch (e: KtoxInvalidEmissionException) {
                    uncompiled += expr
                    if (expr !in UNCOMPILED) failures += "$expr  ->  emits C++ that does not compile: ${e.problem.lineSequence().first()}"
                    continue
                } catch (e: KtoxUnsupportedException) {
                    val message = e.message.orEmpty()
                    if (membersOf(expr).none { it in message }) {
                        failures += "$expr  ->  rejected without naming a member: ${message.take(160)}"
                    }
                    continue
                } catch (e: Throwable) {
                    failures += "$expr  ->  threw ${e::class.simpleName}: ${e.message?.take(160)}"
                    continue
                }
            // The RECEIVER literal is not an argument and is always present, so only the arguments
            // inside the call parentheses are checked.
            argumentLiterals(expr).forEach { literal ->
                val kept =
                    when {
                        literal.startsWith("'") -> {
                            val c = literal.trim('\'')
                            cpp.contains("'$c'") || cpp.contains("\"$c\"")
                        }
                        else -> cpp.contains(literal)
                    }
                if (!kept) failures += "$expr  ->  lost the argument $literal:\n${cpp.lines().filter { it.contains("probe") || it.contains("return") }.joinToString("\n")}"
            }
        }
        (UNCOMPILED - uncompiled).forEach { failures += "$it  ->  compiles now: take it off UNCOMPILED" }
        assertTrue(
            failures.isEmpty(),
            "${failures.size} of ${STRING_SURFACE_PROBES.size} probes lost an argument or rejected " +
                "unhelpfully:\n" + failures.joinToString("\n") { "  $it" },
        )
    }

    private companion object {
        /** The expressions whose C++ does not compile today. Only shrinks. */
        val UNCOMPILED: Set<String> =
            setOf(
            """"true".toBoolean()""",
            """"aXbXc".lastIndexOf("x", ignoreCase = true)""",
            """"abc".contains("B", ignoreCase = true)""",
            """"aXbX".replace("x", "-", ignoreCase = true)""",
            """"abc".equals("abc")""",
            """"abc".compareTo("ABC", ignoreCase = true)""",
            """"abcdef".subSequence(1, 3).toString()""",
            """"a\nb".prependIndent("--")""",
            """"  a\n  b".replaceIndent("--")""",
            """"abcdef".replaceRange(1, 3, "X")""",
            """"abcdef".removeRange(1, 3)""",
            """"abc".indexOfAny(listOf("c", "b"))""",
            """"abc".lastIndexOfAny(listOf("a", "b"))""",
            """"12".toByteOrNull()""",
            """"999".toByteOrNull()""",
            """"12".toShortOrNull()""",
            """"true".toBooleanStrict()""",
            """"yes".toBooleanStrictOrNull()""",
            """"abc".toCharArray().concatToString()""",
            """"abc".plus(1)""",
            """"a1b2".filterNot { it.isDigit() }""",
            """"abcdef".dropLast(2)""",
            """"abcdef".dropLast(0)""",
            """"a1b".takeLastWhile { it.isLetter() }""",
            """"a1b".dropLastWhile { it.isLetter() }""",
            """"abcd".substring(1..2)""",
            """"abcd".slice(1..2)""",
            """"abc".getOrElse(9) { 'z' }.toString()""",
            """"ab".zip("cd").size""",
            """7.digitToChar().toString()""",
            """"abc".startsWith('a')""",
            """"abc".startsWith('b')""",
            """"abc".endsWith('c')""",
            """"abc".endsWith('b')""",
            """"abc".startsWith('A', ignoreCase = true)""",
            """"abc".startsWith('Z', ignoreCase = true)""",
            """"abc".endsWith('C', ignoreCase = true)""",
            """"abc".endsWith('Z', ignoreCase = true)""",
            """"abc".contains('B', ignoreCase = true)""",
            """"abc".contains('Z', ignoreCase = true)""",
            """"abc".indexOf('b', 2)""",
            """"aXbXc".indexOf('x', ignoreCase = true)""",
            """"aXbX".replace('X', '-')""",
            """"a.b".split('.').joinToString("|")""",
            """"a1b2c".split('1', '2').joinToString("|")""",
            )

        /** Every member the expression names — a rejection must cite at least one. */
        fun membersOf(expr: String): List<String> =
            Regex("""\.([A-Za-z][A-Za-z0-9]*)""").findAll(expr).map { it.groupValues[1] }.toList()

        /**
         * The literals passed as ARGUMENTS, i.e. those inside a `(...)` — the receiver's own literal is
         * excluded because it survives trivially and would make the check vacuous.
         *
         * Lambdas are skipped: `{ it == 'x' }` puts its char in a body the emitter is free to rewrite.
         */
        fun argumentLiterals(expr: String): List<String> {
            if (expr.contains("{")) return emptyList()
            return Regex("""\(([^()]*)\)""").findAll(expr)
                .flatMap { call -> Regex("""'[^']'|"[^"]*"""").findAll(call.groupValues[1]).map { it.value } }
                .filter { it != "\"\"" }
                .toList()
        }
    }
}
