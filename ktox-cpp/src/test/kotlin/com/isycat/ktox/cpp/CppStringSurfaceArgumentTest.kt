package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every String/Char overload in [STRING_SURFACE_PROBES] either REJECTS or keeps all of its arguments.
 *
 * There is no C++ compiler in this suite, so the js/lua contract — run it and compare against the real
 * stdlib — is not available here. This pins the half that can be checked without one, and it is the
 * half that actually broke: `s.startsWith('.')` dropped its Char argument in BOTH other backends and
 * emitted `startsWith("")`, which is true for every input. An argument that vanishes is the shape of
 * that whole family of defects, and an emitted literal is enough to see it.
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
        for ((expr, _) in STRING_SURFACE_PROBES) {
            val cpp =
                try {
                    transpile("fun probe() = $expr")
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
        assertTrue(
            failures.isEmpty(),
            "${failures.size} of ${STRING_SURFACE_PROBES.size} probes lost an argument or rejected " +
                "unhelpfully:\n" + failures.joinToString("\n") { "  $it" },
        )
    }

    private companion object {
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
