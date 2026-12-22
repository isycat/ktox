package com.isycat.ktox.cpp.transpiler

import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.KtElementTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtFileTranspiler
import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.TranspilerWriter
import com.isycat.ktox.core.collectOperatorOverloadClasses
import com.isycat.ktox.core.declaredExtensionFreeName
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.resolveImportedClassNativeName
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtTypeAlias
import org.jetbrains.kotlin.psi.KtTypeParameter
import kotlin.reflect.KClass

class CppFileTranspiler(
    file: KtFile,
    private val skipIncludePackages: Set<String> = DEFAULT_SKIP_INCLUDE_PACKAGES,
    private val rootNamespace: String = "",
    private val symbolIndex: Map<String, String> = emptyMap(),
    allFiles: List<KtFile>,
    failOnUnsupported: Boolean = true,
) : KtFileTranspiler(file, allFiles, failOnUnsupported) {
    // C++'s words, and the C library's global-namespace functions a top-level declaration would redefine.
    override val reservedTopLevelNames: Set<String>
        get() = KotlinMetadata.CPP_RESERVED_NAMES + KotlinMetadata.CPP_LIBRARY_GLOBAL_NAMES

    // An extension on a primitive receiver is emitted under its bare name: a reserved one renames.
    override val renamesReservedExtensionFunctions: Boolean
        get() = true

    // C++'s words: a member named with one (`bool not()`, `int32_t new;`) does not compile.
    override val reservedMemberNames: Set<String>
        get() = KotlinMetadata.CPP_RESERVED_NAMES

    // C++ functions overload by their parameters: an overloaded member keeps its Kotlin name.
    override val overloadsByParameters: Boolean
        get() = true

    internal val writer = CppWriter()

    override val operatorOverloadClasses by lazy { file.collectOperatorOverloadClasses() }

    /**
     * Maps Kotlin extension function name → C++ free-function name for top-level
     * extension functions declared in this file.  At call sites,
     * `receiver.fn(args)` is emitted as `fn(receiver, args)`.
     */
    internal val extensionFunctions: Map<String, String> by lazy { collectExtensionFunctions() }

    /**
     * All property names (across all classes in the file) that have explicit getters or `by lazy`
     * delegates.  At call sites `receiver.prop` is emitted as `receiver.getProp()`.
     */
    internal val computedPropertyNames: Set<String> by lazy { collectComputedPropertyNames() }

    /**
     * The properties of the class whose accessors are being emitted that are stored in a PLAIN field of their own
     * name (a plain getter, whatever the setter does): `field` inside such a property's accessor names that field.
     * Every other backing-field read is the hidden `__x_field` slot beside a bodied getter. Set by
     * [CppClassTranspiler] around a class body, restored after, so a nested class's names never bleed.
     */
    internal var plainStoredProperties: Set<String> = emptySet()

    /**
     * All `var` property names in classes that have an explicit setter body.
     * At assignment sites `receiver.prop = value` is emitted as `receiver.setProp(value)`.
     */
    internal val settablePropertyNames: Set<String> by lazy { collectSettablePropertyNames() }

    /**
     * Every declaration this file EMITS, in emission order, with nested classifiers hoisted to the top level.
     *
     * The registries below answer questions about what the emitted file contains, so they ask this rather than
     * `file.declarations`: a nested enum is emitted as a flat one, and a registry that never saw it spelt
     * `Outer.Kind.SECOND` as a member read on a value instead of `Kind::SECOND`.
     */
    private val emittedDeclarations: List<org.jetbrains.kotlin.psi.KtDeclaration> by lazy {
        dependencyOrdered(hoistingNestedClassifiers(file.declarations))
    }

    /**
     * [declarations] with every classifier a declaration reads - an enum, a class, an interface, an object - moved
     * ahead of it where the source declares the classifier later. Kotlin resolves across the whole file; a C++
     * translation unit is read in order, and an object's initializer naming an enum entry (`val stage = Stage.START`),
     * a class extending one declared below it, a top-level value built from one, needs the type complete there.
     * `Stage` was an undeclared identifier.
     *
     * A classifier's supertypes are placed before it whatever else is asked (a base must be complete); a classifier
     * named in a body or an initializer is pulled ahead only where none of its own supertypes is the declaration being
     * placed - a sealed class's subclass stays after the owner that names it - and a cycle keeps the source order.
     * Functions are declared ahead of their callers already ([emitPrototypesFor]).
     */
    private fun dependencyOrdered(declarations: List<org.jetbrains.kotlin.psi.KtDeclaration>): List<org.jetbrains.kotlin.psi.KtDeclaration> {
        val classifiers = HashMap<String, KtClassOrObject>()
        for (declaration in declarations) {
            if (declaration is KtClassOrObject) declaration.name?.let { classifiers[it] = declaration }
        }
        if (classifiers.size < 2) return declarations
        fun supertypesOf(classifier: KtClassOrObject): List<KtClassOrObject> =
            classifier.superTypeListEntries.mapNotNull { entry ->
                entry.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim()?.let { classifiers[it] }
            }.filter { it !== classifier }
        /** Every classifier [classifier] extends, transitively. */
        fun bases(classifier: KtClassOrObject): Set<KtClassOrObject> {
            val out = LinkedHashSet<KtClassOrObject>()
            val queue = ArrayDeque(supertypesOf(classifier))
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                if (out.add(next)) queue.addAll(supertypesOf(next))
            }
            return out
        }
        /** The outers of an inner class (core's INNER_CLASS_OUTER), up the chain: declared ahead of it, never pulled. */
        fun outersOf(declaration: org.jetbrains.kotlin.psi.KtDeclaration): Set<String> {
            val out = HashSet<String>()
            var outer = (declaration as? org.jetbrains.kotlin.psi.KtClass)?.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INNER_CLASS_OUTER)
            while (outer != null && out.add(outer)) {
                outer = classifiers[outer]?.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INNER_CLASS_OUTER)
            }
            return out
        }
        fun named(declaration: org.jetbrains.kotlin.psi.KtDeclaration): List<KtClassOrObject> {
            val names = LinkedHashSet<String>()
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .collectElementsOfType(declaration, org.jetbrains.kotlin.psi.KtNameReferenceExpression::class.java)
                .forEach { names += it.getReferencedName() }
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .collectElementsOfType(declaration, org.jetbrains.kotlin.psi.KtUserType::class.java)
                .forEach { type -> type.referencedName?.let { names += it } }
            // A check or a cast against an ENUM, or against an interface enums implement, reads the enum core stamped
            // (ENUM_TYPE_CHECK, ENUM_IMPLEMENTORS): the type written may be a placeholder of core's own (`__ktox_E0` in
            // the function that reads an entry through `Enum<*>`, which core puts first in the file).
            val checks =
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.collectElementsOfType(declaration, org.jetbrains.kotlin.psi.KtIsExpression::class.java) +
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.collectElementsOfType(declaration, org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS::class.java) +
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.collectElementsOfType(declaration, org.jetbrains.kotlin.psi.KtWhenConditionIsPattern::class.java)
            for (check in checks) {
                check.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_TYPE_CHECK)?.let { names += it }
                check.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_IMPLEMENTORS)?.let { names += it }
            }
            // An inner class precedes its outer, which is forward-declared for it and whose members that reach the
            // inner are defined after both (the emission loop's arrangement): the outer is no dependency of the inner.
            names.removeAll(outersOf(declaration))
            return names.mapNotNull { classifiers[it] }.filter { it !== declaration }
        }
        val ordered = ArrayList<org.jetbrains.kotlin.psi.KtDeclaration>(declarations.size)
        val placed = HashSet<org.jetbrains.kotlin.psi.KtDeclaration>()
        val visiting = HashSet<org.jetbrains.kotlin.psi.KtDeclaration>()
        fun place(declaration: org.jetbrains.kotlin.psi.KtDeclaration) {
            if (declaration in placed || !visiting.add(declaration)) return
            if (declaration is KtClassOrObject) for (base in supertypesOf(declaration)) place(base)
            for (dependency in named(declaration)) {
                if (dependency in placed || dependency in visiting) continue
                if (bases(dependency).any { it in visiting }) continue
                place(dependency)
            }
            visiting.remove(declaration)
            if (placed.add(declaration)) ordered.add(declaration)
        }
        for (declaration in declarations) place(declaration)
        return ordered
    }

    /** The last classifier this file emits: a definition deferred after it stands after every class of the file. */
    internal val lastEmittedClassifierName: String? by lazy {
        emittedDeclarations.filterIsInstance<KtClassOrObject>().lastOrNull()?.name
    }

    /** Names of `enum class` declarations this file emits, a nested one included. */
    internal val enumClassNames: Set<String> by lazy {
        emittedDeclarations
            .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
            .filter { it.isEnum() }
            .mapNotNull { it.name }
            .toSet()
    }

    /** Names of `object` declarations that are singleton (non-companion), visible from this file. */
    // With the NESTED objects this file hoists to the top level (a sealed class's `object Empty : Shape()`).
    internal val objectSingletonNames: Set<String> by lazy {
        collectObjectSingletonNames() +
            emittedDeclarations
                .filterIsInstance<org.jetbrains.kotlin.psi.KtObjectDeclaration>()
                .filter { !it.isCompanion() }
                .mapNotNull { it.name }
    }

    /**
     * The objects that EXTEND a reference class (`object Empty : Shape()`): each is emitted as that class, its
     * instance a shared_ptr, so it stands where a Shape does and is compared by identity.
     */
    internal val pointerObjectNames: Set<String> by lazy {
        emittedDeclarations
            .filterIsInstance<org.jetbrains.kotlin.psi.KtObjectDeclaration>()
            .filter { obj ->
                // A reference class it extends, or a reference INTERFACE it implements (`data object Tick : Event`):
                // either way the object stands where a reference of that type does.
                obj.superTypeListEntries.any { typeModel.isPointer(it.typeReference?.text?.substringBefore('<')?.trim()) }
            }
            .mapNotNull { it.name }
            .toSet()
    }

    /** Whether values of the type [name] are shared references: a reference class's, or a [pointerObjectNames] object's. */
    internal fun isReferenceType(name: String?): Boolean =
        typeModel.isPointer(name) || name?.trim()?.trimEnd('?')?.substringAfterLast('.') in pointerObjectNames

    /**
     * The user-class classifier: WHICH emission kind each visible class takes (reference,
     * value, enum, native, …). Every representation decision — shared_ptr wrapping,
     * `->` vs `.`, make_shared construction, eq routing — consults this one index.
     */
    internal val typeModel: CppTypeModel by lazy { CppTypeModel(allFiles) }

    /** Per-file counter naming the local structs behavior object literals emit. */
    private var objectLiteralCounter = 0

    internal fun nextObjectLiteralId(): Int = objectLiteralCounter++

    /** Names of classes that have a companion object, visible from this file. */
    internal val companionClasses: Set<String> by lazy { collectClassesWithCompanions() }

    /** The classes among [companionClasses] with type parameters: their companion is a struct of its own. */
    internal val genericCompanionClasses: Set<String> by lazy {
        companionClasses.filter { name ->
            resolveSymbols(name).any { it is org.jetbrains.kotlin.psi.KtClass && it.typeParameters.isNotEmpty() }
        }.toSet()
    }

    /**
     * The class whose bodied members are DECLARED in its body and DEFINED after [outOfLineAfter] (an inner class, core's
     * INNER_CLASS_OUTER: its members dereference the outer, which is complete only after it), or null.
     */
    internal var outOfLineOwner: String? = null
    internal var outOfLineAfter: String? = null
    private val deferredDefinitions = mutableMapOf<String, MutableList<String>>()

    /** Keeps [text], a member definition, for emission right after the class named [after]. */
    internal fun deferDefinition(
        after: String,
        text: String,
    ) {
        deferredDefinitions.getOrPut(after) { mutableListOf() }.add(text)
    }

    private fun collectExtensionFunctions(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        // Every extension VISIBLE to this file routes — own declarations, same-package files,
        // imports (KTOX-ISSUES #16). First-wins keeps the more local declaration on a name
        // collision; C++ free functions overload legally, so same-named extensions on different
        // receivers coexist under one emitted name.
        for (func in visibleTopLevelExtensions().filterIsInstance<KtNamedFunction>()) {
            val kotlinName = func.name ?: continue
            val cppName = func.declaredNativeName() ?: kotlinName
            result.putIfAbsent(kotlinName, cppName)
        }
        return result
    }

    private fun collectComputedPropertyNames(): Set<String> {
        val result = mutableSetOf<String>()
        for (decl in emittedDeclarations) {
            if (decl is org.jetbrains.kotlin.psi.KtClass) {
                for (member in decl.body?.declarations ?: continue) {
                    if (member is org.jetbrains.kotlin.psi.KtProperty) {
                        val hasGetter = member.getter?.bodyExpression != null
                        val isLazy =
                            member.delegate?.expression?.let {
                                (it as? org.jetbrains.kotlin.psi.KtCallExpression)
                                    ?.calleeExpression
                                    ?.text == "lazy"
                            } == true
                        if (hasGetter || isLazy) member.name?.let { result.add(it) }
                    }
                }
            }
        }
        return result
    }

    private fun collectSettablePropertyNames(): Set<String> {
        val result = mutableSetOf<String>()
        for (decl in emittedDeclarations) {
            if (decl is org.jetbrains.kotlin.psi.KtClass) {
                for (member in decl.body?.declarations ?: continue) {
                    if (member is org.jetbrains.kotlin.psi.KtProperty &&
                        member.isVar && member.setter?.bodyExpression != null
                    ) {
                        member.name?.let { result.add(it) }
                    }
                }
            }
        }
        return result
    }

    private fun makeExpression(ownerClass: KtClassOrObject?): CppExpressionTranspiler =
        CppExpressionTranspiler(writer, ownerClass, this)

    public override fun createTargetContext(ownerClass: KtClassOrObject?): TranspilerContext =
        CppTranspilerContext(writer, makeExpression(ownerClass), this)

    override val transpilerDefaults: Map<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>> by lazy {
        mapOf(
            KtClassTranspiler::class to CppClassTranspiler,
            KtObjectTranspiler::class to CppObjectTranspiler,
            KtFunctionTranspiler::class to CppFunctionTranspiler,
            KtPropertyTranspiler::class to CppPropertyTranspiler,
            KtExpressionTranspiler::class to makeExpression(null),
            KtBinaryExpressionTranspiler::class to CppBinaryExpressionTranspiler(),
            KtWhenTranspiler::class to CppWhenTranspiler,
        )
    }

    /**
     * Override to handle `typealias` declarations (not in the core dispatch table).
     * All other elements are forwarded to the core [transpileElement].
     */
    override fun transpileElement(element: KtElement) {
        if (element is KtTypeAlias) {
            transpileTypeAlias(element)
            return
        }
        super.transpileElement(element)
    }

    /**
     * Emits a `typealias` as a C++ `using` declaration.
     *
     * Example: `typealias StringList = List<String>` → `using StringList = ktox::List<std::string>;`
     */
    private fun transpileTypeAlias(alias: KtTypeAlias) {
        val name = alias.name ?: return
        val typeRef = alias.getTypeReference()?.text ?: return
        val cppType = mapType(typeRef)
        val typeParams = alias.typeParameters
        if (typeParams.isNotEmpty()) {
            writer.line("template <${typeParams.joinToString(", ") { "typename ${it.name ?: "T"}" }}>")
        }
        writer.line("using $name = $cppType;")
        writer.line()
    }

    override val emissionLanguage: String get() = "cpp"

    override val emissionDialect: String get() = "c++20"

    override fun emitFile(): TranspileResult {
        transpileFile()
        val content = writer.toString()
        val sparse = writer.sparseMapping
        val totalLines = writer.lineCount
        val sparseMap = sparse.toMap()
        val dense = mutableListOf<Pair<Int, Int>>()
        var last = 0
        for (i in 1..totalLines) {
            val mapped = sparseMap[i] ?: last
            dense.add(i to mapped)
            if (sparseMap[i] != null) last = mapped
        }
        return TranspileResult(content, dense)
    }

    private fun transpileFile() {
        val pkg = file.packageFqName.asString()

        writer.line("#pragma once")
        writer.line()
        writer.line("#include \"ktox-lib.hpp\"")
        writer.line()

        val importNamespaces = emitIncludes()

        if (pkg.isNotEmpty()) {
            writer.line("// package: $pkg")
            writer.line()
            for (ns in pkg.split(".")) {
                writer.line("namespace ${cppNamespaceSegment(ns)} {")
                writer.indent()
            }
            writer.line()
            // Emit using-namespace directives for imported packages and the ktox runtime.
            val ownCppPkg = cppNamespace(pkg)
            val usings = (importNamespaces + setOf("ktox")).filter { it != ownCppPkg }.sorted()
            for (using in usings) {
                writer.line("using namespace $using;")
            }
            if (usings.isNotEmpty()) writer.line()
        }

        // An enum whose entries are CONSTRUCTED (core's ENUM_CONSTRUCTION) is filled by the functions its constructors
        // became, which core declares ahead of the enum and which write its slots and read its entries: the enum is
        // defined before anything (its enumerators depend on nothing), and its name, ordinal, slots and construction
        // declared, defined where the enum stands.
        for (enum in file.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtClass> { it.isEnum() }) {
            val construction = enum.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_CONSTRUCTION) ?: continue
            val enumName = enum.name ?: continue
            val enumerators = enum.body?.enumEntries.orEmpty().mapNotNull { it.declaredNativeName() ?: it.name }
            writer.line("enum class $enumName { ${enumerators.joinToString(", ")} };")
            enumsDefinedAhead += enumName
            writer.line("inline std::string ${enumName}_name($enumName value);")
            writer.line("inline int32_t ${enumName}_ordinal($enumName value);")
            writer.line("inline void ${enumName}___ktox_construct();")
            for (stored in construction.stored) {
                val type = construction.storedTypes[stored]?.let { mapType(it) } ?: continue
                writer.line("inline $type& ${enumName}_$stored($enumName value);")
            }
            // And the functions the entries' constructors became, which the construction calls: the construction is
            // defined with the enum, and they stand after it (a function reading the enum is placed after it).
            for (initializer in construction.entries.map { it.initializer }.distinct()) {
                if (isPrototyped(initializer)) continue
                prototypeMode = true
                try {
                    transpileElement(initializer)
                } finally {
                    prototypeMode = false
                }
            }
            writer.line()
        }

        for ((index, declaration) in emittedDeclarations.withIndex()) {
            emitPrototypesFor(declaration, index)
            // An inner class (core's INNER_CLASS_OUTER) precedes the outer that types its `__ktox_outer`: the outer is
            // declared ahead of it, and the members that dereference the outer are defined after the outer.
            // Every class up the chain of inner classes: an inner class of an inner class names its outer's outer too
            // (`fun outerOf(): Outer = this@Outer`), and its member was declared before that class was.
            (declaration as? org.jetbrains.kotlin.psi.KtClass)?.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INNER_CLASS_OUTER)?.let { first ->
                val classes = emittedDeclarations.filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                val chain =
                    generateSequence(first) { name ->
                        classes.firstOrNull { it.name == name }?.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INNER_CLASS_OUTER)
                    }
                for (outer in chain) forwardDeclare(outer, classes.firstOrNull { it.name == outer })
            }
            transpileElement(declaration)
            (declaration as? KtClassOrObject)?.name?.let { name -> deferredDefinitions.remove(name)?.forEach { writer.raw(it) } }
        }

        // Each enum's string form (declared beside the enum): the toString it declares, which core moved out of it and
        // which stands after it, else its entry's name. An entry printed by its name where the enum says otherwise.
        for (enum in emittedDeclarations.filterIsInstance<org.jetbrains.kotlin.psi.KtClass>().filter { it.isEnum() }) {
            val enumName = enum.name ?: continue
            val own =
                file.declarations.filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>().firstOrNull {
                    it.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_MEMBER_OWNER) === enum && it.valueParameters.isEmpty() &&
                        (it.name == "toString" || it.name == "${enumName}_toString")
                }
            val answer = own?.let { "${it.declaredExtensionFreeName() ?: "${enumName}_toString"}(value)" } ?: "${enumName}_name(value)"
            writer.line("inline std::string ktox_enum_string($enumName value) { return $answer; }")
            writer.line()
        }

        // Each enum's FACE for the interfaces it implements (core's ENUM_INTERFACES), after everything it forwards to.
        for (enum in emittedDeclarations.filterIsInstance<org.jetbrains.kotlin.psi.KtClass>().filter { it.isEnum() }) {
            val enumName = enum.name ?: continue
            CppEnumFaceTranspiler.definitions(enum, enumName, writer, this)
        }

        if (pkg.isNotEmpty()) {
            for (ns in pkg.split(".").reversed()) {
                writer.dedent()
                writer.line("} // namespace $ns")
            }
        }
    }

    /**
     * [declarations] in emission order, with NESTED classifiers hoisted to the top level, each before its owner.
     *
     * Nested scoping is ERASED at emission: core rewrites `Outer.Nested` to `Nested` for every target
     * ([com.isycat.ktox.core.KtoxLoweringPass] flattens the qualifier), because a nested class emits as a flat
     * global. C++ emitted the owner and nothing else, so the class simply was not there — `Outer.Nested(3)` named an
     * undeclared type. Hoisted first, because a C++ translation unit is read in order and the owner may be typed by
     * one of them.
     *
     * Exactly what core flattens is what is hoisted: a companion inlines into its owner, and an enum ENTRY is a
     * KtClassOrObject in PSI but belongs to its enum.
     */
    private fun hoistingNestedClassifiers(declarations: List<org.jetbrains.kotlin.psi.KtDeclaration>):
        List<org.jetbrains.kotlin.psi.KtDeclaration> =
        declarations.flatMap { declaration ->
            if (declaration !is KtClassOrObject) {
                listOf(declaration)
            } else {
                val nested = declaration.declarations.filter { it.isHoistedClassifier() }
                // A nested class that EXTENDS its owner (a sealed class's subclasses) needs the owner complete first,
                // so it follows the owner; anything else precedes it, since the owner may be typed by it.
                val (subclasses, others) = nested.partition { (it as KtClassOrObject).extendsClass(declaration.name) }
                hoistingNestedClassifiers(others) + declaration + hoistingNestedClassifiers(subclasses)
            }
        }

    private fun KtClassOrObject.extendsClass(name: String?): Boolean =
        name != null &&
            superTypeListEntries.any { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() == name }

    private fun org.jetbrains.kotlin.psi.KtDeclaration.isHoistedClassifier(): Boolean =
        this is KtClassOrObject &&
            this !is org.jetbrains.kotlin.psi.KtEnumEntry &&
            (this as? org.jetbrains.kotlin.psi.KtObjectDeclaration)?.isCompanion() != true

    /**
     * Emits `#include` directives for each imported symbol and collects the corresponding
     * C++ namespace names.  Returns the set of C++ namespace strings to add as
     * `using namespace` directives.
     */
    private fun emitIncludes(): Set<String> {
        val included = mutableSetOf<String>()
        val namespaces = mutableSetOf<String>()
        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            // Symbol-index entries are library sources that have real output files.
            // They must always emit an include, even if their FQN falls inside a
            // skip-package prefix (e.g. a ktox lib in com.isycat.ktox.*).
            val indexedPath = symbolIndex[fqn]
            if (indexedPath == null && skipIncludePackages.any { fqn.startsWith(it) }) continue
            // A type the HOST declares has no header of ours to include (core answers from the classpath).
            if (indexedPath == null && com.isycat.ktox.core.isHostDeclaredType(fqn)) continue
            val rawPath =
                indexedPath ?: run {
                    val p = fqn.replace('.', '/')
                    if (rootNamespace.isNotEmpty()) {
                        val prefix = rootNamespace.replace('.', '/') + "/"
                        if (p.startsWith(prefix)) p.removePrefix(prefix) else p
                    } else {
                        p
                    }
                }
            val headerPath = if (rawPath.contains('.')) rawPath else "$rawPath.hpp"
            if (included.add(headerPath)) {
                writer.line("#include \"$headerPath\"")
            }
            // Collect the package portion of the FQN as a C++ namespace string.
            val importPkg = fqn.substringBeforeLast('.', "")
            if (importPkg.isNotEmpty()) {
                val adjustedPkg =
                    if (rootNamespace.isNotEmpty() && importPkg.startsWith(rootNamespace)) {
                        cppNamespace(importPkg.removePrefix("$rootNamespace."))
                    } else {
                        cppNamespace(importPkg)
                    }
                if (adjustedPkg.isNotEmpty()) namespaces.add(adjustedPkg)
            }
        }
        if (included.isNotEmpty()) writer.line()
        return namespaces
    }

    fun mapType(kotlinType: String): String = mapType(kotlinType, wrapPointer = true)

    /** Whether [name] is a program interface with type parameters emitted as a class (it has a STAR base). */
    private fun isGenericClassInterface(name: String): Boolean =
        typeModel.kindOf(name) == CppClassKind.POINTER &&
            resolveSymbols(name).any { it is org.jetbrains.kotlin.psi.KtClass && it.isInterface() && it.typeParameters.isNotEmpty() }

    /**
     * The C++ type a check or a cast on a boxed value names for [kotlinType] (`ktox::isA<T>`, `ktox::anyAs<T>`): a
     * star-projected Collection or Iterable is the runtime's StarCollection, which a list and a set both are - spelled
     * as the List<*> it is held as, the check refused every set; every other type its [mapType] spelling.
     */
    fun checkTargetType(kotlinType: String): String {
        val t = kotlinType.trim().trimEnd('?').removePrefix("kotlin.collections.")
        val base = t.substringBefore('<').trim()
        val stars = t.substringAfter('<', "").removeSuffix(">").split(',').map { it.trim() }
        if (base in STAR_COLLECTION_TYPES && stars.isNotEmpty() && stars.all { it == "*" } && typeModel.kindOf(base) == null) {
            return "ktox::StarCollection"
        }
        // `is Number`: whether the box holds a number of any kind. A Number is itself the box, which every value is.
        if (base == "Number" && typeModel.kindOf(base) == null) return "ktox::NumberCheck"
        return mapType(kotlinType, wrapPointer = false)
    }

    /**
     * Maps a Kotlin type reference to its C++ spelling. POINTER-classified user classes wrap to
     * `std::shared_ptr<T>` at EVERY nesting level (`List<Dog>` → `ktox::List<std::shared_ptr<Dog>>`;
     * `Dog?` → `std::optional<std::shared_ptr<Dog>>`, so all existing nullable machinery keeps
     * working unchanged). [wrapPointer] = false skips the wrap at the TOP level only — base-class
     * lists, catch clauses and cast targets take the pointee type.
     */
    fun mapType(
        kotlinType: String,
        wrapPointer: Boolean,
    ): String {
        val t = kotlinType.trim()
        // A star projection (`List<*>`) is `out Any?`: the runtime's box, nullable. A variance marker names the type
        // after it.
        if (t == "*") return "std::optional<ktox::Any>"
        if (t.startsWith("out ") || t.startsWith("in ")) return mapType(t.substringAfter(' ').trim(), wrapPointer)
        // `Nothing?`, the type of a `null` alone (`val n: Nothing? = null`, `listOf(null)`, `mapOf(1 to null)`): an
        // optional of the runtime's Null, which converts to any optional. `Nothing` itself stays void, a function
        // that never returns; std::optional<void> is no type at all.
        if (t == "Nothing?") return "std::optional<ktox::Null>"
        // Function type: (A, B) -> C → std::function<C(A, B)>. Before the nullable form: in `(T) -> R?` the `?` is the
        // RESULT's, and the function itself is no optional (a nullable function type is parenthesized, `((T) -> R)?`).
        // A parameter's name (`(index: Int, T) -> R`) is documentation, and no part of the C++ type.
        functionTypeParts(t)?.let { (paramsStr, returnStr) ->
            val params =
                if (paramsStr.isBlank()) {
                    ""
                } else {
                    splitTypeArgs(paramsStr).joinToString(", ") { mapType(functionTypeParameter(it)) }
                }
            val returnType = if (returnStr == "Unit") "void" else mapType(returnStr)
            return "std::function<$returnType($params)>"
        }
        // Nullable: T? → std::optional<T> (the wrapped pointee for a POINTER T).
        if (t.endsWith("?")) {
            return "std::optional<${mapType(t.dropLast(1), wrapPointer)}>"
        }
        withoutRedundantParens(t)?.let { return mapType(it, wrapPointer) }
        // A standard library type written with its package (`kotlin.random.Random`, as the Kotlin-written runtime spells
        // a type it cannot import): the type its simple name is.
        if (t.startsWith("kotlin.") && !t.contains('<') && t.substringAfterLast('.') in KOTLIN_TYPE_TO_CPP) {
            return mapType(t.substringAfterLast('.'), wrapPointer)
        }
        // The same with type arguments (`kotlin.collections.List<Int>`): the simple name with the arguments as written.
        if (t.startsWith("kotlin.") && t.contains('<')) {
            val simple = t.substringBefore('<').substringAfterLast('.').trim()
            if (simple in KOTLIN_COLLECTION_TO_CPP || simple in KOTLIN_TYPE_TO_CPP || simple in RUNTIME_GENERIC_TYPES) {
                return mapType(simple + t.substring(t.indexOf('<')), wrapPointer)
            }
        }
        // A JDK collection written with its package (`java.util.TreeMap<String, Int>`, as the frontend spells the type
        // of a `TreeMap()`): the type its simple name is.
        if (t.startsWith("java.util.") && t.substringBefore('<').substringAfterLast('.').trim() in KOTLIN_COLLECTION_TO_CPP) {
            return mapType(t.removePrefix("java.util."), wrapPointer)
        }
        flattenedNestedTypeName(t)?.let { return mapType(it, wrapPointer) }
        // A value class is its underlying value: the type it erases to, in every position.
        typeModel.valueClassUnderlying(t)?.let { return mapType(it, wrapPointer) }
        // Generic type: Name<...>
        val angleBracket = t.indexOf('<')
        if (angleBracket > 0 && t.endsWith('>')) {
            val baseName = t.substring(0, angleBracket).trim()
            val typeArgsStr = t.substring(angleBracket + 1, t.length - 1)
            val rawArgs = splitTypeArgs(typeArgsStr)
            if (FUNCTION_INTERFACE.matches(baseName) && rawArgs.isNotEmpty()) {
                val returnType = rawArgs.last().trim().let { if (it == "Unit") "void" else mapType(it) }
                return "std::function<$returnType(${rawArgs.dropLast(1).joinToString(", ") { mapType(it) }})>"
            }
            // A generic interface with every argument a star is its STAR base (CppClassTranspiler): `Repo<*>`.
            if (rawArgs.all { it.trim() == "*" } && isGenericClassInterface(baseName)) {
                return if (wrapPointer) "std::shared_ptr<${baseName}_Star>" else "${baseName}_Star"
            }
            // `Comparable<X>` names the values that compare as an X - an X itself (a number, a String, a program's class
            // with a compareTo), which is what every such value is; a function taking one takes the X. A star keeps
            // the erased box (ERASED_RUNTIME_TYPES), which holds values of several kinds.
            if (baseName == "Comparable" && rawArgs.size == 1 && rawArgs[0].trim() != "*" && typeModel.kindOf(baseName) == null) {
                return mapType(rawArgs[0], wrapPointer)
            }
            ERASED_RUNTIME_TYPES[baseName]?.takeIf { typeModel.kindOf(baseName) == null }?.let { return it }
            val typeArgs = rawArgs.joinToString(", ") { mapTypeArgument(it) }
            KOTLIN_COLLECTION_TO_CPP[baseName]?.let { return "$it<$typeArgs>" }
            // kotlin.properties' delegate interfaces and kotlin.reflect's KProperty: the runtime's.
            RUNTIME_GENERIC_TYPES[baseName]?.takeIf { typeModel.kindOf(baseName) == null }?.let { return "$it<$typeArgs>" }
            // Kotlin's Result<T>, unless the program declares its own Result.
            if (baseName == "Result" && typeModel.kindOf(baseName) == null) return "ktox::Result<$typeArgs>"
            val generic = "$baseName<$typeArgs>"
            return if (wrapPointer && typeModel.isPointer(baseName)) "std::shared_ptr<$generic>" else generic
        }
        // A program's own class of a runtime type's name (its own `Result`) keeps its name.
        KOTLIN_TYPE_TO_CPP[t]?.takeUnless { typeModel.kindOf(t) != null }?.let { return it }
        if (typeModel.isPointer(t)) {
            return if (wrapPointer) "std::shared_ptr<$t>" else t
        }
        // A REFERENCE object (one implementing a reference interface or extending a reference class): its one instance
        // is a shared_ptr, and so is its type (`listOf(UnitSquare)` held values of the struct).
        if (t in pointerObjectNames) {
            return if (wrapPointer) "std::shared_ptr<$t>" else t
        }
        // A plain unmapped name: try to resolve its native name.
        if (!t.contains("::")) {
            val exprTranspiler = makeExpression(null)
            exprTranspiler.resolveNativeName(t)?.let { return it }
            // Fallback: look up class-level @NativeName from the classpath for imported types.
            // This is the language-agnostic core lookup; the utility lives in ktox-core.
            resolveImportedClassNativeName(t, file)?.let { return it }
        }
        return t
    }

    /**
     * The prefix an extension PROPERTY on a receiver the standard library owns takes in its free face here
     * (`String_initials`): the receiver type's simple name. Core names the prefix for a program's classes
     * (DECLARED_RECEIVER_PREFIX); a primitive receiver's is each language's own.
     */
    fun stdlibExtensionPrefix(property: org.jetbrains.kotlin.psi.KtCallableDeclaration): String =
        property.receiverTypeReference
            ?.text
            ?.substringBefore('<')
            ?.trimEnd('?')
            ?.trim()
            ?.substringAfterLast('.')
            ?.replace(Regex("[^A-Za-z0-9_]"), "_")
            ?: "Any"

    /**
     * Whether [param]'s default can stand in the C++ signature: a self-contained expression. One that reads ANOTHER
     * parameter (`b: Int = a * 2`) cannot - a C++ default argument sees no parameter - so the call sites materialize
     * it (CppExpressionTranspiler.callWithDefaults).
     */
    fun defaultIsEmittable(
        param: org.jetbrains.kotlin.psi.KtParameter,
        params: List<org.jetbrains.kotlin.psi.KtParameter>,
    ): Boolean {
        val default = param.defaultValue ?: return false
        // A default the callee evaluates ([KtoxLoweringPass.DEFAULT_IN_CALLEE]) rides in the signature as `{}`: not given.
        if (param.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_IN_CALLEE) == true) return true
        // Only a default C++ spells as Kotlin does rides in the signature; every other is rendered where a call omits it
        // (buildArgList), through the expression transpiler. The raw Kotlin text went into the signature before:
        // `f: (Int) -> Int = { it + 1 }` and `xs: List<Int> = listOf(1, 2)` did not compile.
        if (!isSignatureLiteral(default)) return false
        val names = params.mapNotNull { it.name }.toSet()
        val reads =
            default
                .collectDescendantsOfType<org.jetbrains.kotlin.psi.KtNameReferenceExpression>()
                .any { ref ->
                    ref.getReferencedName() in names &&
                        (ref.parent as? org.jetbrains.kotlin.psi.KtQualifiedExpression)?.selectorExpression !== ref
                }
        return !reads
    }

    /** Whether [default] is spelled the same in C++ as in Kotlin: a plain number, Boolean, Char or String literal. */
    private fun isSignatureLiteral(default: org.jetbrains.kotlin.psi.KtExpression): Boolean =
        when (default) {
            is org.jetbrains.kotlin.psi.KtConstantExpression ->
                default.node.elementType != org.jetbrains.kotlin.KtNodeTypes.NULL && '_' !in default.text
            is org.jetbrains.kotlin.psi.KtPrefixExpression ->
                default.operationToken == org.jetbrains.kotlin.lexer.KtTokens.MINUS &&
                    default.baseExpression is org.jetbrains.kotlin.psi.KtConstantExpression && '_' !in default.text
            is org.jetbrains.kotlin.psi.KtStringTemplateExpression ->
                !default.text.startsWith("\"\"\"") &&
                    default.entries.all {
                        it is org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry ||
                            (it is org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry && it.text != "\\$")
                    }
            else -> false
        }

    /** The index from which every parameter of [params] carries a C++ default: the start of the trailing run of emittable ones. */
    fun firstSignatureDefault(params: List<org.jetbrains.kotlin.psi.KtParameter>): Int =
        params.indexOfLast { !defaultIsEmittable(it, params) } + 1

    fun buildParamList(
        func: KtNamedFunction,
        withDefaults: Boolean = true,
    ): String {
        val params = func.valueParameters
        // C++ takes defaults only on a TRAILING run of parameters. A Kotlin default before a parameter
        // without one (`extra: String = "none", block: () -> Int`) was a signature MSVC rejects; every
        // call site already fills a slot like that from its default (buildArgList), so it carries none.
        val firstTrailingDefault = firstSignatureDefault(params)
        return params.withIndex().joinToString(", ") { (index, param) ->
            val name = param.name ?: "_"
            val type = parameterType(param)
            // A default the callee evaluates ([KtoxLoweringPass.DEFAULT_IN_CALLEE]): the parameter is a ktox::Defaulted, given
            // or not, and the function's first statement names the value (CppFunctionTranspiler).
            if (param.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_IN_CALLEE) == true) {
                val notGiven = if (withDefaults && index >= firstTrailingDefault) " = {}" else ""
                return@joinToString "ktox::Defaulted<$type> ${calleeDefaultParameterName(name)}$notGiven"
            }
            // Known limitation (docs/known-limitations.md): raw Kotlin default text — a non-C++-literal
            // default, or one that references another parameter (`b: Int = a * 2`), is ill-formed C++.
            // An out-of-line DEFINITION carries none: the declaration in the class already did.
            val default = param.defaultValue?.takeIf { withDefaults && index >= firstTrailingDefault }?.text?.let { " = $it" } ?: ""
            "$type $name$default"
        }
    }

    /** The C++ name of a parameter whose default the callee evaluates: the Kotlin name is the value's, named after it. */
    fun calleeDefaultParameterName(name: String): String = "__ktox_given_$name"

    /**
     * The function's first statements: each parameter whose default the callee evaluates
     * ([KtoxLoweringPass.DEFAULT_IN_CALLEE]) named as Kotlin names it - what the call gave, else the default, evaluated
     * here, in order, where the parameters before it and the receiver are in scope.
     */
    fun writeCalleeDefaults(
        func: KtNamedFunction,
        writer: CppWriter,
        expr: CppExpressionTranspiler,
        context: com.isycat.ktox.core.TranspilerContext,
    ) {
        for (param in func.valueParameters) {
            if (param.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_IN_CALLEE) != true) continue
            val name = param.name ?: continue
            val type = mapType(param.typeReference?.text ?: continue)
            val default = expr.asExpression(param.defaultValue ?: continue, context)
            writer.line("$type $name = ${calleeDefaultParameterName(name)}.orElse([&]() -> $type { return $default; });")
        }
    }

    /**
     * A type ARGUMENT's C++ spelling: [mapType]'s, except that Unit and Nothing are VALUES there (`List<Unit>`, a
     * `keep<Unit>(...)`), the runtime's Unit and Never - `void` names no element and instantiates no template.
     */
    fun mapTypeArgument(kotlinType: String): String =
        when (kotlinType.trim()) {
            "Unit" -> "ktox::Unit"
            "Nothing" -> "ktox::Never"
            else -> mapType(kotlinType)
        }

    /**
     * The C++ type a parameter is declared with: its type, or for a `vararg` a ktox::List of it - not a
     * std::initializer_list: a braced list of elements initializes either, but only a List can be built from a
     * `*spread` at run time (ktox::spreadArgs). A constructor's vararg property is held the same way.
     */
    fun parameterType(param: org.jetbrains.kotlin.psi.KtParameter): String {
        val rawType = param.typeReference?.text ?: "auto"
        return if (param.isVarArg) "ktox::List<${mapType(rawType)}>" else mapType(rawType)
    }

    /**
     * Build a parameter list for an extension function, prepending `ReceiverType self`
     * as the first parameter.
     */
    fun buildExtensionParamList(
        func: KtNamedFunction,
        withDefaults: Boolean = true,
    ): String {
        val receiverType = func.receiverTypeReference?.text?.let { mapType(it) } ?: "auto"
        val params = buildParamList(func, withDefaults)
        return if (params.isEmpty()) "$receiverType self" else "$receiverType self, $params"
    }

    fun buildReturnType(func: KtNamedFunction): String {
        val typeRef = func.typeReference?.text ?: return "auto"
        return mapType(typeRef)
    }

    /**
     * [func]'s return type SPELLED, where `auto` cannot stand: a virtual member (C++ deduces no virtual's type) and a
     * function declared ahead of its definition. The declared type; else the one the frontend inferred (core's
     * INFERRED_RETURN_TYPE); else, for a block body or none, Kotlin's Unit - `void`. `auto` only where nothing answers.
     */
    fun resolvedReturnType(func: KtNamedFunction): String {
        val built = buildReturnType(func)
        if (built != "auto") return built
        func.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INFERRED_RETURN_TYPE)?.let { return mapType(it) }
        return if (func.hasBlockBody()) "void" else "auto"
    }

    /** While true, a top-level function is written as its PROTOTYPE only ([emitPrototypesFor]). */
    var prototypeMode: Boolean = false

    /** The enums already defined at the top of the file's namespace (an enum whose entries are constructed). */
    internal val enumsDefinedAhead: MutableSet<String> = mutableSetOf()

    private val prototypedFunctions: MutableSet<KtNamedFunction> =
        java.util.Collections.newSetFromMap(java.util.IdentityHashMap())

    /** Whether [function] was declared ahead of its definition, which then carries no default arguments. */
    fun isPrototyped(function: KtNamedFunction): Boolean = function in prototypedFunctions

    fun markPrototyped(function: KtNamedFunction) {
        prototypedFunctions += function
    }

    /** The top-level functions a prototype can be written for, with their positions in [emittedDeclarations]. */
    private val prototypeCandidates: List<Pair<Int, KtNamedFunction>> by lazy {
        emittedDeclarations.withIndex().mapNotNull { (index, declaration) ->
            (declaration as? KtNamedFunction)
                ?.takeIf {
                    it.name != "main" && it.getUserData(com.isycat.ktox.core.KtoxLoweringPass.SYNTHESIZED_DECLARATION) != true
                }?.let { index to it }
        }
    }

    /** The top-level extension PROPERTIES a prototype can be written for: a getter body is a free function taking the receiver. */
    private val prototypePropertyCandidates: List<Pair<Int, org.jetbrains.kotlin.psi.KtProperty>> by lazy {
        emittedDeclarations.withIndex().mapNotNull { (index, declaration) ->
            (declaration as? org.jetbrains.kotlin.psi.KtProperty)
                ?.takeIf { it.receiverTypeReference != null && it.getter?.bodyExpression != null }
                ?.let { index to it }
        }
    }

    private val prototypedProperties: MutableSet<org.jetbrains.kotlin.psi.KtProperty> =
        java.util.Collections.newSetFromMap(java.util.IdentityHashMap())

    /** Whether [property]'s getter was declared ahead of its definition, which then spells the same signature. */
    fun isPrototyped(property: org.jetbrains.kotlin.psi.KtProperty): Boolean = property in prototypedProperties

    /** The simple names of the types [declaration]'s signature is written with. */
    private fun classifiersNamedBy(declaration: org.jetbrains.kotlin.psi.KtCallableDeclaration): Set<String> =
        (
            listOfNotNull(declaration.receiverTypeReference, declaration.typeReference) +
                declaration.valueParameters.mapNotNull { it.typeReference }
        ).flatMap { type ->
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .collectElementsOfType(type, org.jetbrains.kotlin.psi.KtUserType::class.java)
                .mapNotNull { it.referencedName }
        }.toSet()

    /**
     * Whether [declaration]'s signature names a classifier this file defines LATER than position [index], and not ahead
     * of everything (a constructed enum): a prototype written here would name an undeclared type. The declaration is
     * declared at a later point that reaches it, or stands where it is.
     */
    private fun signatureNamesALaterClassifier(
        declaration: org.jetbrains.kotlin.psi.KtCallableDeclaration,
        index: Int,
    ): Boolean {
        val named = classifiersNamedBy(declaration)
        if (named.isEmpty()) return false
        return emittedDeclarations.withIndex().any { (at, later) ->
            at > index && later is KtClassOrObject && later.name in named && later.name !in enumsDefinedAhead
        }
    }

    /** The classes named ahead of their definition ([forwardDeclare]). */
    private val forwardDeclared = mutableSetOf<String>()

    /** Declares the class [name] - [cls], where this file has it - ahead of its definition, once. */
    private fun forwardDeclare(
        name: String,
        cls: org.jetbrains.kotlin.psi.KtClass?,
    ) {
        if (!forwardDeclared.add(name)) return
        buildTemplateParams(cls?.typeParameters.orEmpty())?.let { writer.line(it) }
        writer.line("class $name;")
        writer.line()
    }

    /**
     * A prototype written ahead of the class [declaration] whose own member calls it (`fun Outer.shout()`, called from
     * inside `Outer`) names that class before it is defined: it is declared first.
     */
    private fun declareOwnerNamedBy(
        prototyped: org.jetbrains.kotlin.psi.KtCallableDeclaration,
        declaration: org.jetbrains.kotlin.psi.KtDeclaration,
    ) {
        val cls = (declaration as? org.jetbrains.kotlin.psi.KtClass)?.takeUnless { it.isEnum() } ?: return
        val name = cls.name ?: return
        if (name in classifiersNamedBy(prototyped)) forwardDeclare(name, cls)
    }

    /**
     * Kotlin resolves a top-level function from anywhere in its file; a C++ translation unit is read in order, and a
     * function is callable only once declared. Every top-level function [declaration] (at [index]) names that is
     * DEFINED later - `isEven` calling `isOdd`, a class's member calling a helper below it, an extension declared under
     * the code that calls it - is declared here first. So is an extension property's getter, a free function too.
     */
    private fun emitPrototypesFor(
        declaration: org.jetbrains.kotlin.psi.KtDeclaration,
        index: Int,
    ) {
        val later = prototypeCandidates.filter { (at, function) -> at > index && !isPrototyped(function) }
        val laterProperties = prototypePropertyCandidates.filter { (at, property) -> at > index && !isPrototyped(property) }
        if (later.isEmpty() && laterProperties.isEmpty()) return
        val referenced =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .collectElementsOfType(declaration, org.jetbrains.kotlin.psi.KtNameReferenceExpression::class.java)
                .mapTo(HashSet()) { it.getReferencedName() }
        for ((_, property) in laterProperties) {
            if (listOfNotNull(property.name, property.declaredNativeName()).none { it in referenced }) continue
            if (signatureNamesALaterClassifier(property, index)) continue
            val signature = CppPropertyTranspiler.extensionPropertyGetterSignature(property, this) ?: continue
            declareOwnerNamedBy(property, declaration)
            writer.line("$signature;")
            writer.line()
            prototypedProperties += property
        }
        for ((_, function) in later) {
            // A call to an extension on a standard type is written with the free name core stamped on it
            // (`Iterable_collectIndexed`), not the Kotlin one; a file-private function another file's declaration of the
            // same name made core rename (`ktoxFindAnyOf__File_1a2b`), with that name.
            val names =
                listOfNotNull(
                    function.name,
                    function.declaredNativeName(),
                    function.getUserData(com.isycat.ktox.core.KtoxLoweringPass.EXTENSION_FREE_NAME),
                )
            if (names.none { it in referenced }) continue
            if (signatureNamesALaterClassifier(function, index)) continue
            declareOwnerNamedBy(function, declaration)
            prototypeMode = true
            try {
                transpileElement(function)
            } finally {
                prototypeMode = false
            }
        }
    }

    fun buildTemplateParams(typeParams: List<KtTypeParameter>): String? {
        if (typeParams.isEmpty()) return null
        return "template <${typeParams.joinToString(", ") { "typename ${it.name ?: "T"}" }}>"
    }

    inner class CppTranspilerContext(
        override val writer: TranspilerWriter,
        override val expressionTranspiler: CppExpressionTranspiler,
        val fileTranspiler: CppFileTranspiler,
    ) : TranspilerContext {
        override val hasMain: Boolean get() = fileTranspiler.hasMain

        override fun expression(element: KtElement?): String {
            if (element == null) return ""
            val expr = element as? KtExpression ?: return ""
            return expressionTranspiler.asExpression(expr, this)
        }

        override fun transpileDefault(element: KtElement) = fileTranspiler.transpileElement(element)

        override fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T? =
            fileTranspiler.getTranspiler(transpilerClass)

        override fun findClassTranspilerOverride(callee: String): KtClassTranspiler? =
            fileTranspiler.findClassTranspilerOverride(callee)

        override fun findObjectTranspilerOverride(declaration: org.jetbrains.kotlin.psi.KtObjectDeclaration) =
            fileTranspiler.findObjectTranspilerOverride(declaration)

        override fun makeInner(
            writer: TranspilerWriter,
            expressionTranspiler: KtExpressionTranspiler,
        ): TranspilerContext =
            CppTranspilerContext(
                writer,
                expressionTranspiler as? CppExpressionTranspiler ?: this.expressionTranspiler,
                fileTranspiler,
            )
    }

    companion object {
        /**
         * The C++ namespaces the emitted code names unqualified beside a program's own: a package segment spelled like
         * one would capture every `ktox::List` or `std::string` written inside the package's namespace (the runtime
         * library's own package, `com.isycat.ktox.runtime`, did: `ktox::Collection` resolved to `com::isycat::ktox`).
         */
        private val RESERVED_NAMESPACE_SEGMENTS: Set<String> = setOf("ktox", "std")

        /** A package segment as a C++ namespace: itself, or respelled with a trailing underscore where it is reserved. */
        fun cppNamespaceSegment(segment: String): String = if (segment in RESERVED_NAMESPACE_SEGMENTS) segment + "_" else segment

        /** A package as a C++ namespace path (`a::b::c`), each segment through [cppNamespaceSegment]. */
        fun cppNamespace(pkg: String): String = pkg.split(".").filter { it.isNotEmpty() }.joinToString("::") { cppNamespaceSegment(it) }

        val DEFAULT_SKIP_INCLUDE_PACKAGES: Set<String> =
            setOf(
                "kotlin.",
                "kotlinx.",
                "java.",
                "javax.",
                "com.isycat.ktox.annotations",
            )

        /**
         * Kotlin's exception hierarchy → the ktox runtime's own classes (ktox-lib.hpp), which derive along the same
         * chains core keeps in `KotlinMetadata.EXCEPTION_SUPERTYPES`.
         *
         * These used to map onto C++ STANDARD exceptions, several onto the same one: RuntimeException,
         * NullPointerException, ArithmeticException and Error all became `std::runtime_error`. Two Kotlin types that
         * collapse onto one C++ type are ONE catch clause, so `catch (e: NullPointerException)` took a thrown
         * ArithmeticException — output that compiled, ran, and answered the wrong branch. Five types
         * (NoSuchElementException, ClassCastException, ConcurrentModificationException and the two IndexOutOfBounds
         * siblings) mapped to nothing, so naming one in a catch clause emitted an undeclared type.
         *
         * The ONE list of the exception names, which [CppTypeModel.EXCEPTION_BASES] reads: it used to keep its own
         * copy, and that copy is how the five names came to be missing from one list and not the other.
         */
        val KOTLIN_EXCEPTION_TO_CPP: Map<String, String> =
            mapOf(
                "Throwable" to "ktox::Throwable",
                "Exception" to "ktox::Exception",
                "Error" to "ktox::Error",
                "RuntimeException" to "ktox::RuntimeException",
                "IllegalArgumentException" to "ktox::IllegalArgumentException",
                "NumberFormatException" to "ktox::NumberFormatException",
                "IllegalStateException" to "ktox::IllegalStateException",
                "UnsupportedOperationException" to "ktox::UnsupportedOperationException",
                "IndexOutOfBoundsException" to "ktox::IndexOutOfBoundsException",
                "ArrayIndexOutOfBoundsException" to "ktox::ArrayIndexOutOfBoundsException",
                "StringIndexOutOfBoundsException" to "ktox::StringIndexOutOfBoundsException",
                "NullPointerException" to "ktox::NullPointerException",
                "ArithmeticException" to "ktox::ArithmeticException",
                "ClassCastException" to "ktox::ClassCastException",
                "ConcurrentModificationException" to "ktox::ConcurrentModificationException",
                "NoSuchElementException" to "ktox::NoSuchElementException",
                "UninitializedPropertyAccessException" to "ktox::UninitializedPropertyAccessException",
                "NegativeArraySizeException" to "ktox::NegativeArraySizeException",
                "NotImplementedError" to "ktox::NotImplementedError",
                // Kotlin's own throw for an unmatched when-EXPRESSION, which the when emission names directly.
                "NoWhenBranchMatchedException" to "ktox::NoWhenBranchMatchedException",
            )

        // Declared AFTER the exception map it reads: an object's properties initialise in declaration order, so
        // naming the map above this point would compose with one that is still null.
        /** Kotlin's generic types the C++ runtime defines under its own name. */
        val RUNTIME_GENERIC_TYPES: Map<String, String> =
            mapOf(
                "ReadWriteProperty" to "ktox::ReadWriteProperty",
                "ReadOnlyProperty" to "ktox::ReadOnlyProperty",
                "KProperty" to "ktox::KProperty",
            )

        val KOTLIN_TYPE_TO_CPP: Map<String, String> =
            run {
                val scalars =
                    mapOf(
                        "Int" to "int32_t",
                        "Long" to "int64_t",
                        "Short" to "int16_t",
                        "Byte" to "int8_t",
                        "UInt" to "uint32_t",
                        "ULong" to "uint64_t",
                        "UShort" to "uint16_t",
                        "UByte" to "uint8_t",
                        "Float" to "float",
                        "Double" to "double",
                        "Boolean" to "bool",
                        "Char" to "char",
                        "String" to "std::string",
                        // A CharSequence a program names is the String it holds here, as in every target.
                        "CharSequence" to "std::string",
                        "StringBuilder" to "ktox::StringBuilder",
                        // kotlin.random's Random, seeded or the default: the runtime's XorWow Random.
                        "Random" to "ktox::Random",
                        "Regex" to "ktox::Regex",
                        "MatchResult" to "ktox::MatchResult",
                        "MatchGroup" to "ktox::MatchGroup",
                        "Result" to "ktox::Result",
                        "Unit" to "void",
                        "Any" to "ktox::Any",
                        // java.io.Serializable, the common supertype Kotlin infers on the JVM for Strings, numbers and
                        // exceptions together (`listOf(e, "text", null)` is a List<Serializable?>): the runtime's Any,
                        // which holds each as itself. It named no C++ type.
                        "Serializable" to "ktox::Any",
                        "Nothing" to "void",
                        // A Number is still the number it was - an Int prints "7", a Long converts as a Long - so it is
                        // held in the runtime's box, which keeps its kind. As a double, `listOf(7, 2.5)` printed "7.0".
                        "Number" to "ktox::Any",
                        // A range or progression is the runtime's Range of its element (`1..9` builds one): named as a
                        // parameter's or a property's type, `IntRange` went out under its Kotlin name, which names no
                        // C++ type.
                        "IntRange" to "ktox::Range<int32_t>",
                        "IntProgression" to "ktox::Range<int32_t>",
                        "LongRange" to "ktox::Range<int64_t>",
                        "LongProgression" to "ktox::Range<int64_t>",
                        "CharRange" to "ktox::Range<char>",
                        "CharProgression" to "ktox::Range<char>",
                    )
                // A primitive array is a ktox::List of its element type, as `Array<T>` is: Kotlin arrays are
                // references, and ktox::List is one. With no entry, `IntArray` went out under its Kotlin name, which
                // names no C++ type, so no function taking or answering one could be built.
                val primitiveArrays =
                    KotlinMetadata.PRIMITIVE_ARRAY_ELEMENT_TYPES.mapValues { (_, element) ->
                        "ktox::List<${scalars.getValue(element)}>"
                    }
                scalars + primitiveArrays + KOTLIN_EXCEPTION_TO_CPP
            }

        /** The read-only collection interfaces a list and a set both are: a check against one is ktox::StarCollection. */
        val STAR_COLLECTION_TYPES: Set<String> = setOf("Collection", "Iterable")

        val KOTLIN_COLLECTION_TO_CPP: Map<String, String> =
            mapOf(
                // A Kotlin list is a reference: ktox::List shares one list between every name that holds it (ktox-lib.hpp).
                "List" to "ktox::List",
                // The read-only Iterable and Collection a list, a set or a range is seen through: the runtime's Collection,
                // a List face (a set's own elements, shared; a range's values) that still knows a set when it holds one,
                // so `==`, hashCode and an Any see the set. As a plain List it compared and hashed a set as a list.
                "Iterable" to "ktox::Collection",
                "Collection" to "ktox::Collection",
                // A MutableCollection is changed THROUGH: the runtime's, which adds to a set as a set and to a list as a list.
                "MutableCollection" to "ktox::MutableCollection",
                // A MutableIterable is changed through too: its iterator removes from what it walks.
                "MutableIterable" to "ktox::MutableCollection",
                // A Sequence a program (or the Kotlin-written runtime) names: the runtime's lazy KtoxSequence.
                "Sequence" to "ktox::KtoxSequence",
                "Iterator" to "ktox::Iterator",
                "MutableIterator" to "ktox::Iterator",
                "MutableList" to "ktox::List",
                "ArrayList" to "ktox::List",
                // Kotlin's ArrayDeque is a MutableList with both ends: a ktox::List, which has them.
                "ArrayDeque" to "ktox::List",
                // Kotlin's Set keeps one of each element, in insertion order: ktox::LinkedSet (ktox-lib.hpp).
                "Set" to "ktox::LinkedSet",
                "MutableSet" to "ktox::LinkedSet",
                "HashSet" to "ktox::LinkedSet",
                "LinkedHashSet" to "ktox::LinkedSet",
                // Kotlin's sortedSetOf and the JDK's TreeSet: a LinkedSet kept in its comparer's order (ktox-lib.hpp's
                // sortedSet factories).
                "SortedSet" to "ktox::LinkedSet",
                "TreeSet" to "ktox::LinkedSet",
                // A Kotlin map is a reference whose entries iterate in insertion order: ktox::LinkedMap (ktox-lib.hpp).
                "Map" to "ktox::LinkedMap",
                "MutableMap" to "ktox::LinkedMap",
                "HashMap" to "ktox::LinkedMap",
                "LinkedHashMap" to "ktox::LinkedMap",
                // Kotlin's sortedMapOf and the JDK's TreeMap: a LinkedMap whose keys stay in its comparer's order
                // (ktox-lib.hpp's sortedMap factories).
                "SortedMap" to "ktox::LinkedMap",
                "TreeMap" to "ktox::LinkedMap",
                "Array" to "ktox::List",
                "Pair" to "std::pair",
                "Triple" to "ktox::Triple",
                // A Comparator held as a value: any three-way function over two of its type, with Kotlin's members.
                "Comparator" to "ktox::ComparatorOf",
                // A map's entry, as a ktox::LinkedMap iterates them: its key and its value, a std::pair.
                "Map.Entry" to "std::pair",
                "MutableMap.MutableEntry" to "std::pair",
            )

        /** Kotlin's generic types the runtime answers with ONE type, whatever the arguments (a class literal's KClass). */
        // A star-projected Comparable - what Kotlin infers for a list of numbers, Strings and a program's Comparable class
        // together - is the runtime's Any, which holds each and compares and prints it as itself: C++ has no interface
        // every comparable value implements. `Comparable<X>` with an X named is the X ([mapType]). An `Enum<*>` / `Enum<E>`
        // is the box too: an entry is a bare enumerator of its own enum, and every read through `Enum` is the function
        // core writes over an `Any?` (its erased reads).
        val ERASED_RUNTIME_TYPES: Map<String, String> =
            mapOf("KClass" to "ktox::KClass", "Comparable" to "ktox::Any", "Enum" to "ktox::Any")

        /**
         * The index of the parenthesis that closes the one at [open], or -1 when nothing does.
         *
         * Reading a type by its FIRST `)` is wrong the moment one nests: `(() -> Boolean)` is a function type in
         * redundant parentheses, and taking the inner `)` for the parameter list's spelt it
         * `std::function<Boolean)(()>`.
         */
        private fun matchingParen(
            t: String,
            open: Int,
        ): Int {
            var depth = 0
            for (i in open until t.length) {
                when (t[i]) {
                    '(' -> depth++
                    ')' -> if (--depth == 0) return i
                }
            }
            return -1
        }

        /** A function type's parameter list and return type, or null when [t] is not one. */
        private fun functionTypeParts(t: String): Pair<String, String>? {
            // A function type with a RECEIVER, `Html.() -> Unit`: the receiver is the function's first parameter.
            val receiverDot = Regex("""^([A-Za-z_][A-Za-z0-9_.]*(?:<[^()]*>)?\??)\.\(""").find(t)
            if (receiverDot != null) {
                val receiver = receiverDot.groupValues[1]
                val inner = functionTypeParts(t.substring(receiverDot.range.last)) ?: return null
                val params = if (inner.first.isBlank()) receiver else "$receiver, ${inner.first}"
                return params to inner.second
            }
            if (!t.startsWith("(")) return null
            val close = matchingParen(t, 0)
            if (close < 0 || close == t.length - 1) return null
            val arrow = t.indexOf("->", close)
            if (arrow < 0) return null
            return t.substring(1, close) to t.substring(arrow + 2).trim()
        }

        /**
         * Kotlin's own name for a function type, which the frontend answers with where the source wrote an arrow:
         * `Function1<Int, Int>` IS `(Int) -> Int`, the last argument being what it returns. Mapped verbatim it named
         * a C++ template nothing declares. A function REFERENCE's type, `KFunction1<Int, Int>`, is one too.
         */
        private val FUNCTION_INTERFACE = Regex("""K?Function\d+""")

        /**
         * A NESTED classifier's name, flat — `Outer.Nested` is `Nested`, as core flattens the same reference in
         * code, and as the class is emitted. Null when [t] does not name one.
         *
         * The owner is told from a package by its case, which is the only thing a type's TEXT carries: a segment
         * before the last that begins with a capital is a class, and `com.isycat.Thing` is left alone.
         */
        private fun flattenedNestedTypeName(t: String): String? {
            if (!t.contains('.') || t.contains('<') || t.contains('(')) return null
            val segments = t.split('.')
            val owner = segments[segments.size - 2]
            return if (owner.firstOrNull()?.isUpperCase() == true) segments.last() else null
        }

        /** A function type's parameter as its TYPE: `index: Int` is an Int, the name only documentation. */
        private fun functionTypeParameter(parameter: String): String = parameter.replaceFirst(FUNCTION_TYPE_PARAMETER_NAME, "")

        private val FUNCTION_TYPE_PARAMETER_NAME = Regex("""^\s*[A-Za-z_][A-Za-z0-9_]*\s*:\s*""")

        /** [t] with the redundant parentheses around a whole type removed — `(() -> Boolean)` is what is inside. */
        private fun withoutRedundantParens(t: String): String? =
            if (t.startsWith("(") && matchingParen(t, 0) == t.length - 1) t.substring(1, t.length - 1).trim() else null

        fun kotlinTypeToCpp(kotlinType: String): String {
            val t = kotlinType.trim()
            // Function type: (A, B) -> C → std::function<C(A, B)>, before the nullable form, as in mapType: the `?` of
            // `(T) -> R?` is the result's, and a parameter's name is no part of the type.
            functionTypeParts(t)?.let { (paramsStr, returnStr) ->
                val params =
                    if (paramsStr.isBlank()) {
                        ""
                    } else {
                        splitTypeArgs(paramsStr).joinToString(", ") { kotlinTypeToCpp(functionTypeParameter(it)) }
                    }
                val returnType = if (returnStr == "Unit") "void" else kotlinTypeToCpp(returnStr)
                return "std::function<$returnType($params)>"
            }
            // Nullable: T? → std::optional<T>
            if (t.endsWith("?")) {
                val inner = kotlinTypeToCpp(t.dropLast(1))
                return "std::optional<$inner>"
            }
            withoutRedundantParens(t)?.let { return kotlinTypeToCpp(it) }
            flattenedNestedTypeName(t)?.let { return kotlinTypeToCpp(it) }
            // Generic type: Name<...>
            val angleBracket = t.indexOf('<')
            if (angleBracket > 0 && t.endsWith('>')) {
                val baseName = t.substring(0, angleBracket).trim()
                val typeArgsStr = t.substring(angleBracket + 1, t.length - 1)
                val rawArgs = splitTypeArgs(typeArgsStr)
                if (FUNCTION_INTERFACE.matches(baseName) && rawArgs.isNotEmpty()) {
                    val returnType = rawArgs.last().trim().let { if (it == "Unit") "void" else kotlinTypeToCpp(it) }
                    val params = rawArgs.dropLast(1).joinToString(", ") { kotlinTypeToCpp(it) }
                    return "std::function<$returnType($params)>"
                }
                val typeArgs = rawArgs.map { kotlinTypeToCpp(it) }
                val cppBase = KOTLIN_COLLECTION_TO_CPP[baseName] ?: baseName
                return "$cppBase<${typeArgs.joinToString(", ")}>"
            }
            return KOTLIN_TYPE_TO_CPP[t] ?: t
        }

        fun splitTypeArgs(args: String): List<String> {
            val result = mutableListOf<String>()
            var depth = 0
            var start = 0
            for (i in args.indices) {
                when (args[i]) {
                    // A function type in the list, `((Int) -> Int, (Int) -> Int) -> R`: its parentheses nest too, or
                    // the comma inside them split it.
                    '<', '(' -> {
                        depth++
                    }

                    // A `->`'s `>` is the arrow, not a closing angle: counted, `(Int) -> Int, (Int) -> Int` never split.
                    '>', ')' -> {
                        if (!(args[i] == '>' && i > 0 && args[i - 1] == '-')) depth--
                    }

                    ',' -> {
                        if (depth == 0) {
                            result.add(args.substring(start, i).trim())
                            start = i + 1
                        }
                    }
                }
            }
            result.add(args.substring(start).trim())
            return result
        }
    }
}
