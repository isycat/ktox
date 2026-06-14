package lua

import com.isycat.ktox.core.KtTranspilerOverride
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject

/**
 * Test annotation that carries **two** [KtTranspilerOverride] entries:
 * - a [com.isycat.ktox.core.KtClassTranspiler] for class-only elements (score 3)
 * - a [com.isycat.ktox.core.KtClassOrObjectTranspiler] for general class/object elements (score 2)
 *
 * Used in tests to verify the best-match scoring when both a class-specific and a shared
 * class-or-object override are present on the same annotation:
 * - For [org.jetbrains.kotlin.psi.KtClass]: [TestClassOnlyTranspiler] wins (score 3 > score 2).
 * - For [org.jetbrains.kotlin.psi.KtObjectDeclaration]: [TestClassOrObjectTranspiler] wins
 *   (score 2 is the best available, since [KtClassTranspiler] does not match objects).
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@KtTranspilerOverride<KtClass>(
    transpilerClass = TestClassOnlyTranspiler::class,
    target = AnnotationTarget.CLASS,
)
@KtTranspilerOverride<KtClassOrObject>(
    transpilerClass = TestClassOrObjectTranspiler::class,
    target = AnnotationTarget.CLASS,
)
annotation class ClassAndClassOrObjectAnnotation
