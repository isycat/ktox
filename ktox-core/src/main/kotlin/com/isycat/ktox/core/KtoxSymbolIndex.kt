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
    private val supertypeNames: Set<String>,
    /**
     * Every program enum that names a supertype - `enum class Suit : Labelled` - in the order the files list them.
     *
     * An entry is a bare value at runtime, so a member call through the INTERFACE has nothing to dispatch on: the
     * lowering asks, of each receiver typed as an interface, which of these enums its value can be, and an enum here
     * carries what answers for its entries. Empty for a program whose enums implement nothing, which asks no question
     * at all.
     */
    val enumsWithSupertypes: List<org.jetbrains.kotlin.psi.KtClass>,
    /**
     * Every enum the program declares and ktox emits, in the order the files list them: what a value typed as no enum
     * in particular (`Enum<*>`, a type parameter bounded by it) may be an entry of.
     */
    val programEnums: List<org.jetbrains.kotlin.psi.KtClass>,
) {
    /**
     * Whether any class or object in the program NAMES [name] as a supertype.
     *
     * Asked before an abstract member is routed through an accessor ([isAbstractMember]). An
     * interface nothing implements is not a contract with implementors — it is a typed SHAPE over
     * foreign data (`GameUI.CustomUIConfig() as PocketUIConfigShape`), whose values are engine
     * objects carrying plain fields and no accessor anyone could have emitted. Reading one through
     * a `getX()` is a guaranteed nil; reading it as a field is what the idiom means.
     */
    fun hasSourceImplementor(name: String?): Boolean = name != null && name in supertypeNames

    /**
     * Members the LOWERING wrote into a class after this index was built — see [register].
     *
     * An overlay rather than a rebuild, and consulted only AFTER the built maps, so a synthesized
     * member can add a symbol that was missing but never displace one that was already there:
     * first-match semantics for everything the source itself declares stay exactly as built.
     */
    private val synthesizedByShortName =
        java.util.concurrent.ConcurrentHashMap<String, MutableList<KtNamedDeclaration>>()
    private val synthesizedByFqn = java.util.concurrent.ConcurrentHashMap<String, KtNamedDeclaration>()

    /** Every declaration with this simple name — the plural-scan set, in original traversal order. */
    fun declarationsNamed(name: String): List<KtNamedDeclaration> {
        val declared = standing(byShortName[name] ?: emptyList())
        val synthesized = synthesizedByShortName[name] ?: return declared
        return declared + synthesized
    }

    /** The FIRST declaration the singular scan (which also sees companion members) would return. */
    fun firstNamedDeep(name: String): KtNamedDeclaration? =
        byShortNameDeep[name]?.takeIf { it.isValid } ?: synthesizedByShortName[name]?.firstOrNull()

    /**
     * [declarations] that are still in their tree. A function of the Kotlin runtime that a file names and does not
     * call is taken out of the file when it is lowered ([KtoxKotlinRuntime]), after this index was built.
     */
    private fun standing(declarations: List<KtNamedDeclaration>): List<KtNamedDeclaration> =
        if (declarations.all { it.isValid }) declarations else declarations.filter { it.isValid }

    /** The first declaration whose fully-qualified name equals [name]. */
    fun firstByFqn(name: String): KtNamedDeclaration? = byFqn[name] ?: synthesizedByFqn[name]

    /**
     * Records a member the lowering has just written into [ownerFqn]'s body, so the rest of the run
     * resolves it exactly as it resolves a hand-written one.
     *
     * The index is built from the PRISTINE trees, before any lowering runs — that traversal is the
     * transpiler's hottest path and is paid once. A member synthesized afterwards is therefore
     * invisible to every resolution question asked about it, which is not a missed optimisation but
     * a WRONG ANSWER: a delegation forwarder that resolves to nothing reads as a plain FIELD, so
     * `w.name` emitted a nil field access sitting next to the `getName()` the same pass had just
     * written for it.
     */
    fun register(
        ownerFqn: String?,
        member: KtNamedDeclaration,
    ) {
        val name = member.name ?: return
        synthesizedByShortName.computeIfAbsent(name) { java.util.concurrent.CopyOnWriteArrayList() }.add(member)
        ownerFqn?.let { synthesizedByFqn.putIfAbsent("$it.$name", member) }
    }

    companion object {
        /**
         * Identity-keyed cache: a transpile run passes the SAME `allFiles` list instance for
         * every file it processes, so files 2..N hit their entry. Bounded at TWO entries (one
         * per concurrently-running transpile task — e.g. a dota addon's :lua and :panorama under
         * Gradle parallel execution) and cleared beyond that, so a long-lived Gradle daemon
         * never accumulates stale PSI forests.
         */
        private val indexCache = java.util.IdentityHashMap<List<KtFile>, KtoxSymbolIndex>()

        @Synchronized
        fun forFiles(allFiles: List<KtFile>): KtoxSymbolIndex {
            indexCache[allFiles]?.let { return it }
            if (indexCache.size >= 2) indexCache.clear()
            val index = build(allFiles)
            indexCache[allFiles] = index
            return index
        }

        /**
         * The current THREAD's index, for the free-function type-inference helpers in
         * [KtElementExtensions] that have no [KtoxResolution] in reach (they receive bare PSI).
         * [KtFileTranspiler]'s init pins its own `allFiles` index to the transpiling thread
         * before any lowering/emission runs. A global slot here was NONDETERMINISTIC: two
         * transpile tasks running in parallel (lua + panorama) alternately overwrote it, so
         * inference mid-file could consult the OTHER project's index — value-class erasure
         * flip-flopped between otherwise identical builds. Null only for throwaway
         * constructions that never transpile.
         */
        private val currentByThread = ThreadLocal<KtoxSymbolIndex?>()

        init {
            KtoxRunState.onReset {
                synchronized(this) { indexCache.clear() }
                currentByThread.remove()
            }
        }

        fun current(): KtoxSymbolIndex? = currentByThread.get()

        /** Public for language modules' PARALLEL emission phases: every worker thread must
         * pin the run's index before emitting (the inference helpers read [current]). */
        fun pinToThread(index: KtoxSymbolIndex) = currentByThread.set(index)

        private fun build(allFiles: List<KtFile>): KtoxSymbolIndex {
            val short = HashMap<String, MutableList<KtNamedDeclaration>>()
            val deep = HashMap<String, KtNamedDeclaration>()
            val fqn = HashMap<String, KtNamedDeclaration>()
            val supertypes = HashSet<String>()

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
                        for (entry in decl.superTypeListEntries) {
                            entry.typeReference
                                ?.text
                                ?.substringBefore('<')
                                ?.substringBefore('(')
                                ?.trim()
                                ?.substringAfterLast('.')
                                ?.let { supertypes.add(it) }
                        }
                        for (member in decl.declarations) {
                            if (member is KtNamedDeclaration) {
                                addShort(member)
                                addDeep(member)
                                declFqn?.let { owner -> member.name?.let { addFqn("$owner.$it", member) } }
                            }
                            // One level of nested class/object (companion) members, in BOTH scans.
                            // The plural scan used to skip them, so a companion member was
                            // invisible to receiver-scoped resolution whenever ANY class declared
                            // an instance member of the same name — `CompAfter.a` next to an
                            // unrelated `val a` degraded to a raw field index and the companion's
                            // accessor never ran.
                            if (member is KtClassOrObject) {
                                for (inner in member.declarations) {
                                    if (inner is KtNamedDeclaration) {
                                        addShort(inner)
                                        addDeep(inner)
                                    }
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
            // An object LITERAL that answers an interface property with a getter body implements it as a class would: its
            // reads go through the accessor the literal carries. (A literal of plain values keeps the interface a shape
            // over data, read as fields.)
            for (f in allFiles) {
                for (literal in org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.collectElementsOfType(
                    f,
                    org.jetbrains.kotlin.psi.KtObjectLiteralExpression::class.java,
                )) {
                    val declaration = literal.objectDeclaration
                    val answersWithGetter =
                        declaration.body?.properties.orEmpty().any {
                            it.getter?.bodyExpression != null && it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)
                        }
                    if (!answersWithGetter) continue
                    for (entry in declaration.superTypeListEntries) {
                        entry.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim()?.substringAfterLast('.')
                            ?.let { supertypes.add(it) }
                    }
                }
            }
            val enums =
                allFiles.flatMap { f ->
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                        .collectElementsOfType(f, org.jetbrains.kotlin.psi.KtClass::class.java)
                        .filter {
                            it.isEnum() && !it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) && !it.isDefinitionSuppressed()
                        }
                }
            return KtoxSymbolIndex(short, deep, fqn, supertypes, enums.filter { it.superTypeListEntries.isNotEmpty() }, enums)
        }
    }
}
