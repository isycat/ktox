package lua

import com.isycat.ktox.core.KtTranspilerOverride
import org.jetbrains.kotlin.psi.KtClassOrObject

/**
 * Test annotation that provides a single [com.isycat.ktox.core.KtClassOrObjectTranspiler]
 * override, applicable to both class and object declarations.
 *
 * Used in tests to verify that a single annotation handles both element kinds via the
 * shared [KtClassOrObjectTranspiler] interface.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@KtTranspilerOverride<KtClassOrObject>(
    transpilerClass = TestClassOrObjectTranspiler::class,
    target = AnnotationTarget.CLASS,
)
annotation class ClassOrObjectAnnotation
