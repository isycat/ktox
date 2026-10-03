package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A Kotlin standard library call no JS lowering covers fails the BUILD, naming the function (#234). Every one of these
 * transpiled clean before: a method or a global no JS runtime defines, which parsed fine and threw the first time it ran,
 * and in panorama skipped the rest of the script. They are refused until a lowering exists; a call the program itself
 * declares under the same name is not the standard library's and never reaches this.
 */
class JsUnloweredStandardLibraryTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-unlowered-stdlib").toFile()

    private fun transpile(body: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText("fun probe(): Any? = $body\n") }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `a standard library call with no JS lowering fails the build naming the function`() {
        for ((snippet, name) in UNLOWERED_STANDARD_LIBRARY_CALLS) {
            val refusal = assertFailsWith<KtoxUnsupportedException>("`$snippet` must be refused") { transpile(snippet) }
            assertTrue(
                // Up to the backtick that opens the quoted call, so the dash itself is part of what must match.
                "'$name' is a Kotlin standard library function with no JS lowering — `" in refusal.message.orEmpty(),
                "`$snippet` was refused for another reason: ${refusal.message}",
            )
        }
    }

    @Test
    fun `a java util Comparator member fails the build naming Kotlin's own spelling`() {
        // A JDK Comparator member binds on the JVM, where Kotlin's Comparator IS java.util.Comparator. Core spells the
        // one-argument `thenComparing` / `thenComparingInt` as Kotlin's `thenComparator` / `thenBy`; the two-argument
        // `thenComparing(key, comparator)` has no Kotlin spelling, and reached the emitters as a member call: a nil
        // method in lua, a missing one in JS, at RUN time.
        val refusal =
            assertFailsWith<KtoxUnsupportedException> {
                transpile("listOf(\"b\", \"a\").sortedWith(compareBy<String> { it.length }.thenComparing({ s: String -> s.first() }, reverseOrder()))")
            }
        assertTrue("`thenComparing` is java.util.Comparator's" in refusal.message.orEmpty(), refusal.message)
        assertTrue("`then`" in refusal.message.orEmpty() && "`thenBy`" in refusal.message.orEmpty(), refusal.message)
        // The members Kotlin's Comparator shares with the JDK's stay: `reversed()` is bound to the JDK's on the JVM too.
        transpile("listOf(\"b\", \"a\").sortedWith(compareBy<String> { it.length }.reversed())")
    }

    private companion object {
        /** Each call with the function the refusal must name. */
        val UNLOWERED_STANDARD_LIBRARY_CALLS: List<Pair<String, String>> =
            listOf(
                "\"a,b\".splitToSequence(\",\")" to "splitToSequence",
                "\"abcd\".windowedSequence(2)" to "windowedSequence",
                "\"ab\".encodeToByteArray()" to "encodeToByteArray",
            )
    }
}
