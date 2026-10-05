package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtTypeAlias
import java.io.File
import java.security.MessageDigest

/**
 * The DECLARATION SHAPES of a module, one entry per declaration — what [KtoxApiSignature] hashes as
 * a whole, kept per declaration so a change yields the NAMES that changed, not just the fact.
 *
 * A shape is everything about a declaration another file's emission can depend on (see
 * [KtoxApiSignature] for the rules): modifiers and annotations, type parameters and bounds, the
 * receiver, parameters with their default values, the declared type — or, with no declared type,
 * the text the type is INFERRED from. A class's shape is its kind, header and supertypes; its
 * members are declarations of their own.
 */
object KtoxDeclarationShapes {
    /** One declaration's shape. */
    class Decl(
        val simpleName: String,
        val hash: String,
        /** Identifiers of the text other files see: signature, inferred-type source, supertypes. */
        val signatureNames: Set<String>,
        /** For a class: the simple names of its supertypes (their subtype set changes with it). */
        val supertypeNames: Set<String>,
        /**
         * The shape with every parameter default's TEXT replaced by a marker: unchanged while [hash]
         * moved means only default values moved — see [Changes.defaultsOnly].
         */
        val baseHash: String = hash,
        /**
         * The parameter names in order, a vararg prefixed `*` — a function's, or a class's primary
         * constructor's. Empty for anything whose uses cannot be told apart by name (an operator).
         */
        val parameters: List<String> = emptyList(),
        /** Parameter name → digest of its default value's text, for the parameters in [parameters]. */
        val defaults: Map<String, String> = emptyMap(),
    )

    /**
     * One file's shapes. [header] covers the package and the file annotations; [imports] maps each
     * import's text digest to the one name it brings into scope — its alias or last segment, `*` for
     * a star import (see [changes]).
     */
    class FileShape(
        val id: String,
        val header: String,
        val declarations: Map<String, Decl>,
        val imports: Map<String, String> = emptyMap(),
    )

