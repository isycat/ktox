package lua

import com.isycat.ktox.core.KtClassOrObjectTranspiler
import com.isycat.ktox.core.KtElementTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtClassOrObject

/**
 * Test transpiler that implements [KtClassOrObjectTranspiler] and emits a distinctive
 * marker comment — used in tests to verify that annotation-driven overrides route both
 * class and object declarations through a shared [KtClassOrObjectTranspiler].
 *
 * Also implements [KtElementTranspiler]`<KtClassOrObject>` so it can be referenced in
 * `@KtTranspilerOverride<KtClassOrObject>` annotations, which require the transpiler class
 * to satisfy the [KtElementTranspiler] type constraint.
 */
object TestClassOrObjectTranspiler : KtElementTranspiler<KtClassOrObject>, KtClassOrObjectTranspiler {
    override fun transpileClassOrObject(
        element: KtClassOrObject,
        name: String,
        context: TranspilerContext,
    ) {
        context.writer.line("-- classOrObject:$name")
        transpileBodyDeclarations(element, context)
    }
}
