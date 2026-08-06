package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #222: `private` at the top level is FILE-scoped in Kotlin, and lua's top level
 * is one shared global table — so two files that each declare their own `private const val X` used to
 * emit `X = …` twice and the second load silently handed one file the other's value.
 *
 * Unlike a colliding class name (#12) or a colliding overload (#9), which name something other files
 * legitimately reach for and are therefore rejected, a private top-level declaration is unreachable
 * from outside its file — so it is RENAMED, and ordinary Kotlin keeps compiling.
 */
class FilePrivateTopLevelNameTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-file-private-name-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileAll(vararg sources: Pair<String, String>): List<String> {
        val files = sources.map { (name, text) -> File(tempDir, name).apply { writeText(text.trimIndent()) } }
        return files.map { transpiler.transpile(it, allSourceFiles = files) }
    }

    @Test
    fun `two files may each declare their own private top-level constant`() {
        val (a, b) =
            transpileAll(
                "A.kt" to
                    """
                    package p

                    private const val TALLNESS = 1.7f

                    fun aReads(): Float = TALLNESS
                    """,
                "B.kt" to
                    """
                    package p

                    private const val TALLNESS = 2.5f

                    fun bReads(): Float = TALLNESS
                    """,
            )

        // Neither file may own the bare name, or the second to load wins and the first file's reads
        // quietly return the other file's value.
        val bareAssignment = Regex("(?m)^TALLNESS\\s*=")
        assertFalse(bareAssignment.containsMatchIn(a), "A emitted the bare global name:\n$a")
        assertFalse(bareAssignment.containsMatchIn(b), "B emitted the bare global name:\n$b")

        // The file's own identity is in the emitted name, so the output says where a symbol lives.
        assertContains(a, "TALLNESS__A")
        assertContains(b, "TALLNESS__B")

        // And the READS follow the declaration — a rename that misses the references is worse than
        // the collision it fixes, because it fails at runtime with a nil instead of a wrong number.
        assertFalse(Regex("(?m)return TALLNESS\\b").containsMatchIn(a), "A's read kept the old name:\n$a")
        assertFalse(Regex("(?m)return TALLNESS\\b").containsMatchIn(b), "B's read kept the old name:\n$b")
    }

    @Test
    fun `two files may each declare their own private top-level function`() {
        val (a, b) =
            transpileAll(
                "Left.kt" to
                    """
                    package p

                    private fun helper(): Int = 1

                    fun leftCalls(): Int = helper()
                    """,
                "Right.kt" to
                    """
                    package p

                    private fun helper(): Int = 2

                    fun rightCalls(): Int = helper()
                    """,
            )

        assertFalse(Regex("(?m)^function helper\\(").containsMatchIn(a), "Left emitted the bare name:\n$a")
        assertFalse(Regex("(?m)^function helper\\(").containsMatchIn(b), "Right emitted the bare name:\n$b")
        assertContains(a, "helper__Left")
        assertContains(b, "helper__Right")
    }

    @Test
    fun `a public top-level declaration keeps its name, because other files reference it`() {
        val (a) =
            transpileAll(
                "Shared.kt" to
                    """
                    package p

                    const val SHARED = 3

                    fun readShared(): Int = SHARED
                    """,
            )

        assertTrue(Regex("(?m)^SHARED\\s*=").containsMatchIn(a), "a public constant must keep its name:\n$a")
        assertFalse(a.contains("SHARED__Shared"), "a public constant must not be file-scoped:\n$a")
    }

    @Test
    fun `an explicit NativeName wins over the file scoping`() {
        val (a) =
            transpileAll(
                "Named.kt" to
                    """
                    package p

                    import com.isycat.ktox.annotations.NativeName

                    @NativeName("CHOSEN_BY_HAND")
                    private const val PICKED = 4

                    fun read(): Int = PICKED
                    """,
            )

        assertContains(a, "CHOSEN_BY_HAND")
        assertFalse(a.contains("PICKED__Named"), "a hand-picked name is not ours to move:\n$a")
    }

    @Test
    fun `the emitted name is stable across runs`() {
        val source =
            arrayOf(
                "Same.kt" to
                    """
                    package p

                    private const val ONCE = 9

                    fun read(): Int = ONCE
                    """,
            )
        val first = transpileAll(*source).single()
        val second = transpileAll(*source).single()
        assertEquals(first, second, "the same source must transpile to the same output")
    }

    @Test
    fun `a private name no other file claims is left alone`() {
        // The churn guard, and the reason this is collision-triggered rather than blanket: hand-written
        // lua and JS call into the emitted globals by name, and renaming 117 declarations in one
        // consumer to fix a collision it did not have broke four of its simulations.
        val (a, b) =
            transpileAll(
                "Only.kt" to
                    """
                    package p

                    private const val UNIQUE = 5
                    private fun onlyHelper(): Int = UNIQUE

                    fun read(): Int = onlyHelper()
                    """,
                "Other.kt" to
                    """
                    package p

                    private const val DIFFERENT = 6

                    fun readOther(): Int = DIFFERENT
                    """,
            )

        assertTrue(Regex("(?m)^UNIQUE\\s*=").containsMatchIn(a), "an uncontested name must not move:\n$a")
        assertTrue(
            Regex("(?m)^function onlyHelper\\(").containsMatchIn(a),
            "an uncontested name must not move:\n$a",
        )
        assertTrue(Regex("(?m)^DIFFERENT\\s*=").containsMatchIn(b), "an uncontested name must not move:\n$b")
        assertFalse(a.contains("__Only"), "nothing to scope here:\n$a")
    }
}
