package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.declaredNativeName
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * The C++ emission kind of a user declaration — WHICH representation its values take.
 *
 * Kotlin objects are references; C++ values are copies. The reference model closes that gap by
 * emitting [POINTER]-kind values as `std::shared_ptr<T>`. Every other kind names a deliberate
 * carve-out whose values stay what they are today:
 */
enum class CppClassKind {
    /**
     * A plain/open/abstract/sealed class or a function-carrying interface: values are
     * `std::shared_ptr<T>` — mutation through a parameter is visible, virtual dispatch never
     * slices, `===` is pointer identity.
     */
    POINTER,

    /**
     * A `data class`: also a `std::shared_ptr<T>` reference (Kotlin data classes ARE references
     * — a `var` field mutated through a parameter is visible), but the emitted class keeps its
     * value-level faces: member `operator==` (which `ktox::eq` dereferences into), `toString`,
     * `copy()` (returning a fresh reference), `componentN`. Unlike [POINTER] roots it does NOT
     * derive `ktox::KtObject` — an inherited data member (enable_shared_from_this's weak_ptr)
     * would break the structured bindings Kotlin destructuring lowers to. One implementing a
     * reference interface derives the data-free `ktox::KtRoot` through it, and overrides its
     * virtuals (equals, hashCode, toString) as a root class does.
     */
    DATA,

    /**
     * A pure-data interface: an aggregate struct whose only construction is the object literal's
     * designated initialiser — but its VALUES are references too (`make_shared` over the braced
     * init), because `interface Opts { var count: Int }` passed to a mutating function is the
     * same mutation-visibility contract as any object. It carries no equals, so `==` is identity
     * (Kotlin's interface equality exactly), and it stays non-polymorphic (no virtual members —
     * aggregate-ness is what makes the designated initialiser legal).
     */
    AGGREGATE,

    /** An `enum class`: a C++ `enum class`, never wrapped. */
    ENUM,

    /** A class-level `@NativeName` type: externally owned, its handles are never wrapped. */
    NATIVE,

    /**
     * A class whose supertype chain reaches a mapped Kotlin exception: C++ throws by value and
     * catches by reference, so exception values keep the value model permanently.
     */
    EXCEPTION,

    /** An `object` singleton: referenced through `Foo::instance()`, never constructed. */
    SINGLETON,
}

/**
 * Classifies every user class visible to a transpilation (all parsed files) by [CppClassKind],
 * keyed by FQN and by simple name. UNKNOWN names answer null: only a POSITIVE classification
 * may change emission — an unresolved type keeps today's value shapes, and any mismatch then
 * fails the C++ compile loudly instead of emitting silently wrong code.
 */
class CppTypeModel(allFiles: List<KtFile>) {
    private val byFqn = HashMap<String, CppClassKind>()

    /** Simple-name index; a name declared with CONFLICTING kinds maps to null (unclassifiable). */
    private val bySimple = HashMap<String, CppClassKind?>()

    /** Simple name → declaration, for supertype-chain walks (exception ancestry). */
    private val declarationsBySimpleName = HashMap<String, KtClassOrObject>()

    /** The simple names a NAMED class or object lists among its supertypes (an object literal is no declaration). */
    private val namedImplementors = HashSet<String>()

    /** A value class's simple name → the Kotlin type it erases to (its single underlying property's). */
    private val valueClassUnderlying = HashMap<String, String>()

    init {
        val all = mutableListOf<Pair<KtClassOrObject, String>>()
        fun collect(
            decls: List<org.jetbrains.kotlin.psi.KtDeclaration>,
            pkg: String,
        ) {
            for (decl in decls) {
                if (decl !is KtClassOrObject) continue
                val name = decl.name ?: continue
                all += decl to (if (pkg.isEmpty()) name else "$pkg.$name")
                declarationsBySimpleName.putIfAbsent(name, decl)
                if (decl is KtClass && (decl.hasModifier(KtTokens.VALUE_KEYWORD) || decl.annotationEntries.any { it.shortName?.asString() == "JvmInline" })) {
                    decl.primaryConstructor?.valueParameters?.singleOrNull { it.hasValOrVar() }?.typeReference?.text?.let {
                        valueClassUnderlying[name] = it
                    }
                }
                decl.body?.let { body: KtClassBody -> collect(body.declarations, pkg) }
            }
        }
        for (file in allFiles) collect(file.declarations, file.packageFqName.asString())
        for ((decl, _) in all) {
            for (entry in decl.superTypeListEntries) {
                entry.typeReference?.typeElement?.text?.substringBefore('<')?.substringAfterLast('.')?.trim()?.let { namedImplementors += it }
            }
        }
        for ((decl, fqn) in all) {
            val kind = classify(decl, mutableSetOf()) ?: continue
            byFqn[fqn] = kind
            for (name in setOfNotNull(decl.name, decl.declaredNativeName())) {
                if (bySimple.containsKey(name) && bySimple[name] != kind) {
                    bySimple[name] = null
                } else {
                    bySimple[name] = kind
                }
            }
        }
    }

