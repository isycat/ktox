package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for C++ implicit-return semantics.
 *
 * In Kotlin, the last expression of a lambda / block / single-expression function body is
 * the implicit return value.  The C++ transpiler must preserve that by emitting `return`
 * for the last statement in each of those contexts.
 *
 * Covered scenarios:
 *  1. Single-expression function body (`fun f(): T = expr`)
 *  2. Lambda: last expression is the implicit return (e.g. inside `map`, `let`)
 *  3. `when`-as-expression with single-value branches (each branch is a plain expression)
 *  4. `when`-as-expression with block branches (last stmt in each block is the return)
 *  5. `if`-as-expression (ternary) embedded in a function body
 *  6. Block expression `run { … }` — last expr is the IIFE result
 */
class TranspilerImplicitReturnTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-implicit-return-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file)
    }

    // -------------------------------------------------------------------------
    // 1. Single-expression function body
    // -------------------------------------------------------------------------

    @Test
    fun `single-expression function body emits return`() {
        val cpp = transpileSource(
            """
            fun double(n: Int): Int = n * 2
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t double(int32_t n) {
                return n * 2;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `single-expression function body returning a string literal`() {
        val cpp = transpileSource(
            """
            fun greet(): String = "hello"
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string greet() {
                return "hello";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `single-expression function body returning a call expression`() {
        val cpp = transpileSource(
            """
            fun answer(): Int = computeAnswer()
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t answer() {
                return computeAnswer();
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 2. Lambda last-expression implicit return
    // -------------------------------------------------------------------------

    @Test
    fun `lambda last expression is implicitly returned`() {
        val cpp = transpileSource(
            """
            fun doubleAll(items: List<Int>): List<Int> {
                return items.map { n -> n * 2 }
            }
            """.trimIndent(),
        )
        // The lambda `{ n -> n * 2 }` must emit `return n * 2;` as the last statement
        assertContains(
            cpp,
            """
                return n * 2;
            """.trimIndent(),
        )
        // And must NOT emit a bare `n * 2;` statement without return
        assertFalse(
            cpp.contains(Regex("""^\s*n \* 2;""", RegexOption.MULTILINE)),
            "Lambda body last expression must be returned, not emitted as a bare statement",
        )
    }

    @Test
    fun `multi-statement lambda last expression is implicitly returned`() {
        val cpp = transpileSource(
            """
            fun process(items: List<Int>): List<Int> {
                return items.map { n ->
                    val doubled = n * 2
                    doubled + 1
                }
            }
            """.trimIndent(),
        )
        // All-but-last statements are normal declarations
        assertContains(cpp, "const auto doubled = n * 2;")
        // Last expression must be returned
        assertContains(
            cpp,
            """
                return doubled + 1;
            """.trimIndent(),
        )
    }

    @Test
    fun `lambda with only a declaration as last statement does not emit spurious return`() {
        // A lambda whose last statement is a `val` declaration has no return value (Unit).
        val cpp = transpileSource(
            """
            fun sideEffect(items: List<Int>) {
                items.forEach { n ->
                    val x = n + 1
                }
            }
            """.trimIndent(),
        )
        // A `val` declaration should NOT be wrapped in `return`
        assertFalse(
            cpp.contains("return const auto"),
            "val declaration must never be wrapped in `return`",
        )
    }

    // -------------------------------------------------------------------------
    // 3. when-as-expression with single-value branches
    // -------------------------------------------------------------------------

    @Test
    fun `when expression with subject and single-value branches emits IIFE with returns`() {
        val cpp = transpileSource(
            """
            fun describe(n: Int): String = when (n) {
                1 -> "one"
                2 -> "two"
                else -> "other"
            }
            """.trimIndent(),
        )
        // Should be an IIFE
        assertContains(cpp, "[&]()")
        // Each branch must have `return`
        assertContains(cpp, """return "one";""")
        assertContains(cpp, """return "two";""")
        assertContains(cpp, """return "other";""")
    }

    @Test
    fun `when expression without subject and single-value branches emits IIFE with returns`() {
        val cpp = transpileSource(
            """
            fun classify(n: Int): String = when {
                n < 0 -> "negative"
                n == 0 -> "zero"
                else -> "positive"
            }
            """.trimIndent(),
        )
        assertContains(cpp, "[&]()")
        assertContains(cpp, """return "negative";""")
        assertContains(cpp, """return "zero";""")
        assertContains(cpp, """return "positive";""")
    }

    // -------------------------------------------------------------------------
    // 4. when-as-expression with block branches
    // -------------------------------------------------------------------------

    @Test
    fun `when expression block branch last expression is implicitly returned`() {
        val cpp = transpileSource(
            """
            fun compute(n: Int): Int = when (n) {
                1 -> {
                    val x = 10
                    x + 5
                }
                else -> 0
            }
            """.trimIndent(),
        )
        // The block branch must emit the declaration, then `return x + 5;`
        assertContains(cpp, "const auto x = 10;")
        assertContains(
            cpp,
            """
                return x + 5;
            """.trimIndent(),
        )
        // The `else` branch must also return
        assertContains(cpp, "return 0;")
        // Must NOT emit `x + 5;` as a bare statement
        assertFalse(
            cpp.contains(Regex("""^\s*x \+ 5;""", RegexOption.MULTILINE)),
            "Block branch last expression must be returned, not emitted as a bare statement",
        )
    }

    @Test
    fun `when expression multi-statement block branch emits all stmts then return last`() {
        val cpp = transpileSource(
            """
            fun verbose(n: Int): String = when {
                n > 0 -> {
                    val msg = "positive"
                    val suffix = "!"
                    msg + suffix
                }
                else -> "non-positive"
            }
            """.trimIndent(),
        )
        assertContains(cpp, "const auto msg =")
        assertContains(cpp, "const auto suffix =")
        assertContains(
            cpp,
            """
                return msg + suffix;
            """.trimIndent(),
        )
        assertContains(cpp, """return "non-positive";""")
    }

    // -------------------------------------------------------------------------
    // 5. if-as-expression (ternary)
    // -------------------------------------------------------------------------

    @Test
    fun `if expression used as a value emits ternary`() {
        val cpp = transpileSource(
            """
            fun maxOf(a: Int, b: Int): Int = if (a > b) a else b
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t maxOf(int32_t a, int32_t b) {
                return (a > b ? a : b);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `if expression assigned to val emits ternary`() {
        val cpp = transpileSource(
            """
            fun test(x: Int): Int {
                val result = if (x > 0) x else -x
                return result
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            int32_t test(int32_t x) {
                const auto result = (x > 0 ? x : -x);
                return result;
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 6. Block expression (run { }) — last expr is IIFE result
    // -------------------------------------------------------------------------

    @Test
    fun `block expression last expression is implicitly returned from IIFE`() {
        val cpp = transpileSource(
            """
            fun test(): Int {
                val result = run {
                    val a = 3
                    val b = 4
                    a + b
                }
                return result
            }
            """.trimIndent(),
        )
        // The IIFE must contain the intermediate decls and then `return a + b;`
        assertContains(cpp, "const auto a = 3;")
        assertContains(cpp, "const auto b = 4;")
        assertContains(
            cpp,
            """
                return a + b;
            """.trimIndent(),
        )
        // Must NOT emit `a + b;` as a bare statement
        assertFalse(
            cpp.contains(Regex("""^\s*a \+ b;""", RegexOption.MULTILINE)),
            "IIFE last expression must be returned, not a bare statement",
        )
    }
}
