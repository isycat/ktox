package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtQualifiedExpression

/**
 * The PSI LOWERING pass — rewritten-PSI-as-IR. Core resolves `@NativeName` (via [KtoxResolution],
 * emission-free) and REWRITES the tree before any language module sees it, so the source name no longer
 * exists downstream: a language module cannot get the wrong name because it isn't there. Language modules
 * render; they never resolve ("a language module should never know something by two names").
 *
 * Increment 2 (current): DOT/SAFE-CALL CALLEE renames — `recv.func(args)` whose callee resolves to an
 * explicit `@NativeName` (receiver-scoped, overload-aware) gets its callee identifier physically replaced
 * with the final name. Only USE sites are rewritten, never declarations (declarations keep their
 * annotations for other files' resolution).
 *
 * Hostile names: a final name that isn't a plain identifier is emitted as a BACKTICK-quoted identifier
 * (`` `$foo` `` — `getReferencedName()` strips the ticks). Dotted (`ktox_math.min`) and call-form
 * (`"GetFoo()"`) names cannot be identifier leaves at all — they are left to the structural-rewrite
 * increment and continue to flow through core's resolved-name pass-through in the meantime.
 *
 * Still ahead (see the design mandate): accessor→call structure rewrite, bare-call/constructor renames,
 * enum/value-class/identity classification tags, stdlib/scope-function tags.
 */
class KtoxLoweringPass(
    private val resolution: KtoxResolution,
) {
    companion object {
        /**
         * The callee's SOURCE name, stamped on a [KtCallExpression] when the lowering renames its callee
         * to the final target name. CORE-INTERNAL resolution metadata: classpath/JVM type inference must
         * keep keying on the source name (the JVM method is `getHero`, not `GetHero`). Language modules
         * never read this — they see only the final name in the tree.
         */
        val SOURCE_CALLEE_NAME: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.source.calleeName")
    }

    private val factory by lazy { KtPsiFactory(resolution.file.project, markGenerated = false) }

    fun lower(file: KtFile) = lowerChildren(file, owner = null)

    /**
     * Walks the tree maintaining the OWNER-CLASS context (needed for `this`/implicit-receiver typing —
     * mirrors the emission-time context rules: a companion object's members belong to the OUTER class).
     */
    private fun lowerChildren(
        node: PsiElement,
        owner: KtClassOrObject?,
    ) {
        for (child in node.children.toList()) {
            val childOwner =
                when {
                    child is KtObjectDeclaration && child.isCompanion() -> owner
                    child is KtClassOrObject -> child
                    else -> owner
                }
            if (child is KtQualifiedExpression) rewriteSelectorCallee(child, childOwner)
            lowerChildren(child, childOwner)
        }
    }

    /** Renames the callee of `recv.func(args)` / `recv?.func(args)` to its core-resolved final name. */
    private fun rewriteSelectorCallee(
        e: KtQualifiedExpression,
        owner: KtClassOrObject?,
    ) {
        val call = e.selectorExpression as? KtCallExpression ?: return
        val calleeRef = call.calleeExpression as? KtNameReferenceExpression ?: return
        val source = calleeRef.getReferencedName()
        val final =
            resolution.resolveCallNativeName(source, e.receiverExpression, call.valueArguments, owner)
                ?: return
        if (final == source) return
        // Dotted / call-form names can't be identifier leaves — structural increment handles them.
        if (final.any { it == '.' || it == '(' || it == ')' }) return
        call.putUserData(SOURCE_CALLEE_NAME, source)
        val identifier =
            if (final.first().let { it.isLetter() || it == '_' } &&
                final.all { it.isLetterOrDigit() || it == '_' }
            ) {
                final
            } else {
                // Backtick-quoted identifier for hostile-but-legal names (e.g. `$`-names).
                "`$final`"
            }
        calleeRef.replace(factory.createSimpleName(identifier))
    }
}
