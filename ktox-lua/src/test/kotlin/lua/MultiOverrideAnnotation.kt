package lua

import com.isycat.ktox.core.KtTranspilerOverride
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Test annotation that carries **two** [KtTranspilerOverride] entries:
 * - a [com.isycat.ktox.core.KtClassOrObjectTranspiler] for general class/object elements
 * - a [com.isycat.ktox.core.KtObjectTranspiler] for object-declaration elements specifically
 *
 * Used in tests to verify that ktox selects the most-specific override:
 * [TestObjectOverrideTranspiler] (score 3) wins over [TestClassOrObjectTranspiler] (score 2)
 * when transpiling a [org.jetbrains.kotlin.psi.KtObjectDeclaration], while
 * [TestClassOrObjectTranspiler] is used for [org.jetbrains.kotlin.psi.KtClass] elements
 * (score 2 beats the default score 1).
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@KtTranspilerOverride<KtClassOrObject>(
    transpilerClass = TestClassOrObjectTranspiler::class,
    target = AnnotationTarget.CLASS,
)
@KtTranspilerOverride<KtObjectDeclaration>(
    transpilerClass = TestObjectOverrideTranspiler::class,
    target = AnnotationTarget.CLASS,
)
annotation class MultiOverrideAnnotation
