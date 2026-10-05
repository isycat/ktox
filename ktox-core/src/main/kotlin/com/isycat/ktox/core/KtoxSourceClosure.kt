package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import java.io.File

/**
 * Which source files a set of SEED files can reach — at FILE granularity, over-approximating
 * Kotlin's resolution rules without resolving anything:
 *
 * - an explicitly imported name reaches the file declaring its outermost named ancestor (a member
 *   or nested import resolves to the class's file), and so does a name spelled with its package
 *   (`com.acme.shared.LIMIT`), which needs no import at all;
 * - a name a file MENTIONS (any simple reference or type name in it) reaches every same-package
 *   file, and every file of a star-imported package, that declares that name at top level — a
 *   same-package or star-imported declaration can only be used by spelling its simple name, so a
 *   file that spells none of another's names cannot depend on it;
 * - transitively.
 *
 * The `dev` watch task asks this to decide whether a saved file can have changed something a
 * DIFFERENT pipeline computes from compiled classes — the KV specs the `scripts/npc` generator
 * executes, or the `@PanoramaView` classes a layout render constructs. Re-running that pipeline
 * on every save costs a kotlinc pass; never re-running it on a helper's edit ships stale data.
 * The closure is the sound middle: a change outside it cannot reach the seeds' code.
 */
object KtoxSourceClosure {
    /**
     * Every file among [files] that [seeds] can reach, plus what the declarations named by
     * [seedImports] reach — import lines of scripts that are not Kotlin sources here, with
     * [seedNames] the simple names those scripts mention (used to narrow their star imports; empty
     * means every file of a star-imported package). The seeds themselves are included.
     */
    fun dependencies(
        files: Map<File, KtFile>,
        seeds: Collection<File>,
        seedImports: Collection<String> = emptyList(),
        seedNames: Collection<String> = emptyList(),
    ): Set<File> {
        val index = Index(files)
        val result = LinkedHashSet<File>()
        val work = ArrayDeque<File>()
        fun enqueue(candidates: Iterable<File>) {
            for (f in candidates) if (f in files && result.add(f)) work.add(f)
        }
        enqueue(seeds)
        val scriptNames = seedNames.toSet()
        for (fqn in seedImports) {
            enqueue(
                if (fqn.endsWith(".*")) {
                    index.filesOfPackage(fqn.removeSuffix(".*"), if (scriptNames.isEmpty()) null else scriptNames)
                } else {
                    index.resolveImport(fqn)
                },
            )
        }
        while (work.isNotEmpty()) {
            val file = work.removeFirst()
            enqueue(index.dependenciesOf(files.getValue(file), file))
        }
        return result
    }

    /** Import lines of a Kotlin script/source text, as FQNs (`a.b.*` kept as written). */
    fun importsOf(text: String): List<String> =
        text
            .lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("import ") }
            .map { it.removePrefix("import ").substringBefore(" as ").trim().trimEnd(';') }
            .filter { it.isNotEmpty() }
            .toList()

    /** Every identifier-shaped token of a script text — the names it could be mentioning. */
    fun namesOf(text: String): Set<String> = IDENTIFIER.findAll(text).mapTo(HashSet()) { it.value }

    /**
     * The dotted names a script text spells outside its import and package lines
     * (`com.acme.hud.AbilityIcon`), which reach their declarations with no import: seed them like
     * [importsOf]'s. Read off text, so a member chain (`panel.style.width`) is here too, and reaches
     * only what it names.
     */
    fun qualifiedNamesOf(text: String): List<String> =
        text
            .lineSequence()
            .filterNot { line -> line.trim().let { it.startsWith("import ") || it.startsWith("package ") } }
            .flatMap { line -> QUALIFIED.findAll(line).map { it.value } }
            .distinct()
            .toList()

    private val IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")

    private val QUALIFIED = Regex("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)+")

    private class Index(
        private val files: Map<File, KtFile>,
    ) {
        private val byPackage: Map<String, List<File>> =
            files.entries.groupBy({ it.value.packageFqName.asString() }, { it.key })

        /** `pkg.Name`, `pkg.Outer.Inner` → the declaring file, for every named declaration. */
        private val declaring = HashMap<String, File>()

        /** The simple names each file declares at TOP level. */
        private val topLevelNames = HashMap<File, Set<String>>()

        init {
            for ((file, ktFile) in files) {
                val pkg = ktFile.packageFqName.asString()
                val names = HashSet<String>()
                for (decl in ktFile.declarations) {
                    (decl as? KtNamedDeclaration)?.name?.let { names += it }
                    indexDeclaration(decl, pkg, file)
                }
                topLevelNames[file] = names
            }
        }

        private fun indexDeclaration(
            decl: KtDeclaration,
            prefix: String,
            file: File,
        ) {
            val name = (decl as? KtNamedDeclaration)?.name ?: return
            val fqn = if (prefix.isEmpty()) name else "$prefix.$name"
            declaring.putIfAbsent(fqn, file)
            if (decl is KtClassOrObject) {
                for (member in decl.declarations) indexDeclaration(member, fqn, file)
            }
        }

        fun resolveImport(fqn: String): List<File> {
            var candidate = fqn
            while (candidate.isNotEmpty()) {
                declaring[candidate]?.let { return listOf(it) }
                val dot = candidate.lastIndexOf('.')
                if (dot < 0) break
                candidate = candidate.substring(0, dot)
            }
            return emptyList()
        }

        /** The package's files — those declaring one of [mentioned] at top level when given. */
        fun filesOfPackage(
            pkg: String,
            mentioned: Set<String>?,
        ): List<File> {
            val candidates = byPackage[pkg].orEmpty()
            if (mentioned == null) return candidates
            return candidates.filter { f -> topLevelNames[f].orEmpty().any { it in mentioned } }
        }

        fun dependenciesOf(
            ktFile: KtFile,
            own: File,
        ): List<File> {
            val mentioned = referencedNames(ktFile)
            val result = ArrayList<File>()
            filesOfPackage(ktFile.packageFqName.asString(), mentioned).filterTo(result) { it != own }
            for (import in ktFile.writtenImportDirectives()) {
                val fqn = import.importedFqName?.asString() ?: continue
                result += if (import.isAllUnder) filesOfPackage(fqn, mentioned) else resolveImport(fqn)
            }
            // A name spelled with its package (`com.acme.shared.LIMIT`) needs no import to reach its file.
            for (chain in KtoxMentions.qualifiedChainsOf(ktFile)) resolveQualified(chain)?.let { if (it != own) result += it }
            return result
        }

        /**
         * The file declaring the longest prefix of [chain] of two or more segments (`pkg.Name.member` →
         * `pkg.Name`'s) — never a single name, which only a same-package file can use bare.
         */
        private fun resolveQualified(chain: String): File? {
            var candidate = chain
            while ('.' in candidate) {
                declaring[candidate]?.let { return it }
                candidate = candidate.substringBeforeLast('.')
            }
            return null
        }

        /** Every name [ktFile] can depend on — identifiers and operator conventions ([KtoxMentions]). */
        private fun referencedNames(ktFile: KtFile): Set<String> = KtoxMentions.of(ktFile)
    }
}
