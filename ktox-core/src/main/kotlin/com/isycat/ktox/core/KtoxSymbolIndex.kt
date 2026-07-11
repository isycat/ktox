package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration

/**
 * A one-pass, project-wide PSI symbol index shared by every per-file [KtoxResolution] of a transpile
 * run. [KtoxResolution.resolveSymbols] / [KtoxResolution.resolveSymbol] used to re-walk EVERY file's
 * declaration tree on EVERY call — the transpiler's single hottest path (a JFR profile of a 112-file
 * project attributed >35% of wall time to those scans, and their per-file memo caches were discarded
 * with each file's [KtoxResolution]). The index performs the identical traversal exactly once and
 * answers each query with a map lookup.
 *
 * Traversal order is preserved from the original scans so first-match semantics are unchanged:
 * per file → per top-level declaration → (for classes) member declarations in order, then primary
 * constructor parameters. [declarationsNamed] mirrors the plural scan (top-level, class members,
 * ctor params); [firstNamedDeep] mirrors the singular scan, which ALSO sees one level of nested
 * class/object members (companion members) at their traversal position; [byFqn] mirrors the
 * FQN pass (first occurrence wins).
 */
class KtoxSymbolIndex private constructor(
    private val byShortName: Map<String, List<KtNamedDeclaration>>,
    private val byShortNameDeep: Map<String, KtNamedDeclaration>,
    private val byFqn: Map<String, KtNamedDeclaration>,
) {
    /** Every declaration with this simple name — the plural-scan set, in original traversal order. */
    fun declarationsNamed(name: String): List<KtNamedDeclaration> = byShortName[name] ?: emptyList()

    /** The FIRST declaration the singular scan (which also sees companion members) would return. */
    fun firstNamedDeep(name: String): KtNamedDeclaration? = byShortNameDeep[name]

    /** The first declaration whose fully-qualified name equals [name]. */
    fun firstByFqn(name: String): KtNamedDeclaration? = byFqn[name]

    companion object {
        /**
         * Single-slot identity cache: a transpile run passes the SAME `allFiles` list instance for
         * every file it processes, so files 2..N hit this slot; the next run (a different list
         * instance) replaces it, so a long-lived Gradle daemon never accumulates stale PSI.
         */
        @Volatile
        private var lastIndexed: Pair<List<KtFile>, KtoxSymbolIndex>? = null

        fun forFiles(allFiles: List<KtFile>): KtoxSymbolIndex {
            lastIndexed?.let { (files, index) -> if (files === allFiles) return index }
            val index = build(allFiles)
            lastIndexed = allFiles to index
            return index
        }

        /**
         * The CURRENT run's index, for the free-function type-inference helpers in
         * [KtElementExtensions] that have no [KtoxResolution] in reach (they receive bare PSI).
         * [KtFileTranspiler.doTranspile] warms the slot with its own `allFiles` before any
         * lowering/emission runs, so this never observes a previous run's stale PSI mid-file.
         * Null only for throwaway constructions that never transpile.
         */
        fun current(): KtoxSymbolIndex? = lastIndexed?.second

        private fun build(allFiles: List<KtFile>): KtoxSymbolIndex {
            val short = HashMap<String, MutableList<KtNamedDeclaration>>()
            val deep = HashMap<String, KtNamedDeclaration>()
            val fqn = HashMap<String, KtNamedDeclaration>()

            fun addShort(decl: KtNamedDeclaration) {
                val name = decl.name ?: return
                short.getOrPut(name) { mutableListOf() }.add(decl)
            }

            fun addDeep(decl: KtNamedDeclaration) {
                val name = decl.name ?: return
                deep.putIfAbsent(name, decl)
            }

            fun addFqn(
                qualified: String,
                decl: KtNamedDeclaration,
            ) {
                fqn.putIfAbsent(qualified, decl)
            }

            for (f in allFiles) {
                val pkg = f.packageFqName.asString()
                for (decl in f.declarations) {
                    val named = decl as? KtNamedDeclaration ?: continue
                    addShort(named)
                    addDeep(named)
                    val declName = named.name
                    val declFqn = declName?.let { if (pkg.isEmpty()) it else "$pkg.$it" }
                    declFqn?.let { addFqn(it, named) }
                    if (decl is KtClassOrObject) {
                        for (member in decl.declarations) {
                            if (member is KtNamedDeclaration) {
                                addShort(member)
                                addDeep(member)
                                declFqn?.let { owner -> member.name?.let { addFqn("$owner.$it", member) } }
                            }
                            // The singular scan sees one level of nested class/object (companion)
                            // members at this traversal position; the plural scan does not.
                            if (member is KtClassOrObject) {
                                for (inner in member.declarations) {
                                    if (inner is KtNamedDeclaration) addDeep(inner)
                                }
                            }
                        }
                        for (param in decl.primaryConstructorParameters) {
                            addShort(param)
                            addDeep(param)
                            declFqn?.let { owner -> param.name?.let { addFqn("$owner.$it", param) } }
                        }
                    }
                }
            }
            return KtoxSymbolIndex(short, deep, fqn)
        }
    }
}
