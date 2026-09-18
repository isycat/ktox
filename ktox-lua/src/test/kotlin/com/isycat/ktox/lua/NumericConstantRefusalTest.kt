package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * The numeric constants that are REFUSED, each with its own case.
 *
 * Two kinds have no honest value in a target. A Long's bounds are 64-bit, and neither a JS number nor a lua double
 * keeps one, so any literal written for them would be quietly wrong. A Char's bounds name code points, and lua holds a
 * Char as a string, so there is no character to stand for them. Both used to emit VERBATIM — `Long.MAX_VALUE` indexed
 * a nil global — which is the one answer worse than refusing.
 *
 * Each refused spelling gets its own source: one that mixes two fails at the first, so the second is never reached.
 */
class NumericConstantRefusalTest {
    private fun transpile(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-constant-refusal").toFile()
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a Long bound is refused, with the reason and the site`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile("fun probe(): Long = Long.MAX_VALUE")
            }
        assertContains(ex.message!!, "Long.MAX_VALUE")
        assertContains(ex.message!!, "64-bit")
        assertContains(ex.message!!, "Test.kt")
    }

    @Test
    fun `the other Long bound is refused too`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile("fun probe(): Long = Long.MIN_VALUE")
            }
        assertContains(ex.message!!, "Long.MIN_VALUE")
    }

    @Test
    fun `a Char bound is refused, since lua holds a Char as a string`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile("fun probe(): Char = Char.MAX_VALUE")
            }
        assertContains(ex.message!!, "Char.MAX_VALUE")
        assertContains(ex.message!!, "Test.kt")
    }

    @Test
    fun `a Char's size is not refused, being an ordinary number`() {
        val lua = transpile("fun probe(): Int = Char.SIZE_BITS")
        assertContains(lua, "return ${Char.SIZE_BITS}")
    }
}
