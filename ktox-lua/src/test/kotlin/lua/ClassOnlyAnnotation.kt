package lua

import com.isycat.ktox.core.KtTranspilerOverride
import org.jetbrains.kotlin.psi.KtClass

/**
 * Test annotation that provides a single [com.isycat.ktox.core.KtClassTranspiler] override,
 * applicable only to [org.jetbrains.kotlin.psi.KtClass] elements.
 *
 * Used in tests to verify that:
 * - Class-specific [KtClassTranspiler] overrides still work as before (old behavior).
 * - In a multi-override scenario, a [KtClassTranspiler] (score 3) outranks a
 *   [com.isycat.ktox.core.KtClassOrObjectTranspiler] (score 2) for class elements.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@KtTranspilerOverride<KtClass>(
    transpilerClass = TestClassOnlyTranspiler::class,
    target = AnnotationTarget.CLASS,
)
annotation class ClassOnlyAnnotation
