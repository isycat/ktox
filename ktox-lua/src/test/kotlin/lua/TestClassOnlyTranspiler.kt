package lua

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass

/**
 * Test transpiler that implements [KtClassTranspiler] and emits a distinctive marker comment —
 * used in tests to verify that class-specific [KtClassTranspiler] overrides route only
 * [org.jetbrains.kotlin.psi.KtClass] elements and that they outrank a
 * [com.isycat.ktox.core.KtClassOrObjectTranspiler] override (score 3 vs score 2) in
 * best-match selection.
 */
object TestClassOnlyTranspiler : KtClassTranspiler {
    override fun transpileClassDeclaration(cls: KtClass, name: String, context: TranspilerContext) {
        context.writer.line("-- classOnly:$name")
        transpileBodyDeclarations(cls, context)
    }

    override fun transpileInterfaceDeclaration(iface: KtClass, name: String, context: TranspilerContext) {}

    override fun transpileEnumClassDeclaration(enum: KtClass, name: String, context: TranspilerContext) {}

    override fun transpileConstructorCall(call: KtCallExpression, context: TranspilerContext): String = ""
}
