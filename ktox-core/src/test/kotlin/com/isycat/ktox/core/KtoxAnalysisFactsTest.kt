package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The frontend facts the lowering keys its stdlib and receiver decisions on, asked directly of
 * the descriptors: which callees are the standard library's, which receivers it owns outright,
 * which constructions and type references are the runtime's, which bare references bind an
 * extension through the innermost `this`, and which implicit `this` a bare member call
 * dispatches on. Each is pinned for the stdlib shape AND the program's own shape of the same
 * spelling — a program class named `List` or `CharSequence`, a program `max`, a program
 * `operator fun invoke` — because the name-keyed checks these replaced could not tell them apart.
 */
class KtoxAnalysisFactsTest {
    private lateinit var parser: KotlinParser
    private lateinit var tempDir: File
    private lateinit var file: KtFile

    @Before
    fun setUp() {
        parser = KotlinParser()
        tempDir = Files.createTempDirectory("ktox-analysis-facts").toFile()
        file = parser.parseFile(File(tempDir, "Facts.kt").apply { writeText(SOURCE.trimIndent()) })
    }

    @After
    fun tearDown() {
        parser.close()
        tempDir.deleteRecursively()
    }

    private inline fun <reified T : KtExpression> expression(text: String): T =
        file.collectDescendantsOfType<T>().first { it.text == text }

    private fun receiverOf(dotted: String): KtExpression = expression<KtDotQualifiedExpression>(dotted).receiverExpression

    private fun call(text: String): KtCallExpression = expression(text)

    private fun binary(text: String): KtBinaryExpression = expression(text)

    private fun castType(text: String): KtTypeReference = expression<KtBinaryExpressionWithTypeRHS>(text).right!!

    private fun referenceIn(function: String): KtCallableReferenceExpression =
        file
            .collectDescendantsOfType<KtNamedFunction>()
            .first { it.name == function }
            .collectDescendantsOfType<KtCallableReferenceExpression>()
            .first()

    private fun classNamed(name: String): KtClassOrObject = file.collectDescendantsOfType<KtClassOrObject>().first { it.name == name }

    @Test
    fun `a receiver the standard library owns is a scalar or a collection, map or sequence classifier of the runtime's`() {
        for (owned in listOf("xs.isEmpty()", "m.isEmpty()", "hm.isEmpty()", "seq.count()", "s.isEmpty()", "n.toString()")) {
            assertTrue(KtoxAnalysis.isStandardLibraryOwnedReceiver(receiverOf(owned)), "$owned is the stdlib's receiver")
        }
        for (own in listOf("cs.toString()", "ring.count()", "any.toString()", "cmp.compareTo(1)", "arr.count()")) {
            assertFalse(KtoxAnalysis.isStandardLibraryOwnedReceiver(receiverOf(own)), "$own is not a receiver the stdlib owns outright")
        }
    }

    @Test
    fun `a call is the standard library's by its descriptor, never through a value or a program declaration`() {
        assertTrue(KtoxAnalysis.resolvesToStandardLibrary(call("listOf(1)")))
        assertTrue(KtoxAnalysis.resolvesToStandardLibrary(call("truncate(2.5)")), "an explicit kotlin.math import is still the stdlib's function")
        assertFalse(KtoxAnalysis.resolvesToStandardLibrary(call("max(1, 2)")), "the program's own max")
        assertFalse(KtoxAnalysis.resolvesToStandardLibrary(call("total()")), "the program's own extension on a stdlib type")
        assertFalse(KtoxAnalysis.resolvesToStandardLibrary(call("fn(3)")), "a call through a function value is the value's")
        assertFalse(KtoxAnalysis.resolvesToStandardLibrary(call("d(3)")), "a call through the program's invoke operator")
        assertTrue(KtoxAnalysis.infixResolvesToStandardLibrary(binary("0 until 9")))
        assertTrue(KtoxAnalysis.infixResolvesToStandardLibrary(binary("0 until 9 step 3")))
        assertFalse(KtoxAnalysis.infixResolvesToStandardLibrary(binary("ruler step 2")), "the program's own infix step")
    }

    @Test
    fun `a construction is the runtime's by the constructed class, through a typealias too`() {
        assertEquals(true, KtoxAnalysis.constructsRuntimeOwnedClass(call("Pair(1, 2)")))
        assertEquals(true, KtoxAnalysis.constructsRuntimeOwnedClass(call("HashMap<String, Int>()")), "the JDK's class behind the alias")
        assertEquals(true, KtoxAnalysis.constructsRuntimeOwnedClass(call("ArrayList<Int>()")))
        assertEquals(true, KtoxAnalysis.constructsRuntimeOwnedClass(call("StringBuilder()")))
        assertEquals(false, KtoxAnalysis.constructsRuntimeOwnedClass(call("Bag()")), "the program's own class")
        assertNull(KtoxAnalysis.constructsRuntimeOwnedClass(call("listOf(1)")), "not a constructor")
    }

