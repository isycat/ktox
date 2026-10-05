package lua

import com.isycat.ktox.core.KtTranspilerOverride
import org.jetbrains.kotlin.psi.KtClass

/**
 * Test annotation routing a class's call sites through [TestCallSiteTranspiler] - the shape ktox-dota-lib's `ktFunction`
 * takes: a class and a top-level function of its name, every call of either lowered by the class's transpiler.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@KtTranspilerOverride<KtClass>(
    transpilerClass = TestCallSiteTranspiler::class,
    target = AnnotationTarget.CLASS,
)
annotation class CallSiteAnnotation

/** A class whose call sites [TestCallSiteTranspiler] lowers. */
@CallSiteAnnotation
class callSite(val text: String)

/** A function of the class's name, which the frontend binds `callSite(3)` to. */
fun callSite(count: Int): callSite = callSite("x".repeat(count))
