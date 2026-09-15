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
                "'$name' is a Kotlin standard library function with no JS lowering" in refusal.message.orEmpty(),
                "`$snippet` was refused for another reason: ${refusal.message}",
            )
        }
    }

    private companion object {
        /** Each call with the function the refusal must name. */
        val UNLOWERED_STANDARD_LIBRARY_CALLS: List<Pair<String, String>> =
            listOf(
                "\"a.b\".replaceAfter(\".\", \"x\")" to "replaceAfter",
                "\"a.b\".replaceBefore(\".\", \"x\")" to "replaceBefore",
                "\"abc\".regionMatches(0, \"abd\", 0, 2)" to "regionMatches",
                "\"ab\".findAnyOf(listOf(\"b\"))" to "findAnyOf",
                "\"a,b\".splitToSequence(\",\")" to "splitToSequence",
                "\"abcd\".windowedSequence(2)" to "windowedSequence",
                "listOf(1, 2, 3).binarySearch(2)" to "binarySearch",
                "arrayOf(1, 2).reversedArray()" to "reversedArray",
                "hashMapOf(1 to 2)" to "hashMapOf",
                "sortedMapOf(2 to \"b\", 1 to \"a\")" to "sortedMapOf",
                "setOfNotNull(1, null)" to "setOfNotNull",
            )
    }
}