    /**
     * The kind of [name] — a simple name, an FQN, optionally `?`-suffixed or carrying type
     * arguments — or null when the name is not a classified user class.
     */
    fun kindOf(name: String?): CppClassKind? {
        if (name == null) return null
        val n = name.trim().removeSuffix("?").substringBefore('<').trim()
        if (n.isEmpty()) return null
        byFqn[n]?.let { return it }
        return bySimple[n.substringAfterLast('.')]
    }

    /** The Kotlin type a value class named [name] erases to, or null for anything else. */
    fun valueClassUnderlying(name: String?): String? =
        name?.trim()?.removeSuffix("?")?.substringBefore('<')?.trim()?.substringAfterLast('.')?.let { valueClassUnderlying[it] }

    /** The kind of a declaration directly (the emitting transpiler holds the PSI). */
    fun kindOf(cls: KtClassOrObject?): CppClassKind? = cls?.let { classify(it, mutableSetOf()) }

    /** True when values of [name] are `std::shared_ptr<T>` references (POINTER and DATA kinds). */
    fun isPointer(name: String?): Boolean = kindOf(name).isReference

    private fun classify(
        decl: KtClassOrObject,
        seen: MutableSet<String>,
    ): CppClassKind? {
        if (decl is KtObjectDeclaration) return CppClassKind.SINGLETON
        val cls = decl as? KtClass ?: return null
        if (cls.isAnnotation()) return null
        // Value classes are transparent wrappers core unwraps — no emitted type. A `fun interface` is an interface:
        // a function value converted to one is an object of it (core's SamConversion, CppClassTranspiler's adapter).
        if (cls.hasModifier(KtTokens.VALUE_KEYWORD)) return null
        if (hasClassLevelNativeName(cls)) return CppClassKind.NATIVE
        if (cls.isEnum()) return CppClassKind.ENUM
        if (cls.isInterface()) {
            val functions = cls.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>()
            // A pure-data interface is an aggregate only while nothing but an object literal makes one: a NAMED class
            // or object implementing it answers its properties through members of its own (an override field, a
            // getter), which an aggregate's fields would shadow - an interface-typed read took the empty field - and
            // a property with an accessor body is a default no field holds.
            val accessorBodies =
                cls.body?.declarations.orEmpty().filterIsInstance<org.jetbrains.kotlin.psi.KtProperty>()
                    .any { it.getter?.bodyExpression != null || it.setter?.bodyExpression != null }
            return if (functions.isEmpty() && !accessorBodies && cls.name !in namedImplementors) {
                CppClassKind.AGGREGATE
            } else {
                CppClassKind.POINTER
            }
        }
        if (isExceptionFamily(cls, seen)) return CppClassKind.EXCEPTION
        if (cls.isData()) return CppClassKind.DATA
        return CppClassKind.POINTER
    }

    private fun hasClassLevelNativeName(cls: KtClass): Boolean =
        cls.annotationEntries.any { it.shortName?.asString() == "NativeName" }

    private fun isExceptionFamily(
        cls: KtClass,
        seen: MutableSet<String>,
    ): Boolean {
        val name = cls.name
        if (name != null && !seen.add(name)) return false
        for (entry in cls.superTypeListEntries) {
            val superName =
                entry.typeReference
                    ?.text
                    ?.substringBefore('(')
                    ?.substringBefore('<')
                    ?.trim() ?: continue
            if (superName in EXCEPTION_BASES) return true
            val superDecl = declarationsBySimpleName[superName] as? KtClass ?: continue
            if (isExceptionFamily(superDecl, seen)) return true
        }
        return false
    }

    companion object {
        /** POINTER, DATA and AGGREGATE values are all `std::shared_ptr<T>` references. */
        val CppClassKind?.isReference: Boolean
            get() =
                this == CppClassKind.POINTER ||
                    this == CppClassKind.DATA ||
                    this == CppClassKind.AGGREGATE

        /**
         * The Kotlin exception names [CppFileTranspiler.KOTLIN_EXCEPTION_TO_CPP] maps, READ from that map rather
         * than copied. The copy this replaces had drifted: five names the mapping knows nothing of
         * (NoSuchElementException, ClassCastException, ConcurrentModificationException and the two IndexOutOfBounds
         * siblings) were missing from both, and a class extending one of them was classified a REFERENCE rather than
         * an exception, silently taking the wrong value model.
         */
        val EXCEPTION_BASES: Set<String>
            get() = CppFileTranspiler.KOTLIN_EXCEPTION_TO_CPP.keys
    }
}
