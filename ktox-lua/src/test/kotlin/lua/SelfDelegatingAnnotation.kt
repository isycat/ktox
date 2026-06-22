package lua

import com.isycat.ktox.core.KtTranspilerOverride
import org.jetbrains.kotlin.psi.KtClass

/**
 * Test annotation that triggers [TestSelfDelegatingTranspiler].
 *
 * Used to verify that when a [com.isycat.ktox.core.KtClassTranspiler] override calls
 * [com.isycat.ktox.core.TranspilerContext.transpileDefault] on the class it is currently
 * processing, the re-entry guard in
 * [com.isycat.ktox.core.KtFileTranspiler.transpileElement] breaks the cycle rather
 * than allowing an infinite recursion.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@KtTranspilerOverride<KtClass>(
    transpilerClass = TestSelfDelegatingTranspiler::class,
    target = AnnotationTarget.CLASS,
)
annotation class SelfDelegatingAnnotation
