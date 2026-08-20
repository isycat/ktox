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

    /** A `data class`: stays a value this stage (structural ==/copy() already emitted). */
    DATA,

    /** A pure-data interface: stays the designated-initialiser aggregate this stage. */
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
                decl.body?.let { body: KtClassBody -> collect(body.declarations, pkg) }
            }
        }
        for (file in allFiles) collect(file.declarations, file.packageFqName.asString())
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

    /** The kind of a declaration directly (the emitting transpiler holds the PSI). */
    fun kindOf(cls: KtClassOrObject?): CppClassKind? = cls?.let { classify(it, mutableSetOf()) }

    /** True when values of [name] are `std::shared_ptr<T>` references. */
    fun isPointer(name: String?): Boolean = kindOf(name) == CppClassKind.POINTER

    private fun classify(
        decl: KtClassOrObject,
        seen: MutableSet<String>,
    ): CppClassKind? {
        if (decl is KtObjectDeclaration) return CppClassKind.SINGLETON
        val cls = decl as? KtClass ?: return null
        if (cls.isAnnotation()) return null
        // Value classes and fun interfaces are transparent wrappers core unwraps — no emitted type.
        if (cls.hasModifier(KtTokens.VALUE_KEYWORD) || cls.hasModifier(KtTokens.FUN_KEYWORD)) return null
        if (hasClassLevelNativeName(cls)) return CppClassKind.NATIVE
        if (cls.isEnum()) return CppClassKind.ENUM
        if (cls.isInterface()) {
            val functions = cls.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>()
            return if (functions.isEmpty()) CppClassKind.AGGREGATE else CppClassKind.POINTER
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
        /** The Kotlin exception names [CppFileTranspiler.KOTLIN_TYPE_TO_CPP] maps to C++ exceptions. */
        val EXCEPTION_BASES: Set<String> =
            setOf(
                "Throwable",
                "Exception",
                "RuntimeException",
                "IllegalArgumentException",
                "IllegalStateException",
                "UnsupportedOperationException",
                "IndexOutOfBoundsException",
                "NullPointerException",
                "ArithmeticException",
                "NumberFormatException",
                "Error",
            )
    }
}
