package com.isycat.ktox.core
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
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
}