    @Test
    fun `a type reference is the runtime's by its classifier and a type parameter is nobody's`() {
        assertEquals(true, KtoxAnalysis.isRuntimeOwnedType(castType("any as? String")))
        assertEquals(true, KtoxAnalysis.isRuntimeOwnedType(castType("any as? List<Int>")))
        assertEquals(true, KtoxAnalysis.isRuntimeOwnedType(castType("any as? HashMap<String, Int>")))
        assertEquals(false, KtoxAnalysis.isRuntimeOwnedType(castType("any as? Bag")))
        assertEquals(false, KtoxAnalysis.isRuntimeOwnedType(castType("any as? CharSequence")), "the program's class named like a built-in")
        assertNull(KtoxAnalysis.isRuntimeOwnedType(castType("x as? T")))
    }

    @Test
    fun `a bare reference binds an extension through the innermost this or not at all`() {
        assertEquals(true, KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("own")), "the class is of the receiver type")
        assertEquals(true, KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("viaExt")), "the extension body's receiver")
        assertEquals(false, KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("viaOuter")), "an outer class's this is not the innermost")
        assertNull(KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("ownMember")), "a member reference")
        assertNull(KtoxAnalysis.bareExtensionReferenceBindsInnermostThis(referenceIn("ownTop")), "a top-level function reference")
    }

    @Test
    fun `a function value's invoke is told by its descriptor from the program's own invoke operator`() {
        assertTrue(KtoxAnalysis.invokesReceiverFunctionValue(call("ctxFn()")), "a receiver function value called on its receiver")
        assertFalse(KtoxAnalysis.invokesReceiverFunctionValue(call("fn(3)")), "a plain function value")
        assertFalse(KtoxAnalysis.invokesReceiverFunctionValue(call("d(3)")), "the program's invoke operator")
        assertEquals("Doubler", KtoxAnalysis.operatorInvokeOwner(call("d(3)")))
        assertNull(KtoxAnalysis.operatorInvokeOwner(call("fn(3)")), "a function type's invoke is a plain call")
        assertNull(KtoxAnalysis.operatorInvokeOwner(call("invoke(4)")), "an explicit invoke is already a method call")
    }

    @Test
    fun `a bare member call names the class whose implicit this it dispatches on`() {
        val briefing = classNamed("Briefing")
        assertSame(briefing, KtoxAnalysis.resolvedCallee(call("objective(\"b\")"))?.implicitReceiverClass, "the class's own inherited member")
        assertSame(briefing, KtoxAnalysis.resolvedCallee(call("objective(\"d\")"))?.implicitReceiverClass, "the outer class's this from an inner class")
        assertNull(KtoxAnalysis.resolvedCallee(call("total()"))?.implicitReceiverClass, "a receiver the call spells")
    }

    private companion object {
        val SOURCE =
            """
            import kotlin.math.truncate

            open class Base

            fun Base.f(): String = "ext"

            fun f(x: Int): String = "top:" + x

            class Ring : Iterable<Int> {
                override fun iterator(): Iterator<Int> = listOf(1).iterator()
            }

            class CharSequence

            class Bag {
                val units: List<Int> = listOf(1, 2)
            }

            class Doubler {
                operator fun invoke(x: Int): String = "twice:" + (x * 2)
            }

            class Ctx(val n: Int)

            class Ruler(val marks: Int)

            infix fun Ruler.step(n: Int): String = "ruler:" + marks + "/" + n

            fun max(a: Int, b: Int): String = "user-max:" + a + "/" + b

            fun List<Int>.total(): Int = sum()

            open class Module {
                fun objective(id: String): String = id
            }

            class Briefing : Module() {
                fun build(): String = objective("b")

                inner class Deep {
                    fun reach(): String = objective("d")
                }
            }

            class V : Base() {
                fun f(s: String): String = "mem:" + s

                fun own(): () -> String = ::f

                fun ownMember(): (String) -> String = ::f

                fun ownTop(): (Int) -> String = ::f

                inner class In {
                    fun viaOuter(): () -> String = ::f
                }
            }

            fun Base.viaExt(): () -> String = ::f

            fun <T> cast(x: Any?): T? = x as? T

            fun receivers(
                xs: List<Int>,
                m: Map<String, Int>,
                hm: HashMap<String, Int>,
                seq: Sequence<Int>,
                s: String,
                n: Int,
                cs: CharSequence,
                ring: Ring,
                any: Any,
                cmp: Comparable<Int>,
                arr: Array<Int>,
                d: Doubler,
                fn: (Int) -> String,
                ctxFn: Ctx.() -> String,
                ruler: Ruler,
            ): String {
                xs.isEmpty()
                m.isEmpty()
                hm.isEmpty()
                seq.count()
                s.isEmpty()
                n.toString()
                cs.toString()
                ring.count()
                any.toString()
                cmp.compareTo(1)
                arr.count()
                listOf(1)
                truncate(2.5)
                max(1, 2)
                xs.total()
                fn(3)
                d(3)
                d.invoke(4)
                Ctx(5).ctxFn()
                for (i in 0 until 9 step 3) {
                    println(i)
                }
                ruler step 2
                Pair(1, 2)
                HashMap<String, Int>()
                ArrayList<Int>()
                StringBuilder()
                Bag()
                val a = any as? String
                val b = any as? List<Int>
                val c = any as? HashMap<String, Int>
                val e = any as? Bag
                val g = any as? CharSequence
                return "" + a + b + c + e + g
            }
            """
    }
}
