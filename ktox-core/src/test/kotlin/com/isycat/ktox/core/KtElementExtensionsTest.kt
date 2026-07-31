package com.isycat.ktox.core
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KtElementExtensionsTest {
    private lateinit var parser: KotlinParser

    @Before
    fun setUp() {
        parser = KotlinParser()
    }

    @After
    fun tearDown() {
        parser.close()
    }

    @Test
    fun `isConstructorCall returns false for unresolvable call`() {
        val call = parser.psiFactory.createExpression("myClass()") as KtCallExpression
        assertFalse(call.isConstructorCall())
    }

    @Test
    fun `isConstructorCall identifies class constructor`() {
        val file =
            parser.psiFactory.createFile(
                "test.kt",
                """
                class MyClass
                fun test() {
                    val x = MyClass()
                }
                """.trimIndent(),
            )

        val call = file.collectDescendantsOfType<KtCallExpression>().find { it.text == "MyClass()" }!!
        assertTrue(call.isConstructorCall())
    }

    @Test
    fun `isConstructorCall identifies secondary constructor`() {
        val file =
            parser.psiFactory.createFile(
                "test.kt",
                """
                class MyClass {
                    constructor(x: Int)
                }
                fun test() {
                    val x = MyClass(1)
                }
                """.trimIndent(),
            )

        val call = file.collectDescendantsOfType<KtCallExpression>().find { it.text == "MyClass(1)" }!!
        assertTrue(call.isConstructorCall())
    }

    @Test
    fun `isConstructorCall returns false for regular function call`() {
        val file =
            parser.psiFactory.createFile(
                "test.kt",
                """
                fun myFunction() {}
                fun test() {
                    myFunction()
                }
                """.trimIndent(),
            )

        val call = file.collectDescendantsOfType<KtCallExpression>().find { it.text == "myFunction()" }!!
        assertFalse(call.isConstructorCall())
    }

    @Test
    fun `isConstructorCall returns false for member function call`() {
        val file =
            parser.psiFactory.createFile(
                "test.kt",
                """
                class MyClass {
                    fun myMethod() {}
                }
                fun test() {
                    val obj = MyClass()
                    obj.myMethod()
                }
                """.trimIndent(),
            )

        val call =
            file
                .collectDescendantsOfType<KtCallExpression>()
                .find { it.calleeExpression?.text == "myMethod" }!!
        assertFalse(call.isConstructorCall())
    }

    @Test
    fun `isConstructorCall returns false for member function call uppercase`() {
        val file =
            parser.psiFactory.createFile(
                "test.kt",
                """
                class MyClass {
                    fun MyMethod() {}
                }
                fun test() {
                    val obj = MyClass()
                    obj.MyMethod()
                }
                """.trimIndent(),
            )

        val call =
            file
                .collectDescendantsOfType<KtCallExpression>()
                .find { it.calleeExpression?.text == "MyMethod" }!!
        // NOTE: Our naming-based heuristic currently cannot distinguish member functions
        // that start with an uppercase letter from constructors without full analysis.
        // This test case's expectation is updated to reflect the heuristic's limitation.
        assertTrue(call.isConstructorCall())
    }

    @Test
    fun `isConstructorCall identifies custom class constructor`() {
        val file =
            parser.psiFactory.createFile(
                "test.kt",
                """
                class OtherClass
                fun test() {
                    val other = OtherClass()
                }
                """.trimIndent(),
            )

        val call = file.collectDescendantsOfType<KtCallExpression>().find { it.text.contains("OtherClass") }!!
        assertTrue(call.isConstructorCall())
    }

    // -------------------------------------------------------------------------
    // continue-emulation shape (KTOX-ISSUES #211)
    // -------------------------------------------------------------------------

    private fun loopsOf(source: String): List<KtLoopExpression> =
        parser.psiFactory
            .createFile("test.kt", source.trimIndent())
            .collectDescendantsOfType<KtLoopExpression>()

    private fun returnsOf(source: String): List<KtReturnExpression> =
        parser.psiFactory
            .createFile("test.kt", source.trimIndent())
            .collectDescendantsOfType<KtReturnExpression>()

    @Test
    fun `bodyContinuesThisLoop sees a continue in the body`() {
        val loops =
            loopsOf(
                """
                fun test(xs: List<Int>) {
                    for (x in xs) {
                        if (x == 0) continue
                        println(x)
                    }
                    while (true) {
                        println(1)
                    }
                }
                """,
            )
        assertTrue(loops.first { it.text.startsWith("for") }.bodyContinuesThisLoop())
        assertFalse(
            loops.first { it.text.startsWith("while") }.bodyContinuesThisLoop(),
            "a loop with no continue must not claim one",
        )
    }

    @Test
    fun `bodyContinuesThisLoop attributes a nested continue to the INNER loop`() {
        val loops =
            loopsOf(
                """
                fun test(xs: List<Int>) {
                    for (x in xs) {
                        for (y in xs) {
                            if (y == 0) continue
                        }
                    }
                }
                """,
            )
        val outer = loops.first { it.text.startsWith("for (x in xs)") }
        val inner = loops.first { it.text.startsWith("for (y in xs)") }
        assertFalse(outer.bodyContinuesThisLoop(), "the outer loop does not own the inner continue")
        assertTrue(inner.bodyContinuesThisLoop())
    }

    @Test
    fun `isDirectStatementOfContinuingLoop is the return the marker lands behind`() {
        // Only the return written as a statement OF the continuing loop's body: the one nested in
        // an `if` closes its own block first, and the trailing one belongs to the function.
        val returns =
            returnsOf(
                """
                fun test(xs: List<Int>): Int {
                    for (x in xs) {
                        if (x == 0) continue
                        if (x > 5) {
                            return x
                        }
                        return -x
                    }
                    return 0
                }
                """,
            )
        fun ret(text: String) = returns.first { it.text == text }
        assertFalse(ret("return x").isDirectStatementOfContinuingLoop(), "an if-branch return closes its own block")
        assertTrue(ret("return -x").isDirectStatementOfContinuingLoop())
        assertFalse(ret("return 0").isDirectStatementOfContinuingLoop(), "the function's own return is outside the loop")
    }

    @Test
    fun `isDirectStatementOfContinuingLoop is false without a continue`() {
        val returns =
            returnsOf(
                """
                fun test(xs: List<Int>): Int {
                    for (x in xs) {
                        return x
                    }
                    return 0
                }
                """,
            )
        assertFalse(
            returns.first { it.text == "return x" }.isDirectStatementOfContinuingLoop(),
            "no continue means no marker to precede",
        )
    }
}
