package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

/**
 * The order a file's top-level declarations are emitted in, so that each one's LOAD-TIME code runs after the
 * declarations it reads.
 *
 * Kotlin initializes an object, an enum, a class's companion and a file's top-level properties when they are first
 * reached; Lua and JS run a file top to bottom. `object Opening { val stage = Stage.START }` above
 * `enum class Stage { START }` indexed nil at load in Lua (roshandatingsim's IoOpening), and a JS class read before its
 * declaration is a ReferenceError. Core stamps, on the pristine tree, which same-file declarations each declaration's
 * load-time code reads, through the frontend's bindings and the bodies of the functions that code calls; the emitters
 * walk [order]. Nothing moves unless it reads a declaration declared after it.
 */
object KtoxLoadOrder {
    /** The same-file top-level declarations this declaration's load-time code reads. */
    val LOAD_AFTER: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Set<KtDeclaration>> =
        org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.loadOrder.after")

    /** Stamps [LOAD_AFTER] on each top-level declaration of [file]. Runs on the pristine, analyzed tree. */
    fun stamp(file: KtFile) {
        val topLevel = file.declarations.toSet()
        for (declaration in file.declarations) {
            val reads = LinkedHashSet<KtDeclaration>()
            val calledFunctions = HashSet<KtNamedFunction>()
            val pending = ArrayDeque(loadTimeCode(declaration))
            while (pending.isNotEmpty()) {
                for (target in KtoxAnalysis.referenceTargetsIn(pending.removeFirst())) {
                    if (target.topLevel in topLevel) reads += target.topLevel
                    // A call at load runs the function's body at load too.
                    val function = target.source as? KtNamedFunction ?: continue
                    if (function.containingKtFile == file && calledFunctions.add(function)) {
                        function.bodyExpression?.let { pending.addLast(it) }
                    }
                }
            }
            reads -= declaration
            if (reads.isNotEmpty()) declaration.putUserData(LOAD_AFTER, reads)
        }
    }

    /**
     * [declarations] with each one after the declarations its load-time code reads, and otherwise in the order given.
     * Two that read each other keep the order given: Kotlin's own first-access initialization answers a partly
     * initialized value there as well.
     */
    fun order(declarations: List<KtDeclaration>): List<KtDeclaration> {
        if (declarations.none { it.getUserData(LOAD_AFTER) != null }) return declarations
        val result = ArrayList<KtDeclaration>(declarations.size)
        val emitted = HashSet<KtDeclaration>()
        val visiting = HashSet<KtDeclaration>()

        fun visit(declaration: KtDeclaration) {
            if (declaration in emitted || !visiting.add(declaration)) return
            val reads = declaration.getUserData(LOAD_AFTER).orEmpty()
            for (other in declarations) if (other in reads) visit(other)
            visiting.remove(declaration)
            if (emitted.add(declaration)) result += declaration
        }
        declarations.forEach(::visit)
        return result
    }

    /** The code of [declaration] that runs when its file loads (in Kotlin, when it is first reached). */
    private fun loadTimeCode(declaration: KtDeclaration): List<KtElement> =
        when (declaration) {
            is KtProperty -> listOfNotNull(declaration.initializer, declaration.delegateExpression)
            is KtObjectDeclaration -> objectLoadTimeCode(declaration)
            is KtClass ->
                declaration.superTypeListEntries +
                    declaration.companionObjects.flatMap(::objectLoadTimeCode) +
                    if (declaration.isEnum()) enumLoadTimeCode(declaration) else emptyList()
            else -> emptyList()
        }

    /** An object's supertype list (a base constructor runs), its property initializers and delegates, its init blocks. */
    private fun objectLoadTimeCode(obj: KtClassOrObject): List<KtElement> = obj.superTypeListEntries + bodyInitializers(obj)

    /** An enum's entry constructions: each entry's arguments and body initializers, and the enum body every one runs. */
    private fun enumLoadTimeCode(enum: KtClass): List<KtElement> =
        enum.declarations.filterIsInstance<KtEnumEntry>().flatMap { entry ->
            listOfNotNull(entry.initializerList) + bodyInitializers(entry)
        } + bodyInitializers(enum)

    private fun bodyInitializers(owner: KtClassOrObject): List<KtElement> =
        owner.declarations.flatMap { member ->
            when (member) {
                is KtProperty -> listOfNotNull(member.initializer, member.delegateExpression)
                is KtAnonymousInitializer -> listOfNotNull(member.body)
                else -> emptyList()
            }
        }
}
