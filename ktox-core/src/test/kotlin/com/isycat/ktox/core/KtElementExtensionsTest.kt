package com.isycat.ktox.core

import org.jetbrains.kotlin.cli.jvm.compiler.TopDownAnalyzerFacadeForJVM
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.resolve.BindingContext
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

    private fun analyze(source: String): Pair<KtFile, BindingContext> {
        val ktFile = parser.psiFactory.createFile("Test.kt", source)

        val configuration =
            org.jetbrains.kotlin.config.CompilerConfiguration().apply {
                put(
                    org.jetbrains.kotlin.cli.common.CLIConfigurationKeys.MESSAGE_COLLECTOR_KEY,
                    org.jetbrains.kotlin.cli.common.messages.MessageCollector.NONE,
                )
                put(org.jetbrains.kotlin.config.CommonConfigurationKeys.MODULE_NAME, "test-module")
            }

        val result =
            TopDownAnalyzerFacadeForJVM.analyzeFilesWithJavaIntegration(
                parser.project,
                listOf(ktFile),
                org.jetbrains.kotlin.cli.jvm.compiler
                    .CliBindingTrace(parser.project),
                configuration,
                { _ -> org.jetbrains.kotlin.load.kotlin.PackagePartProvider.Empty },
            )
        return ktFile to result.bindingContext
    }

    @Test
    fun `isConstructorCall returns false with empty binding context`() {
        val call = parser.psiFactory.createExpression("MyClass()") as KtCallExpression
        assertFalse(call.isConstructorCall(BindingContext.EMPTY))
    }

    @Test
    fun `isConstructorCall identifies class constructor`() {
        val (file, context) =
            analyze(
                """
                class MyClass
                fun test() {
                    val x = MyClass()
                }
                """.trimIndent(),
            )

        val call = file.collectDescendantsOfType<KtCallExpression>().find { it.text == "MyClass()" }!!
        assertTrue(call.isConstructorCall(context))
    }

    @Test
    fun `isConstructorCall identifies secondary constructor`() {
        val (file, context) =
            analyze(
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
        assertTrue(call.isConstructorCall(context))
    }

    @Test
    fun `isConstructorCall returns false for regular function call`() {
        val (file, context) =
            analyze(
                """
                fun myFunction() {}
                fun test() {
                    myFunction()
                }
                """.trimIndent(),
            )

        val call = file.collectDescendantsOfType<KtCallExpression>().find { it.text == "myFunction()" }!!
        assertFalse(call.isConstructorCall(context))
    }

    @Test
    fun `isConstructorCall returns false for member function call`() {
        val (file, context) =
            analyze(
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
        assertFalse(call.isConstructorCall(context))
    }

    @Test
    fun `isConstructorCall returns false for member function call uppercase`() {
        val (file, context) =
            analyze(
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
        assertFalse(call.isConstructorCall(context))
    }

    @Test
    fun `isConstructorCall identifies custom class constructor`() {
        val (file, context) =
            analyze(
                """
                class OtherClass
                fun test() {
                    val other = OtherClass()
                }
                """.trimIndent(),
            )

        val call = file.collectDescendantsOfType<KtCallExpression>().find { it.text.contains("OtherClass") }!!
        assertTrue(call.isConstructorCall(context))
    }
}
