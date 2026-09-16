package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * C++ parity for stdlib lowerings the other targets already pin: scalar minOf/maxOf, the numeric
 * coercions, and elvis-with-a-jump-RHS (`x ?: return` is a STATEMENT — `x.value_or(return 0)` is
 * invalid C++).
 */
class CppStdlibParityTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-stdlib-parity").toFile()
    }

    @After fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(src: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(src.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `scalar minOf and maxOf map to std min and max`() {
        val cpp =
            transpile(
                """
                fun f(a: Int, b: Int, c: Int): Int = minOf(a, b) + maxOf(a, b, c)
                """,
            )
        assertTrue(cpp.contains("std::min(a, b)"), "minOf → std::min:\n$cpp")
        assertTrue(cpp.contains("std::max({a, b, c})"), "3+ args take the initializer-list form:\n$cpp")
    }

    @Test
    fun `numeric coercions map to std min max clamp`() {
        val cpp =
            transpile(
                """
                fun f(x: Int): Int = x.coerceIn(0, 10) + x.coerceAtMost(5) + x.coerceAtLeast(1)
                """,
            )
        assertTrue(cpp.contains("std::clamp(x, 0, 10)"), "coerceIn → std::clamp:\n$cpp")
        assertTrue(cpp.contains("std::min(x, 5)"), "coerceAtMost → std::min:\n$cpp")
        assertTrue(cpp.contains("std::max(x, 1)"), "coerceAtLeast → std::max:\n$cpp")
    }

    @Test
    fun `elvis with a jump RHS binds then guards`() {
        val cpp =
            transpile(
                """
                fun f(x: Int?): Int {
                    val y = x ?: return 0
                    return y
                }
                """,
            )
        assertTrue(cpp.contains("auto __ktox_opt_y = x;"), "the LHS evaluates ONCE into a temp:\n$cpp")
        assertTrue(cpp.contains("if (!__ktox_opt_y.has_value())"), "the guard checks the temp:\n$cpp")
        assertTrue(cpp.contains("const auto y = __ktox_opt_y.value();"), "the binding unwraps after the guard:\n$cpp")
        assertFalse(cpp.contains("value_or(return"), "a jump must never sit inside value_or:\n$cpp")
    }

    @Test
    fun `statement-position jump elvis emits a guard`() {
        val cpp =
            transpile(
                """
                fun f(x: Int?) {
                    x ?: return
                    println(x)
                }
                """,
            )
        assertTrue(cpp.contains("if (x == std::nullopt)"), "statement form guards on the optional:\n$cpp")
        assertFalse(cpp.contains("value_or(return"), "a jump must never sit inside value_or:\n$cpp")
    }

    @Test
    fun `an else-less when EXPRESSION emits a loud NoWhenBranchMatched fallback`() {
        // #150 parity: the expression lambda must throw, never fall off the end (UB).
        val cpp =
            transpile(
                """
            enum class Code {
                ALPHA,
                BETA,
            }

            fun pick(c: Code): Int =
                when (c) {
                    Code.ALPHA -> 1
                    Code.BETA -> 2
                }
                """,
            )
        assertTrue(cpp.contains("NoWhenBranchMatched"), "#150: the fallback must be loud:\n$cpp")
        // A RuntimeException, so `catch (e: Exception)` takes it: a std::runtime_error would slip past every
        // clause a program writes, now that the clauses name the runtime's own types.
        assertTrue(
            cpp.contains("throw ktox::NoWhenBranchMatchedException"),
            "#150: the fallback must throw, as one of Kotlin's exceptions:\n$cpp",
        )
    }
}
