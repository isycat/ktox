package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * EXECUTED contract for data classes under the reference model: a Kotlin data class is a
 * REFERENCE with value-flavored faces — structural ==, copy(), componentN — and the emitted
 * shared_ptr must keep BOTH halves: mutation through a parameter reaches the caller's object
 * (the reference half), while ==/copy()/destructuring stay structural (the data half).
 */
class CppDataClassReferenceTest {
    @Test
    fun `mutation through a data-class parameter is visible to the caller`() {
        CppExecutionHarness.assertProbe(
            """
            data class Score(var points: Int)
            fun award(s: Score) { s.points = s.points + 10 }
            fun probe(): Int {
                val s = Score(1)
                award(s)
                award(s)
                return s.points
            }
            """,
            "21",
        )
    }

    @Test
    fun `equality is structural across distinct instances and identity stays distinct`() {
        CppExecutionHarness.assertProbe(
            """
            data class Point(val x: Int, val y: Int)
            fun probe(): String {
                val a = Point(1, 2)
                val b = Point(1, 2)
                val c = Point(9, 9)
                return "${'$'}{a == b},${'$'}{a == c},${'$'}{a === b},${'$'}{a != c}"
            }
            """,
            "true,false,false,true",
        )
    }

    @Test
    fun `copy answers an independent object`() {
        CppExecutionHarness.assertProbe(
            """
            data class Box(var n: Int)
            fun probe(): String {
                val original = Box(1)
                val copied = original.copy()
                copied.n = 99
                return "${'$'}{original.n},${'$'}{copied.n},${'$'}{original === copied},${'$'}{original == copied}"
            }
            """,
            "1,99,false,false",
        )
    }

    @Test
    fun `destructuring reads the fields through the reference`() {
        CppExecutionHarness.assertProbe(
            """
            data class Pair2(val first: Int, val second: String)
            fun probe(): String {
                val p = Pair2(7, "seven")
                val (n, s) = p
                return "${'$'}n=${'$'}s"
            }
            """,
            "7=seven",
        )
    }

    @Test
    fun `toString renders the data shape through references and templates`() {
        CppExecutionHarness.assertProbe(
            """
            data class Point(val x: Int, val y: Int)
            fun probe(): String {
                val p = Point(3, 4)
                return "${'$'}p"
            }
            """,
            "Point(x=3, y=4)",
        )
    }

    @Test
    fun `contains and in compare list elements structurally`() {
        CppExecutionHarness.assertProbe(
            """
            data class Tag(val name: String)
            fun probe(): String {
                val tags = listOf(Tag("a"), Tag("b"))
                val hit = tags.contains(Tag("a"))
                val miss = Tag("z") in tags
                return "${'$'}hit,${'$'}miss"
            }
            """,
            "true,false",
        )
    }

    @Test
    fun `distinct collapses structural duplicates of references`() {
        CppExecutionHarness.assertProbe(
            """
            data class Tag(val name: String)
            fun probe(): Int {
                val tags = listOf(Tag("a"), Tag("a"), Tag("b"))
                return tags.distinct().size
            }
            """,
            "2",
        )
    }

    @Test
    fun `a reference field inside a data class compares its own kotlin equality`() {
        CppExecutionHarness.assertProbe(
            """
            data class Inner(val n: Int)
            data class Outer(val inner: Inner, val tag: String)
            fun probe(): String {
                val a = Outer(Inner(1), "t")
                val b = Outer(Inner(1), "t")
                val c = Outer(Inner(2), "t")
                return "${'$'}{a == b},${'$'}{a == c}"
            }
            """,
            "true,false",
        )
    }

    @Test
    fun `comparable data classes order through compareTo`() {
        CppExecutionHarness.assertProbe(
            """
            data class Score(val value: Int) {
                operator fun compareTo(other: Score): Int = value - other.value
            }
            fun probe(): String {
                val lo = Score(1)
                val hi = Score(5)
                return "${'$'}{lo < hi},${'$'}{hi <= lo},${'$'}{hi > lo}"
            }
            """,
            "true,false,true",
        )
    }

    @Test
    fun `a set of data classes keeps one of each value`() {
        // ktox::LinkedSet finds its elements through Kotlin's equality, so two equal data-class values are one
        // element; a Set is no longer a hashed container, and no longer refused.
        CppExecutionHarness.assertProbe(
            """
            data class Point(val x: Int, val y: Int)
            fun probe(): String {
                var seen: MutableSet<Point> = mutableSetOf()
                seen.add(Point(1, 2))
                val again = seen.add(Point(1, 2))
                seen.add(Point(3, 4))
                return "${'$'}{seen.size},${'$'}again,${'$'}{Point(3, 4) in seen}"
            }
            """,
            "2,false,true",
        )
    }

    @Test
    fun `a data class key in a hashed map is rejected loudly`() {
        // Identity hashing on a structural type would answer wrong membership with exit 0 —
        // the transpiler refuses the shape instead (the value model failed the C++ compile on
        // the missing std::hash here, so nothing that worked regresses).
        val tempDir = Files.createTempDirectory("ktox-cpp-data-key").toFile()
        try {
            val transpiler = KotlinToCppTranspiler()
            try {
                val kt =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            data class Point(val x: Int, val y: Int)
                            fun probe(): Int {
                                val seen: MutableMap<Point, Int> = mutableMapOf()
                                return seen.size
                            }
                            """.trimIndent(),
                        )
                    }
                val e =
                    assertFailsWith<KtoxUnsupportedException> {
                        transpiler.transpile(kt, allSourceFiles = listOf(kt))
                    }
                assertTrue("HASHED" in (e.message ?: ""), "the rejection must name the hashed-key hazard: ${e.message}")
            } finally {
                transpiler.close()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
