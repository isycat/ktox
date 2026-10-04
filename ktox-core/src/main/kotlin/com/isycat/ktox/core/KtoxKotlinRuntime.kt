package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.openapi.util.Key
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPsiFactory

/**
 * Kotlin's own functions that ktox answers in KOTLIN: the part of the standard library written once, as the Kotlin
 * it is (`ktox/runtime/Collections.kt`, in this module's resources), for every target.
 *
 * A function of the standard library a target does not have used to be written into that target's runtime by hand, in
 * the target's language: once per language, each free to answer differently, and none of them there for the next
 * language. Here it is a Kotlin function of the same name and signature, declared in the file that calls it. Kotlin
 * binds a call to a declaration of the file's own package before one of a default import, so the frontend binds the
 * program's call to it, types its body, and every target renders it as it renders a function the program wrote. No
 * target learns anything, and a new one has the function by existing.
 *
 * What a target TAKES is its own choice ([kept]): a function it answers natively, as fast and as Kotlin does, it
 * keeps.
 */
class KtoxKotlinRuntime private constructor(
    /** Whether this target takes anything of the runtime. */
    private val takes: Boolean,
    /**
     * What this target answers itself, and so does not take: `Receiver.name` for the function declared on that receiver
     * (`Iterable.toHashSet`, as the runtime's source spells the receiver, without its type arguments), or a bare name
     * for every function of that name.
     */
    val kept: Set<String>,
) {
    /** What tells this choice from another, for whatever keeps parsers apart by what they read into a file. */
    val signature: String = if (!takes) "none" else Integer.toHexString(kept.sorted().joinToString(",").hashCode())

    /**
     * Declares in each of [files] the functions of the runtime it names and does not declare itself, and marks them
     * ([DECLARED]). Runs before the frontend has seen the files, which is what makes the declarations the program's:
     * a declaration written in afterwards is never analyzed.
     *
     * A file NAMES a function where the word appears in its text, which is more than it calls; what nothing calls is
     * taken out again once the frontend has said so ([settle]). A name the program declares itself, in the file's
     * package or among its imports, stays the program's: Kotlin would bind to that one, and two declarations of one
     * signature are none.
     */
    fun declareIn(
        files: Collection<KtFile>,
        factory: KtPsiFactory,
    ) {
        if (!takes) return
        val pending = files.filter { it.getUserData(READ) != true && !it.isDataFile() }
        if (pending.isEmpty()) return
        val functions = functionsOf(factory).filter { it.name !in kept && "${it.receiver}.${it.name}" !in kept }
        if (functions.isEmpty()) return
        val names = functions.mapTo(HashSet()) { it.name }
        // The top-level functions the program declares, by package.
        val declared = HashMap<String, MutableSet<String>>()
        for (file in files) {
            val own =
                file.declarations
                    .filterIsInstance<KtNamedFunction>()
                    .filter { it.getUserData(DECLARED) != true }
                    .mapNotNull { it.name }
                    .filter { it in names }
            if (own.isNotEmpty()) declared.getOrPut(file.packageFqName.asString()) { HashSet() }.addAll(own)
        }
        for (file in pending) {
            file.putUserData(READ, true)
            val words = WORD.findAll(file.text).mapTo(HashSet()) { it.value }
            val named = names.filterTo(HashSet()) { it in words }
            if (named.isEmpty()) continue
            val programs = HashSet(declared[file.packageFqName.asString()].orEmpty())
            for (import in file.importDirectives) {
                val fqn = import.importedFqName?.asString() ?: continue
                if (import.isAllUnder) programs.addAll(declared[fqn].orEmpty()) else programs.add(fqn.substringAfterLast('.'))
            }
            named.removeAll(programs)
            // What a taken function calls of the runtime is taken with it.
            val chosen = LinkedHashSet<RuntimeFunction>()
            val queue = ArrayDeque(functions.filter { it.name in named })
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                if (!chosen.add(next)) continue
                queue.addAll(functions.filter { it.name in next.words && it.name !in programs && it !in chosen })
            }
            for (function in chosen) {
                file.add(factory.createNewLine(2))
                val added = file.add(factory.createFunction("private " + function.text)) as KtNamedFunction
                added.putUserData(DECLARED, true)
            }
        }
    }

    private class RuntimeFunction(
        val name: String,
        /** The receiver's type as the source spells it, without type arguments or a `?`; empty for a function with none. */
        val receiver: String,
        val text: String,
        val words: Set<String>,
    )

    /** The runtime's functions, read once: what they say is text, the same for every parser that asks. */
    private fun functionsOf(factory: KtPsiFactory): List<RuntimeFunction> =
        parsedFunctions ?: synchronized(KtoxKotlinRuntime) { parsedFunctions ?: readFunctions(factory).also { parsedFunctions = it } }

    private fun readFunctions(factory: KtPsiFactory): List<RuntimeFunction> =
        factory
            .createFile(source)
            .declarations
            .filterIsInstance<KtNamedFunction>()
            .mapNotNull { function ->
                val name = function.name ?: return@mapNotNull null
                // The code alone: a comment is the source's, and a word in one names nothing.
                val code = function.text.substring(function.docComment?.textLength ?: 0).trimStart()
                val receiver = function.receiverTypeReference?.text?.substringBefore('<')?.removeSuffix("?").orEmpty()
                RuntimeFunction(name, receiver, code, WORD.findAll(code).mapTo(HashSet()) { it.value } - name)
            }

    private fun KtFile.isDataFile(): Boolean =
        fileAnnotationList?.annotationEntries?.any { it.shortName?.asString() == "KtoxDataFile" } == true

    companion object {
        @Volatile
        private var parsedFunctions: List<RuntimeFunction>? = null

        /** On a function [declareIn] wrote into a file: the runtime's, which the program did not write. */
        val DECLARED: Key<Boolean> = Key.create("ktox.kotlinRuntime.declared")

        /** On a file [declareIn] has read, whatever it declared there. */
        private val READ: Key<Boolean> = Key.create("ktox.kotlinRuntime.read")

        /** On a file [settle] has been through. */
        private val SETTLED: Key<Boolean> = Key.create("ktox.kotlinRuntime.settled")

        private val WORD = Regex("[A-Za-z_][A-Za-z0-9_]*")

        private const val RESOURCE = "/ktox/runtime/Collections.kt"

        /** The runtime's Kotlin, as it is written. */
        val source: String by lazy {
            checkNotNull(KtoxKotlinRuntime::class.java.getResource(RESOURCE)) { "ktox: $RESOURCE is missing from ktox-core" }
                .readText()
                .replace("\r\n", "\n")
        }

        /** The names of the functions the runtime declares. */
        val names: Set<String> by lazy {
            Regex("""(?m)^(?:(?:inline|infix|operator) )*fun (?:<[^(]*?> )?(?:[^(]*?\.)?([A-Za-z_][A-Za-z0-9_]*)\(""")
                .findAll(source)
                .mapTo(LinkedHashSet()) { it.groupValues[1] }
        }

        /** A target that takes nothing: what it does not answer itself, it does not answer. */
        val NONE = KtoxKotlinRuntime(false, emptySet())

        /** A target that takes every function the runtime declares. */
        val ALL = KtoxKotlinRuntime(true, emptySet())

        /** A target that takes every function but [kept] ([KtoxKotlinRuntime.kept]), which it answers itself. */
        fun allBut(kept: Set<String>): KtoxKotlinRuntime = KtoxKotlinRuntime(true, kept)

        /**
         * Takes out of each of [files] every function of the runtime that nothing in the file reaches: not the
         * program's own code, and not a runtime function the program's code reaches. The frontend's bindings say
         * which, so the file's declarations are analyzed here. Nothing else has listed the file yet, and what is
         * taken out was never in it for anything that reads it afterwards.
         */
        fun settle(files: Collection<KtFile>) {
            for (file in files) {
                if (file.getUserData(SETTLED) == true) continue
                file.putUserData(SETTLED, true)
                val declared = file.declarations.filterIsInstance<KtNamedFunction>().filter { it.getUserData(DECLARED) == true }
                if (declared.isEmpty()) continue
                for (declaration in file.declarations) KtoxAnalysis.prime(declaration)
                val named = declared.mapNotNullTo(HashSet()) { it.name }
                val reached = HashSet<KtNamedFunction>()
                val pending = ArrayDeque<PsiElement>(file.declarations.filter { it.getUserData(DECLARED) != true })
                while (pending.isNotEmpty()) {
                    val references =
                        pending.removeFirst().collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName() in named }
                    for (reference in references) {
                        val target = KtoxAnalysis.declarationOfReference(reference) as? KtNamedFunction ?: continue
                        if (target.getUserData(DECLARED) == true && reached.add(target)) pending.addLast(target)
                    }
                }
                for (function in declared) {
                    if (function !in reached) function.delete()
                }
            }
        }
    }
}
