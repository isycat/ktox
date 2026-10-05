package lua

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass

/** Test transpiler lowering every call site of [callSite] - its constructor's and its function's - to a marker. */
object TestCallSiteTranspiler : KtClassTranspiler {
    override fun transpileClassDeclaration(cls: KtClass, name: String, context: TranspilerContext) {}

    override fun transpileInterfaceDeclaration(iface: KtClass, name: String, context: TranspilerContext) {}

    override fun transpileEnumClassDeclaration(enum: KtClass, name: String, context: TranspilerContext) {}

    override fun transpileConstructorCall(call: KtCallExpression, context: TranspilerContext): String =
        "callSite:new(\"lowered ${call.valueArguments.size}\")"
}
