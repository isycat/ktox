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

    /** Loads [chunks] together under LuaJ (one shared global table, as the addon does) and answers `tostring(expr)`. */
    private fun evalAll(
        chunks: List<String>,
        expr: String,
    ): String {
        val globals = org.luaj.vm2.lib.jse.JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        chunks.forEachIndexed { i, chunk -> globals.load(chunk, "emitted$i.lua").call() }
        return globals.load("return tostring($expr)", "check.lua").call().tojstring()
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

        // #236: each file must read the constant IT declares. Asserting only that the read is not
        // bare let both reads name ONE file's constant — the winner being nothing but source-list
        // order — so B silently answered A's 1.7 while its own 2.5 sat there declared and dead.
        assertFalse(b.contains("TALLNESS__A"), "#236: B reads A's constant:\n$b")
        assertFalse(a.contains("TALLNESS__B"), "#236: A reads B's constant:\n$a")
    }

    @Test
    fun `each file's private constant answers its OWN value at runtime`() {
        val chunks =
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

        assertEquals("1.7", evalAll(chunks, "aReads()"), "#236: A must answer its own constant")
        assertEquals("2.5", evalAll(chunks, "bReads()"), "#236: B must answer its own constant")
    }

    @Test
    fun `the reading file decides, not the order of the source list`() {
        // The proof of mechanism: before #236 the winner was the first file the index enumerated, so
        // swapping these two swapped WHICH read was wrong. Both orders must now agree with the source.
        val forward =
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
        val reversed =
            transpileAll(
                "B.kt" to
                    """
                    package p

                    private const val TALLNESS = 2.5f

                    fun bReads(): Float = TALLNESS
                    """,
                "A.kt" to
                    """
                    package p

                    private const val TALLNESS = 1.7f

                    fun aReads(): Float = TALLNESS
                    """,
            )
        assertEquals(forward[0], reversed[1], "A must transpile the same whichever end of the list it sits at")
        assertEquals(forward[1], reversed[0], "B must transpile the same whichever end of the list it sits at")
        assertFalse(reversed[0].contains("TALLNESS__A"), "#236: B reads A's constant when B is listed first:\n${reversed[0]}")
        assertFalse(reversed[1].contains("TALLNESS__B"), "#236: A reads B's constant when B is listed first:\n${reversed[1]}")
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

        // #236's other half, which the log did not record: a `private fun` collides exactly as a
        // `const val` does, and `rightCalls()` silently returned Left's 1.
        assertFalse(b.contains("helper__Left"), "#236: Right calls Left's helper:\n$b")
        assertFalse(a.contains("helper__Right"), "#236: Left calls Right's helper:\n$a")
        assertEquals("1", evalAll(listOf(a, b), "leftCalls()"), "#236: Left must call its own helper")
        assertEquals("2", evalAll(listOf(a, b), "rightCalls()"), "#236: Right must call its own helper")
    }

    @Test
    fun `a private declaration does not shadow the PUBLIC one another file declares`() {
        // The same #236 mechanism seen from a third file: the index's winner for `helper` was the
        // private one in Hidden.kt, so Caller.kt — which can only ever mean the public one — called
        // `helper__Hidden()`, a nil global at runtime.
        val (hidden, shared, caller) =
            transpileAll(
                "Hidden.kt" to
                    """
                    package p

                    private fun helper(): Int = 1

                    fun hiddenCalls(): Int = helper()
                    """,
                "Shared.kt" to
                    """
                    package p

                    fun helper(): Int = 2
                    """,
                "Caller.kt" to
                    """
                    package p

                    fun callerCalls(): Int = helper()
                    """,
            )

        val chunks = listOf(hidden, shared, caller)
        assertEquals("1", evalAll(chunks, "hiddenCalls()"), "#236: the declaring file means its own private helper")
        assertEquals("2", evalAll(chunks, "callerCalls()"), "#236: another file can only mean the public helper")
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
