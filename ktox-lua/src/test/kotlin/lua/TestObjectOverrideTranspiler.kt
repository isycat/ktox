package lua

import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Test transpiler for [KtObjectDeclaration] elements — emits a distinctive marker comment.
 * Used in multi-override tests to verify that a [KtObjectTranspiler] override wins over a
 * [com.isycat.ktox.core.KtClassOrObjectTranspiler] override when transpiling an object.
 */
object TestObjectOverrideTranspiler : KtObjectTranspiler {
    override fun transpileObjectDeclaration(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        context.writer.line("-- objectOverride:${element.name}")
        transpileObjectMembers(element, context)
    }
}