    class ModuleShapes(
        val files: Map<String, FileShape>,
    ) {
        /**
         * These shapes plus a pseudo-file for a live library symbol index (FQN → output path): a
         * library declaration whose path moves changes every require of it, which no source shape
         * of THIS module records.
         */
        fun withLibraryIndex(index: Map<String, String>): ModuleShapes {
            if (index.isEmpty()) return this
            val decls = LinkedHashMap<String, Decl>()
            for ((fqn, path) in index.entries.sortedBy { it.key }) {
                decls[fqn] = Decl(fqn.substringAfterLast('.'), digest(path), emptySet(), emptySet())
            }
            return ModuleShapes(files + (LIBRARY_INDEX_ID to FileShape(LIBRARY_INDEX_ID, "", decls)))
        }

        /** One hash for the whole module — equal exactly when every file's shape is equal. */
        val moduleHash: String by lazy {
            digest(
                files.entries.sortedBy { it.key }.joinToString("\n") { (id, f) ->
                    id + "|" + f.header + "|" + f.imports.keys.sorted().joinToString(",") + "|" +
                        f.declarations.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.hash}" }
                },
            )
        }
    }

    /**
     * The shapes of [files], each identified by [idOf] — an identity that must not move with the
     * checkout, and that changes when the file's OUTPUT PATH changes (a file moved between
     * directories changes every require of its declarations).
     */
    fun of(
        files: Map<File, KtFile>,
        idOf: (File, KtFile) -> String,
    ): ModuleShapes = ModuleShapes(files.entries.associate { (file, ktFile) -> idOf(file, ktFile).let { it to fileShape(it, ktFile) } })

    fun fileShape(
        id: String,
        ktFile: KtFile,
    ): FileShape {
        val header =
            digest(
                buildString {
                    append(ktFile.packageFqName.asString()).append('\n')
                    // A file-level marker (@file:KvSource, @file:KtoxLibrarySource, @file:JvmName)
                    // decides whether and where the file's declarations exist at all.
                    append(ktFile.fileAnnotationList?.text ?: "").append('\n')
                },
            )
        // Imports steer resolution, each through the one name it brings into scope — see [changes].
        val imports =
            ktFile.writtenImportDirectives().associate { directive ->
                val name = if (directive.isAllUnder) null else directive.aliasName ?: directive.importedFqName?.shortName()?.asString()
                digest(directive.text) to (name ?: STAR)
            }
        val declarations = LinkedHashMap<String, Decl>()
        for (declaration in ktFile.declarations) collect(declaration, "", declarations)
        return FileShape(id, header, declarations, imports)
    }

    private fun collect(
        declaration: KtDeclaration,
        container: String,
        into: MutableMap<String, Decl>,
    ) {
        val name = (declaration as? KtNamedDeclaration)?.name ?: declaration.javaClass.simpleName
        val kind = declaration.javaClass.simpleName
        var key = "$container$name#$kind"
        var ordinal = 1
        while (key in into) key = "$container$name#$kind#${++ordinal}"
        val shape = StringBuilder()
        val signature = ArrayList<org.jetbrains.kotlin.com.intellij.psi.PsiElement?>()
        val supertypes = HashSet<String>()
        val defaultTexts = ArrayList<String>()
        var parameters: List<KtParameter> = emptyList()
        shape.append(kind).append('|').append(declaration.modifierList?.text ?: "").append('|').append(name).append('|')
        signature += declaration.modifierList
        when (declaration) {
            is KtNamedFunction -> {
                shape.append(declaration.typeParameterList?.text ?: "").append('|')
                shape.append(declaration.typeConstraintList?.text ?: "").append('|')
                shape.append(declaration.receiverTypeReference?.text ?: "").append('|')
                shape.append(declaration.valueParameters.joinToString(",") { parameterShape(it, defaultTexts) }).append('|')
                shape.append(declaration.typeReference?.text ?: "").append('|')
                signature += listOf(declaration.typeParameterList, declaration.typeConstraintList, declaration.receiverTypeReference, declaration.valueParameterList, declaration.typeReference)
                // An operator's uses spell no name to find their arguments by: any change to it is whole.
                if (!declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPERATOR_KEYWORD)) parameters = declaration.valueParameters
                if (declaration.hasBlockBody()) {
                    shape.append("block")
                } else {
                    shape.append("expr")
                    // No declared type: the expression body IS the type other files see.
                    if (declaration.typeReference == null) {
                        shape.append('=').append(declaration.bodyExpression?.text ?: "")
                        signature += declaration.bodyExpression
                    }
                }
                // An inline function's body is compiled into its callers.
                if (declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.INLINE_KEYWORD)) {
                    shape.append("|inline=").append(declaration.bodyExpression?.text ?: "")
                }
            }

            is KtProperty -> {
                shape.append(declaration.typeParameterList?.text ?: "").append('|')
                shape.append(declaration.receiverTypeReference?.text ?: "").append('|')
                shape.append(declaration.typeReference?.text ?: "").append('|')
                shape.append(if (declaration.isVar) "var" else "val").append('|')
                shape.append(if (declaration.hasDelegate() || declaration.isDeferredLoadTimeVal()) "delegated" else "plain").append('|')
                // A custom accessor turns a field read into a call.
                shape.append(declaration.accessors.joinToString(",") { a -> (if (a.isGetter) "get" else "set") + (if (a.hasBody()) "+body" else "") })
                signature += listOf(declaration.typeParameterList, declaration.receiverTypeReference, declaration.typeReference)
                if (declaration.typeReference == null) {
                    val getterBody = declaration.getter?.takeIf { !it.hasBlockBody() }?.bodyExpression
                    shape.append("|=").append(declaration.initializer?.text ?: "")
                    shape.append("|by ").append(declaration.delegateExpression?.text ?: "")
                    shape.append("|get=").append(getterBody?.text ?: "")
                    signature += listOf(declaration.initializer, declaration.delegateExpression, getterBody)
                }
                // A const is compiled into its readers.
                if (declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.CONST_KEYWORD)) {
                    shape.append("|const=").append(declaration.initializer?.text ?: "")
                }
            }

            is KtClassOrObject -> {
                shape.append(
                    when {
                        declaration is KtEnumEntry -> "entry"
                        declaration is KtClass && declaration.isInterface() -> "interface"
                        declaration is KtClass -> "class"
                        else -> "object"
                    },
                ).append('|')
                shape.append(declaration.typeParameterList?.text ?: "").append('|')
                shape.append(declaration.typeConstraintList?.text ?: "").append('|')
                shape.append(declaration.superTypeListEntries.joinToString(",") { it.text }).append('|')
                shape.append(declaration.primaryConstructor?.valueParameters?.joinToString(",") { parameterShape(it, defaultTexts) } ?: "")
                signature += listOf(declaration.typeParameterList, declaration.typeConstraintList, declaration.getSuperTypeList(), declaration.primaryConstructor)
                parameters = declaration.primaryConstructor?.valueParameters ?: emptyList()
                declaration.superTypeListEntries.forEach { entry ->
                    entry.typeReference?.let { ref -> KtoxMentions.identifiersIn(ref).lastOrNull()?.let { supertypes += it } }
                    entry.typeAsUserType?.referencedName?.let { supertypes += it }
                }
                for (member in declaration.declarations) collect(member, "$container$name.", into)
            }

            is KtTypeAlias -> {
                shape.append(declaration.typeParameterList?.text ?: "").append('|')
                shape.append(declaration.getTypeReference()?.text ?: "")
                signature += listOf(declaration.typeParameterList, declaration.getTypeReference())
            }

            else -> {
                // Secondary constructors, init blocks, …: their header is their visible shape.
                shape.append(declaration.text.substringBefore('{').trim())
                signature += declaration
            }
        }
        val pieces = shape.toString().split(DEFAULT_MARK)
        val full =
            buildString {
                append(pieces[0])
                for (i in 1 until pieces.size) append(defaultTexts[i - 1]).append(pieces[i])
            }
        into[key] =
            Decl(
                simpleName = name,
                hash = digest(full),
                signatureNames = signature.flatMapTo(HashSet()) { KtoxMentions.identifiersIn(it) },
                supertypeNames = supertypes,
                baseHash = digest(pieces.joinToString("?")),
                parameters = parameters.map { (if (it.isVarArg) "*" else "") + (it.name ?: "_") },
                defaults = parameters.filter { it.defaultValue != null }.associate { (it.name ?: "_") to digest(it.defaultValue!!.text) },
            )
    }

    /** Stands in for a default value's text in the shape until [collect] knows which hash it builds. */
    private val DEFAULT_MARK = Char(0).toString()

    /**
     * A parameter's shape. Its default value's TEXT is recorded in [defaultTexts] and marked in place:
     * call sites in other files can emit it (a zero-argument value-class construction IS its default;
     * a supertype constructor argument left to its default is emitted in the subclass's file), but
     * only the uses that OMIT the argument — which is why a change to that text alone is told apart.
     */
    private fun parameterShape(
        parameter: KtParameter,
        defaultTexts: MutableList<String>,
    ): String =
        (parameter.modifierList?.text ?: "") + " " +
            (parameter.valOrVarKeyword?.text?.let { "$it " } ?: "") +
            parameter.name + ":" + (parameter.typeReference?.text ?: "") +
            (
                parameter.defaultValue?.let {
                    defaultTexts += it.text
                    "=" + DEFAULT_MARK
                } ?: ""
            )

    /** A declaration reshaped only in its default values' text. */
    class DefaultChange(
        /** Its parameter names in order, a vararg prefixed `*`. */
        val parameters: List<String>,
        /** The parameters whose default text moved. */
        val changed: Set<String>,
    )

    /**
     * What moved between two recordings. A declaration whose shape moved ONLY in its default values'
     * text is kept apart: no signature or inferred type depends on that text, only a use that OMITS
     * the argument does — see [KtoxAffectedFiles].
     */
    class Changes(
        /** Names reshaped in full — see [changedNames]. */
        val names: Set<String>,
        /** Simple name → its declarations reshaped only in default text. Never a name in [names]. */
        val defaultsOnly: Map<String, List<DefaultChange>>,
    )

    fun changes(
        before: ModuleShapes,
        after: ModuleShapes,
    ): Changes {
        val names = HashSet<String>()
        val defaultsOnly = HashMap<String, MutableList<DefaultChange>>()
        for (id in before.files.keys + after.files.keys) {
            val old = before.files[id]
            val new = after.files[id]
            if (old == null || new == null || old.header != new.header) {
                listOfNotNull(old, new).forEach { f ->
                    f.declarations.values.forEach { d ->
                        names += d.simpleName
                        names += d.supertypeNames
                    }
                }
                continue
            }
            if (old.imports != new.imports) {
                // The file itself re-emits anyway. Another file sees an import move only through an outward
                // shape spelling the name it brings in (a star import can bring in any), and a supertype
                // resolved through it may be another class now, whose subtype set moved.
                val moved = ((old.imports - new.imports.keys).values + (new.imports - old.imports.keys).values).toSet()
                val any = STAR in moved
                for (f in listOf(old, new)) {
                    for (d in f.declarations.values) {
                        if (any || d.signatureNames.any { it in moved }) names += d.simpleName
                        d.supertypeNames.filterTo(names) { any || it in moved }
                    }
                }
            }
            for (key in old.declarations.keys + new.declarations.keys) {
                val o = old.declarations[key]
                val n = new.declarations[key]
                if (o?.hash == n?.hash) continue
                if (o != null && n != null && o.baseHash == n.baseHash && o.parameters == n.parameters) {
                    val moved = (o.defaults.keys + n.defaults.keys).filterTo(HashSet()) { o.defaults[it] != n.defaults[it] }
                    if (moved.isNotEmpty()) {
                        defaultsOnly.getOrPut(n.simpleName) { ArrayList() } += DefaultChange(n.parameters, moved)
                        continue
                    }
                }
                listOfNotNull(o, n).forEach { d -> names += d.simpleName }
                // Its supertypes' subtype sets move only when it appears, disappears or changes supertypes: a
                // reshaped header (a KV spec's annotation arguments) is no business of its siblings.
                if (o == null || n == null || o.supertypeNames != n.supertypeNames) {
                    listOfNotNull(o, n).forEach { d -> names += d.supertypeNames }
                }
            }
        }
        return Changes(names, defaultsOnly.filterKeys { it !in names })
    }

    /**
     * The simple names whose declarations differ between [before] and [after]: added, removed or
     * reshaped declarations (with the supertypes of one that appeared, disappeared or changed its
     * supertypes — their subtype sets moved), every name of a file whose package or file annotations
     * changed or that appeared or disappeared, and the declarations an import move reaches.
     * Default-only changes count here; [changes] tells them apart.
     */
    fun changedNames(
        before: ModuleShapes,
        after: ModuleShapes,
    ): Set<String> = changes(before, after).let { it.names + it.defaultsOnly.keys }

    // ── Persistence ────────────────────────────────────────────────────────

    private const val LIBRARY_INDEX_ID = "::library-index"

    /** The name a star import brings into scope: any. */
    private const val STAR = "*"

    /** Between a file's import entries: no identifier spells it. */
    private const val IMPORT_SEPARATOR = "\u001f"

    private const val FILE_NAME = "ktox-declaration-shapes.txt"
    private const val FORMAT = "ktox-declaration-shapes v3"

    fun fileIn(scratchDir: File): File = File(scratchDir, FILE_NAME)

    fun write(
        scratchDir: File,
        shapes: ModuleShapes,
    ) {
        scratchDir.mkdirs()
        val text =
            buildString {
                appendLine(FORMAT)
                for ((id, f) in shapes.files.entries.sortedBy { it.key }) {
                    appendLine("F\t$id\t${f.header}\t" + f.imports.entries.sortedBy { it.key }.joinToString(IMPORT_SEPARATOR) { "${it.key}=${it.value}" })
                    for ((key, d) in f.declarations) {
                        appendLine(
                            "D\t$key\t${d.simpleName}\t${d.hash}\t" +
                                d.signatureNames.sorted().joinToString(",") + "\t" + d.supertypeNames.sorted().joinToString(",") + "\t" +
                                d.baseHash + "\t" + d.parameters.joinToString(",") + "\t" +
                                d.defaults.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" },
                        )
                    }
                }
            }
        val target = fileIn(scratchDir)
        val tmp = File(scratchDir, "$FILE_NAME.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    /** The shapes last recorded in [scratchDir], or null when none (or an unreadable format) exist. */
    fun read(scratchDir: File): ModuleShapes? {
        val file = fileIn(scratchDir)
        if (!file.isFile) return null
        val lines = runCatching { file.readLines() }.getOrNull() ?: return null
        if (lines.firstOrNull() != FORMAT) return null
        val files = LinkedHashMap<String, FileShape>()
        var id: String? = null
        var header = ""
        var imports: Map<String, String> = emptyMap()
        var decls = LinkedHashMap<String, Decl>()
        fun flush() {
            id?.let { files[it] = FileShape(it, header, decls, imports) }
        }
        for (line in lines.drop(1)) {
            val parts = line.split('\t')
            when (parts.firstOrNull()) {
                "F" -> {
                    flush()
                    id = parts.getOrNull(1) ?: return null
                    header = parts.getOrNull(2) ?: return null
                    imports =
                        (parts.getOrNull(3) ?: return null)
                            .split(IMPORT_SEPARATOR)
                            .filter { it.isNotEmpty() }
                            .associate { it.substringBefore('=') to it.substringAfter('=') }
                    decls = LinkedHashMap()
                }

                "D" -> {
                    if (parts.size < 9) return null
                    decls[parts[1]] =
                        Decl(
                            simpleName = parts[2],
                            hash = parts[3],
                            signatureNames = parts[4].split(',').filter { it.isNotEmpty() }.toSet(),
                            supertypeNames = parts[5].split(',').filter { it.isNotEmpty() }.toSet(),
                            baseHash = parts[6],
                            parameters = parts[7].split(',').filter { it.isNotEmpty() },
                            defaults = parts[8].split(',').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to it.substringAfter('=') },
                        )
                }
            }
        }
        flush()
        return ModuleShapes(files)
    }

    private fun digest(text: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(text.toByteArray())
            .joinToString("") { byte -> "%02x".format(byte) }
            .take(32)
}
