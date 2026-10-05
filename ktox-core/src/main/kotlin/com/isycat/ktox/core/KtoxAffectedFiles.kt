package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtTypeAlias
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.ValueArgument
import java.io.File

/**
 * Which files' EMISSION a set of declaration changes can reach — the incremental alternative to
 * re-emitting a whole module whenever any shape moves.
 *
 * A file can only depend on a declaration through a name it mentions ([KtoxMentions]: every
 * identifier it spells, plus the operator-convention names its syntax looks up). So:
 *
 * 1. A file mentioning a changed name is affected.
 * 2. An affected file's declarations whose OUTWARD shape mentions a changed name have changed too —
 *    `fun heal() = restore()` when `restore`'s type moved, `val party: List<Pocket>` when `Pocket`
 *    became an interface — so their names join the changed set.
 * 3. Repeat until nothing grows.
 *
 * Rule 2 is what carries TYPE FLOW: a file reading `unit.party.first().hp` mentions `party` and `hp`
 * but never `Pocket`, and still sees Pocket's change, because `party`'s declared type names it.
 *
 * A declaration reshaped only in its default values' text reaches less: no signature or inferred type
 * depends on that text, so it joins no propagation, and a file is affected only when it USES the
 * declaration leaving a changed argument out — see [compute] with [KtoxDeclarationShapes.Changes].
 *
 * Over-approximating by name (every `size`, not just the changed one) costs extra re-emission, never
 * correctness.
 */
object KtoxAffectedFiles {
    class Result(
        /** Files (sources AND resolution context) whose emission the change can reach. */
        val affected: Set<File>,
        /** The changed names after propagation. */
        val names: Set<String>,
    )

    fun compute(
        changedNames: Set<String>,
        files: Map<File, KtFile>,
        shapes: Map<File, KtoxDeclarationShapes.FileShape>,
    ): Result {
        if (changedNames.isEmpty()) return Result(emptySet(), emptySet())
        val names = HashSet(changedNames)
        val affected = LinkedHashSet<File>()
        val mentions = files.mapValues { (_, ktFile) -> KtoxMentions.of(ktFile) }
        while (true) {
            val newly = files.keys.filter { it !in affected && mentions.getValue(it).any { n -> n in names } }
            if (newly.isEmpty()) break
            affected += newly
            var grew = false
            for (file in affected) {
                val shape = shapes[file] ?: continue
                for (decl in shape.declarations.values) {
                    if (decl.simpleName in names) continue
                    if (decl.signatureNames.any { it in names }) {
                        names += decl.simpleName
                        grew = true
                    }
                }
            }
            if (!grew && newly.isEmpty()) break
        }
        return Result(affected, names)
    }

    /**
     * [changes] with its default-only declarations narrowed: a default's text reaches another file's
     * emission only through a use that leaves the argument out (a zero-argument value-class
     * construction, a subclass's supertype call, a view's child construction). A file that names the
     * declaration any other way — a type, a call passing every changed argument — is not affected.
     */
    fun compute(
        changes: KtoxDeclarationShapes.Changes,
        files: Map<File, KtFile>,
        shapes: Map<File, KtoxDeclarationShapes.FileShape>,
    ): Result {
        val names = HashSet(changes.names)
        val narrowed = HashMap(changes.defaultsOnly)
        // A typealias lets EVERY use spell another name: its target counts in full.
        for (ktFile in files.values) {
            if (narrowed.isEmpty()) break
            for (alias in PsiTreeUtil.collectElementsOfType(ktFile, KtTypeAlias::class.java)) {
                for (name in KtoxMentions.identifiersIn(alias.getTypeReference())) {
                    if (narrowed.remove(name) != null) names += name
                }
            }
        }
        val full = compute(names, files, shapes)
        if (narrowed.isEmpty()) return full
        val users =
            files
                .filter { (file, ktFile) ->
                    file !in full.affected &&
                        (
                            // An aliased import calls it by another name — in that file alone.
                            ktFile.writtenImportDirectives().any { it.aliasName != null && it.importedFqName?.shortName()?.asString() in narrowed } ||
                                (KtoxMentions.of(ktFile).any { it in narrowed } && omitsChangedArgument(ktFile, narrowed))
                        )
                }.keys
        return Result(full.affected + users, full.names + narrowed.keys)
    }

    /** Whether [ktFile] uses a declaration of [changes] while leaving one of its changed arguments out. */
    private fun omitsChangedArgument(
        ktFile: KtFile,
        changes: Map<String, List<KtoxDeclarationShapes.DefaultChange>>,
    ): Boolean {
        // this(…) and super(…) name no class, and an implicit super() passes nothing.
        if (PsiTreeUtil.findChildOfType(ktFile, KtConstructorDelegationCall::class.java) != null) return true
        for (call in PsiTreeUtil.collectElementsOfType(ktFile, KtCallExpression::class.java)) {
            val name = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            val candidates = changes[name] ?: continue
            if (omits(candidates, call.valueArguments, call.lambdaArguments.isNotEmpty())) return true
        }
        for (entry in PsiTreeUtil.collectElementsOfType(ktFile, KtSuperTypeCallEntry::class.java)) {
            val name = (entry.typeReference?.typeElement as? KtUserType)?.referencedName ?: continue
            val candidates = changes[name] ?: continue
            if (omits(candidates, entry.valueArguments, false)) return true
        }
        for (entry in PsiTreeUtil.collectElementsOfType(ktFile, KtAnnotationEntry::class.java)) {
            val name = entry.shortName?.asString() ?: continue
            val candidates = changes[name] ?: continue
            if (omits(candidates, entry.valueArguments, false)) return true
        }
        // A reference is called later, with arguments nobody here can see.
        return PsiTreeUtil.collectElementsOfType(ktFile, KtCallableReferenceExpression::class.java).any {
            it.callableReference.getReferencedName() in changes
        }
    }

    private fun omits(
        candidates: List<KtoxDeclarationShapes.DefaultChange>,
        arguments: List<ValueArgument>,
        trailingLambda: Boolean,
    ): Boolean {
        if (arguments.any { it.getSpreadElement() != null }) return true
        val named = arguments.mapNotNullTo(HashSet()) { it.getArgumentName()?.asName?.asString() }
        val positional = arguments.count { it.getArgumentName() == null && it !is KtLambdaArgument }
        return candidates.any { change ->
            val vararg = change.parameters.indexOfFirst { it.startsWith("*") }
            change.changed.any { parameter ->
                val index = change.parameters.indexOfFirst { it.removePrefix("*") == parameter }
                val byPosition = index in 0 until positional && (vararg < 0 || index < vararg)
                val byLambda = trailingLambda && index == change.parameters.lastIndex
                index < 0 || !(parameter in named || byPosition || byLambda)
            }
        }
    }
}
