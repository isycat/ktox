package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.openapi.util.Key
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import java.io.File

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
    /**
     * Where the runtime LIBRARY is, for a target that takes it: the classes the frontend resolves its declarations
     * against, and the target's transpiled output of it, with the records a ktox library carries beside its output
     * (`META-INF/ktox-<language>-library.properties` and the symbol index). Empty for a target that does not take it.
     *
     * The library is the part of the runtime a program reaches through calls it never writes against this package:
     * every file it reads is given `import com.isycat.ktox.runtime.*` ([importLibraryInto]), which Kotlin ranks above
     * its default imports and below everything the program declares or imports by name. A `seq.map { }` the program
     * writes against `kotlin.sequences` is bound by the frontend to the runtime's `map`, and every target renders the
     * call as it renders a call into any library ktox transpiled.
     */
    val libraryRoots: List<File> = emptyList(),
) {
    /** Whether this target takes the runtime library ([libraryRoots]). */
    val takesLibrary: Boolean get() = libraryRoots.isNotEmpty()

    /** What tells this choice from another, for whatever keeps parsers apart by what they read into a file. */
    val signature: String =
        (if (!takes) "none" else Integer.toHexString(kept.sorted().joinToString(",").hashCode())) +
            (if (libraryRoots.isEmpty()) "" else "+lib" + Integer.toHexString(libraryRoots.joinToString(",").hashCode()))

    /**
     * This choice, taking the runtime library as well: its classes, and the target's transpiled output of it found at
     * [outputsRoot]. A target whose output of the library does not exist (the library's own build, which writes it)
     * takes no library.
     */
    fun withLibrary(outputsRoot: File?): KtoxKotlinRuntime {
        val classes = libraryClassesRoot ?: return this
        if (outputsRoot == null) return this
        return KtoxKotlinRuntime(takes, kept, listOf(classes, outputsRoot))
    }

    /**
     * [text] with the runtime library imported, where Kotlin ranks it above its default imports: on the package line, so
     * no line of the program moves; before the first import or declaration when there is no package.
     */
    fun importLibraryInto(
        text: String,
        factory: KtPsiFactory,
    ): String {
        if (!takesLibrary) return text
        // A data file's bodies are never analyzed, and its declarations reach nothing of the library.
        if (text.contains("@file:KtoxDataFile")) return text
        val import = "import $LIBRARY_PACKAGE.*"
        val probe = factory.createFile(redirectStandardNames(text, factory))
        val redirected = probe.text
        val directive = probe.packageDirective
        if (directive != null && directive.textLength > 0) {
            val end = directive.textRange.endOffset
            return redirected.substring(0, end) + "; " + import + redirected.substring(end)
        }
        val at = probe.importList?.textRange?.startOffset ?: 0
        return redirected.substring(0, at) + import + "; " + redirected.substring(at)
    }

    /**
     * [text] with every name of the standard library the runtime library declares in its place ([REDIRECTED]) bound to
     * the library's: an import of one (`import kotlin.uuid.Uuid`, aliased or not, `kotlin.uuid.Uuid.Companion...`), and a
     * qualified reference to one in the code (`kotlin.uuid.Uuid.random()`, a `kotlin.uuid.Uuid` type). A star import of
     * such a package stays, for the names the library does not declare (`ExperimentalUuidApi`), and the library's names
     * are imported by name beside it, which Kotlin ranks above any star import. Each rewrite stays on its line, so the
     * program's lines keep their numbers.
     *
     * The library's star import alone would not do it: Kotlin ranks a name the program imports by name above it, and a
     * program writes `import kotlin.uuid.Uuid` - the standard library's, which no target has.
     */
    private fun redirectStandardNames(
        text: String,
        factory: KtPsiFactory,
    ): String {
        if (REDIRECTED.keys.none { text.contains(it) }) return text
        val file = factory.createFile(text)
        // (start, end, replacement), applied from the end so earlier offsets hold.
        val edits = ArrayList<Triple<Int, Int, String>>()
        val starred = LinkedHashSet<String>()
        for (directive in file.importDirectives) {
            val reference = directive.importedReference ?: continue
            val path = reference.text.filterNot { it.isWhitespace() }
            val pkg = REDIRECTED.keys.firstOrNull { path.startsWith("$it.") || path == it } ?: continue
            if (directive.isAllUnder && path == pkg) {
                starred.addAll(REDIRECTED.getValue(pkg))
                continue
            }
            if (path.removePrefix("$pkg.").substringBefore('.') !in REDIRECTED.getValue(pkg)) continue
            edits += Triple(reference.textRange.startOffset, reference.textRange.endOffset, LIBRARY_PACKAGE + path.removePrefix(pkg))
        }
        for (qualified in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtDotQualifiedExpression>()) {
            if (org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(qualified, org.jetbrains.kotlin.psi.KtImportDirective::class.java) != null) continue
            val pkg = REDIRECTED.keys.firstOrNull { qualified.receiverExpression.text.filterNot { c -> c.isWhitespace() } == it } ?: continue
            val name = (qualified.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() ?: continue
            if (name !in REDIRECTED.getValue(pkg)) continue
            edits += Triple(qualified.receiverExpression.textRange.startOffset, qualified.receiverExpression.textRange.endOffset, LIBRARY_PACKAGE)
        }
        for (type in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUserType>()) {
            val qualifier = type.qualifier ?: continue
            val pkg = REDIRECTED.keys.firstOrNull { qualifier.text.filterNot { c -> c.isWhitespace() } == it } ?: continue
            if (type.referencedName !in REDIRECTED.getValue(pkg)) continue
            edits += Triple(qualifier.textRange.startOffset, qualifier.textRange.endOffset, LIBRARY_PACKAGE)
        }
        var out = text
        for ((start, end, replacement) in edits.sortedByDescending { it.first }) {
            out = out.substring(0, start) + replacement + out.substring(end)
        }
        if (starred.isEmpty()) return out
        // Beside the star import: on its line, so no line moves.
        val star = file.importDirectives.first { d -> d.isAllUnder && d.importedReference?.text?.filterNot { it.isWhitespace() }?.let { REDIRECTED.containsKey(it) } == true }
        val shift = edits.filter { it.first < star.textRange.endOffset }.sumOf { it.third.length - (it.second - it.first) }
        val at = star.textRange.endOffset + shift
        return out.substring(0, at) + starred.joinToString("") { "; import $LIBRARY_PACKAGE.$it" } + out.substring(at)
    }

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
        if (takesLibrary) importBuiltinNamedIn(files, factory)
        if (!takes) return
        val pending = files.filter { it.getUserData(READ) != true && !it.isDataFile() }
        if (pending.isEmpty()) return
        // A target taking the runtime library takes its sequences from there: a copy declared in the file would outrank it.
        val functions =
            functionsOf(factory).filter {
                it.name !in kept && "${it.receiver}.${it.name}" !in kept && !(takesLibrary && it.overSequences)
            }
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
            file.putUserData(CHOSEN, true)
            // What a taken function calls of the runtime is taken with it.
            val chosen = LinkedHashSet<RuntimeFunction>()
            // What a file is known to reach is all it is given: the frontend never sees the rest ([settle]).
            val known = file.getUserData(KNOWN)
            val queue = ArrayDeque(functions.filter { if (known == null) it.name in named else it.id in known })
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                if (!chosen.add(next) || known != null) continue
                queue.addAll(functions.filter { it.name in next.words && it.name !in programs && it !in chosen })
            }
            for (function in chosen) {
                file.add(factory.createNewLine(2))
                val added = file.add(factory.createFunction("private " + function.text)) as KtNamedFunction
                added.putUserData(DECLARED, true)
                added.putUserData(ID, function.id)
            }
        }
    }

    /**
     * Imports by name, into each of [files] that calls one, the runtime library's functions named like a built-in class
     * ([BUILTIN_NAMED]). Kotlin ranks a default import of a built-in's name above every star import - `import java.util.*`
     * does not make `List` the JDK's - so the library's star import never reaches them: `Iterable { }` was the standard
     * library's inline function, which no target has. A name the program declares at the top level of the file's
     * package, or imports itself, stays the program's: an explicit import would outrank it.
     */
    private fun importBuiltinNamedIn(
        files: Collection<KtFile>,
        factory: KtPsiFactory,
    ) {
        val pending = files.filter { it.getUserData(LIBRARY_IMPORTED) != true && !it.isDataFile() }
        if (pending.isEmpty()) return
        val declared = HashMap<String, MutableSet<String>>()
        for (file in files) {
            val own = file.declarations.mapNotNull { (it as? org.jetbrains.kotlin.psi.KtNamedDeclaration)?.name }.filter { it in BUILTIN_NAMED }
            if (own.isNotEmpty()) declared.getOrPut(file.packageFqName.asString()) { HashSet() }.addAll(own)
        }
        for (file in pending) {
            file.putUserData(LIBRARY_IMPORTED, true)
            val words = WORD.findAll(file.text).mapTo(HashSet()) { it.value }
            if (BUILTIN_NAMED.none { it in words }) continue
            // A name the file CALLS: one in a comment or a type (`Iterable<Int>`) is the built-in's, and imported it
            // loaded the runtime's module for nothing.
            val named =
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                    .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtCallExpression::class.java)
                    .mapNotNullTo(HashSet()) { (it.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() }
                    .filterTo(HashSet()) { it in BUILTIN_NAMED }
            if (named.isEmpty()) continue
            named.removeAll(declared[file.packageFqName.asString()].orEmpty())
            for (import in file.importDirectives) {
                val fqn = import.importedFqName?.asString() ?: continue
                if (fqn == LIBRARY_PACKAGE) continue
                if (import.isAllUnder) named.removeAll(declared[fqn].orEmpty()) else named.remove(import.importedName?.asString())
            }
            val list = file.importList ?: continue
            for (name in named.sorted()) {
                val path = org.jetbrains.kotlin.resolve.ImportPath(org.jetbrains.kotlin.name.FqName("$LIBRARY_PACKAGE.$name"), false)
                list.add(factory.createImportDirective(path))
            }
        }
    }

    private class RuntimeFunction(
        val name: String,
        /** The receiver's type as the source spells it, without type arguments or a `?`; empty for a function with none. */
        val receiver: String,
        val text: String,
        val words: Set<String>,
        /** Whether its signature names a `Sequence` - its receiver, a parameter or what it answers. */
        val overSequences: Boolean,
    ) {
        /** What tells the function from its overloads, and from itself as another version of the runtime wrote it. */
        val id: String = "$name@${Integer.toHexString(text.hashCode())}"
    }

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
                val signature =
                    listOfNotNull(function.receiverTypeReference?.text, function.valueParameterList?.text, function.typeReference?.text)
                RuntimeFunction(
                    name,
                    receiver,
                    code,
                    WORD.findAll(code).mapTo(HashSet()) { it.value } - name,
                    signature.any { SEQUENCE_TYPE.containsMatchIn(it) },
                )
            }

    private fun KtFile.isDataFile(): Boolean =
        fileAnnotationList?.annotationEntries?.any { it.shortName?.asString() == "KtoxDataFile" } == true

    companion object {
        @Volatile
        private var parsedFunctions: List<RuntimeFunction>? = null

        /** On a function [declareIn] wrote into a file: the runtime's, which the program did not write. */
        val DECLARED: Key<Boolean> = Key.create("ktox.kotlinRuntime.declared")

        /** On a file [importBuiltinNamedIn] has read, whatever it imported there. */
        private val LIBRARY_IMPORTED: Key<Boolean> = Key.create("ktox.kotlinRuntime.libraryImported")

        /**
         * The runtime library's functions named like a built-in class, which its star import does not reach
         * ([importBuiltinNamedIn]).
         */
        private val BUILTIN_NAMED = setOf("Iterable")

        /** On a file [declareIn] has read, whatever it declared there. */
        private val READ: Key<Boolean> = Key.create("ktox.kotlinRuntime.read")

        /** On a function [declareIn] wrote into a file: which of the runtime's it is ([RuntimeFunction.id]). */
        private val ID: Key<String> = Key.create("ktox.kotlinRuntime.id")

        /** On a file [settle] has been through: the ids of the functions it left. */
        private val SETTLED: Key<Set<String>> = Key.create("ktox.kotlinRuntime.settled")

        /** On a file [declareIn] chose functions for, whether [settle] left it any. */
        private val CHOSEN: Key<Boolean> = Key.create("ktox.kotlinRuntime.chosen")

        /**
         * Whether [file] no longer is its source: it was given the functions its calls bind to in ONE state of the
         * program, and another state may bind them elsewhere.
         */
        fun hasChosenFor(file: KtFile): Boolean = file.getUserData(CHOSEN) == true

        /** On a file whose functions are known before the frontend has seen it: their ids ([recall]). */
        private val KNOWN: Key<Set<String>> = Key.create("ktox.kotlinRuntime.known")

        /**
         * Has [declareIn] give [file] exactly the functions with these [ids], which an earlier run's [settle] left it. Of a
         * file whose calls bind now as they did then ([KtoxRuntimeUses]).
         */
        fun recall(
            file: KtFile,
            ids: Set<String>,
        ) = file.putUserData(KNOWN, ids)

        /** The ids of the runtime's functions [file] reaches, or null where [settle] has not said. */
        fun reachedIn(file: KtFile): Set<String>? = file.getUserData(SETTLED)

        private val WORD = Regex("[A-Za-z_][A-Za-z0-9_]*")

        /** `Sequence<`, and not `CharSequence`. */
        private val SEQUENCE_TYPE = Regex("(?<![A-Za-z0-9_])Sequence<")

        private const val RESOURCE = "/ktox/runtime/Collections.kt"

        /** The package of the runtime library ([libraryRoots]). */
        const val LIBRARY_PACKAGE = "com.isycat.ktox.runtime"

        /**
         * The standard library's names the runtime library declares in their place, by package: what a program imports
         * or names there is the library's ([redirectStandardNames]). Only a package whose types no other library on a
         * program's classpath takes or answers: the program's values become the runtime library's, which such a
         * signature does not take - `kotlin.time`'s Duration is kotlinx-datetime's `Instant.plus` argument, so it is not
         * redirected this way.
         */
        val REDIRECTED: Map<String, Set<String>> = mapOf("kotlin.uuid" to setOf("Uuid"))

        /** A class the runtime library compiles to, by which its classes are found. */
        private const val LIBRARY_CLASS = "com/isycat/ktox/runtime/KtoxSequencesKt.class"

        /** The classes of the runtime library: the jar (or the directory) holding them on ktox's own classpath. */
        val libraryClassesRoot: File? by lazy { rootOf(LIBRARY_CLASS, KtoxKotlinRuntime::class.java.classLoader) }

        /**
         * The classpath root - a jar or a directory - that holds [resource] for [loader], or null where it holds none.
         */
        fun rootOf(
            resource: String,
            loader: ClassLoader,
        ): File? {
            val url = loader.getResource(resource) ?: return null
            return when (url.protocol) {
                "jar" -> File(java.net.URI(url.path.substringBefore("!/")))
                "file" -> {
                    var root = File(url.toURI())
                    repeat(resource.count { it == '/' } + 1) { root = root.parentFile }
                    root
                }
                else -> null
            }
        }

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
         * which, so the declarations that spell one of the names are analyzed here, and no others: an edit to one file
         * settles every file of the program. Nothing else has listed the file yet, and what is taken out was never in it
         * for anything that reads it afterwards.
         */
        fun settle(files: Collection<KtFile>) {
            for (file in files) {
                if (file.getUserData(SETTLED) != null) continue
                val known = file.getUserData(KNOWN)
                file.putUserData(SETTLED, known ?: emptySet())
                if (known != null) continue
                val declared = file.declarations.filterIsInstance<KtNamedFunction>().filter { it.getUserData(DECLARED) == true }
                if (declared.isEmpty()) continue
                val named = declared.mapNotNullTo(HashSet()) { it.name }
                val reached = HashSet<KtNamedFunction>()
                val pending = ArrayDeque<KtDeclaration>(file.declarations.filter { it.getUserData(DECLARED) != true })
                while (pending.isNotEmpty()) {
                    val declaration = pending.removeFirst()
                    val spelled = declaration.collectDescendantsOfType<KtSimpleNameExpression> { it.getReferencedName() in named }
                    if (spelled.isEmpty()) continue
                    KtoxAnalysis.prime(declaration)
                    for (reference in spelled) {
                        if (reference !is KtNameReferenceExpression) continue
                        val target = KtoxAnalysis.declarationOfReference(reference) as? KtNamedFunction ?: continue
                        if (target.getUserData(DECLARED) == true && reached.add(target)) pending.addLast(target)
                    }
                }
                file.putUserData(SETTLED, reached.mapNotNullTo(LinkedHashSet()) { it.getUserData(ID) })
                for (function in declared) {
                    if (function in reached) continue
                    KtoxAnalysis.describe(function)
                    function.delete()
                }
            }
        }
    }
}
