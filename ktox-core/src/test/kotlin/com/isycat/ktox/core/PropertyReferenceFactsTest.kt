package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What core asks of a callable reference before it writes the lambda the reference means
 * ([KtoxLoweringPass.lowerPropertyReferences]): which property references are READS whose value is a function, and
 * which bound references hold a receiver the program computes. A reference flowing into a `kotlin.reflect` slot - the
 * panorama layout DSL's `bind ::content`, typed `KMutableProperty0` - is a reflection handle the program hands on, and
 * stays a reference; the conformance corpus (propertyreferences/) says the reads answer right.
 */
class PropertyReferenceFactsTest {
    private lateinit var parser: KotlinParser
    private lateinit var tempDir: File
    private lateinit var file: KtFile

    @Before
    fun setUp() {
        parser = KotlinParser()
        tempDir = Files.createTempDirectory("ktox-property-reference-facts").toFile()
        file = parser.parseFile(File(tempDir, "References.kt").apply { writeText(SOURCE.trimIndent()) })
    }

    @After
    fun tearDown() {
        parser.close()
        tempDir.deleteRecursively()
    }

    private fun referencesIn(function: String): List<KtCallableReferenceExpression> =
        file
            .collectDescendantsOfType<KtNamedFunction>()
            .first { it.name == function }
            .collectDescendantsOfType<KtCallableReferenceExpression>()

    @Test
    fun `a property reference whose value is a function is a read of the property`() {
        assertEquals("kotlin.Int", KtoxAnalysis.propertyReadOfReference(referencesIn("asFunction").single())?.typeFqn)
        assertEquals("kotlin.Int", KtoxAnalysis.propertyReadOfReference(referencesIn("asValue").single())?.typeFqn)
        assertEquals("kotlin.Int", KtoxAnalysis.propertyReadOfReference(referencesIn("boundAsFunction").single())?.typeFqn)
    }

    @Test
    fun `a property reference flowing into a kotlin reflect slot stays a reference`() {
        assertNull(KtoxAnalysis.propertyReadOfReference(referencesIn("build").single()), "the layout DSL's bind ::content")
        assertNull(KtoxAnalysis.propertyReadOfReference(referencesIn("asReflection").single()), "a KProperty0 local")
    }

    @Test
    fun `a function reference and an unbound one are no property read`() {
        assertNull(KtoxAnalysis.propertyReadOfReference(referencesIn("functionReference").single()))
        assertNull(KtoxAnalysis.propertyReadOfReference(referencesIn("unbound").single()), "Type::n is the unbound rewrite's")
    }

    @Test
    fun `a bound reference holds a receiver the program computes and reads a stable one where it is called`() {
        val (computed, parameter, reassigned, fixed) = referencesIn("held")
        assertTrue(KtoxAnalysis.referenceHoldsReceiver(computed), "mk()::asValue")
        assertFalse(KtoxAnalysis.referenceHoldsReceiver(parameter), "box::asValue")
        assertTrue(KtoxAnalysis.referenceHoldsReceiver(reassigned), "a var local")
        assertFalse(KtoxAnalysis.referenceHoldsReceiver(fixed), "a val local")
        val (fixedProperty, lateProperty, getterProperty, throughFixed) = referencesIn("members")
        assertFalse(KtoxAnalysis.referenceHoldsReceiver(fixedProperty), "a final val property")
        assertTrue(KtoxAnalysis.referenceHoldsReceiver(lateProperty), "a lateinit var property")
        assertTrue(KtoxAnalysis.referenceHoldsReceiver(getterProperty), "a val with a getter of its own")
        assertFalse(KtoxAnalysis.referenceHoldsReceiver(throughFixed), "a final val read through a final val")
    }

    companion object {
        private const val SOURCE = """
            import kotlin.reflect.KMutableProperty0
            import kotlin.reflect.KProperty0

            class Panel

            class View {
                var content: Panel? = null
                val n = 1

                infix fun Panel.bind(p: KMutableProperty0<Panel?>) {}

                fun read(f: () -> Int): Int = f()

                fun build() {
                    Panel() bind ::content
                }

                fun asFunction(): Int = read(::n)

                fun asValue(): Int {
                    val v = ::n
                    return v()
                }

                fun asReflection(): String {
                    val r: KProperty0<Int> = ::n
                    return r.toString()
                }

                fun functionReference(): () -> Int = ::asValue

                fun unbound(): (View) -> Int = View::n
            }

            var made = 0

            fun mk(): View {
                made++
                return View()
            }

            fun boundAsFunction(view: View): Int = view.read(view::n)

            class Owner {
                val view = View()
                lateinit var late: View
                val fresh: View get() = View()
                val nested = Owner2()

                fun members() {
                    val a = view::asValue
                    val b = late::asValue
                    val c = fresh::asValue
                    val d = nested.view::asValue
                }
            }

            class Owner2 {
                val view = View()
            }

            fun held(box: View) {
                var w = box
                val v = box
                val a = mk()::asValue
                val b = box::asValue
                val c = w::asValue
                val d = v::asValue
                w = View()
            }
        """
    }
}
