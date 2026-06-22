package lua

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass

/**
 * Test transpiler that simulates an override which delegates back to the default transpiler
 * via [TranspilerContext.transpileDefault].
 *
 * This pattern — emitting a marker comment then delegating the class body rendering to the
 * default transpiler — is a common, reasonable design for transpiler overrides.  Without the
 * re-entry guard in [com.isycat.ktox.core.KtFileTranspiler.transpileElement] the
 * `context.transpileDefault(cls)` call would loop back through the annotation-override
 * dispatch and call this same transpiler again, causing an infinite recursion.
 *
 * Used in tests to verify that the guard breaks the cycle:
 *  - the marker comment `-- selfDelegating:<name>` is emitted once, and
 *  - the class body is rendered by the language-specific default class transpiler.
 */
object TestSelfDelegatingTranspiler : KtClassTranspiler {
    override fun transpileClassDeclaration(
        cls: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        context.writer.line("-- selfDelegating:$name")
        // Deliberately calls transpileDefault on the class itself.
        // Without the re-entry guard this causes an infinite loop.
        // With the guard it falls back to the default (language-specific) class transpiler.
        context.transpileDefault(cls)
    }

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    ) {}

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
        context: TranspilerContext,
    ) {}

    override fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String = ""
}
