package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import kotlin.reflect.KClass

/**
 * Base class for all Kotlin-to-X file transpilers.
 *
 * It manages the Kotlin source context (the [file] and [allFiles] in the
 * current source set) and provides utilities for annotation-driven
 * transpiler overrides and caching.
 *
 * @param file The primary Kotlin file being transpiled.
 * @param allFiles All Kotlin files in the current source set, used for symbol resolution.
 */
abstract class KtFileTranspiler(
    protected val file: KtFile,
    protected val allFiles: List<KtFile> = listOf(file),
) {
    /**
     * Whether a `fun main()` was encountered during transpilation.
     */
    val hasMain: Boolean =
        file.declarations
            .filterIsInstance<KtNamedFunction>()
            .any { it.name == "main" && it.valueParameters.isEmpty() }

    /**
     * Create a language-specific [TranspilerContext] for any [element].
     * Resolves the [ownerClass] for the element and calls [createTargetContext].
     */
    protected open fun createContextForElement(element: KtElement): TranspilerContext {
        val ownerClass =
            when (element) {
                is KtClassOrObject -> {
                    element
                }

                else -> {
                    when (val parent = element.parent) {
                        is KtClassBody -> {
                            val owner = parent.parent as? KtClassOrObject
                            if (owner is KtObjectDeclaration &&
                                owner.isCompanion()
                            ) {
                                owner.parent?.parent as? KtClassOrObject
                            } else {
                                owner
                            }
                        }

                        is KtObjectDeclaration -> {
                            if (parent.isCompanion()) {
                                parent.parent?.parent as? KtClassOrObject
                            } else {
                                parent
                            }
                        }

                        else -> {
                            null
                        }
                    }
                }
            }
        return createTargetContext(ownerClass)
    }

    /**
     * Create a language-specific [TranspilerContext] with the given [ownerClass].
     */
    protected abstract fun createTargetContext(ownerClass: KtClassOrObject?): TranspilerContext

    /**
     * Cache for transpiler instances to prevent repeated instantiation.
     */
    private val transpilerCache =
        mutableMapOf<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>>()

    /**
     * Default mapping from a Kotlin element subtype to its target-agnostic
     * base transpiler interface. Used by [transpileElement] to find the
     * correct transpiler if no explicit override is found.
     */
    protected open val elementToTranspilerInterface:
        Map<KClass<out KtElement>, KClass<out KtElementTranspiler<*>>> =
        mapOf(
            KtClass::class to KtClassTranspiler::class,
            KtObjectDeclaration::class to KtObjectTranspiler::class,
            KtNamedFunction::class to KtFunctionTranspiler::class,
            KtProperty::class to KtPropertyTranspiler::class,
            KtExpression::class to KtExpressionTranspiler::class,
        )

    /**
     * Default transpiler implementations for core element types.
     */
    protected abstract val transpilerDefaults: Map<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>>

    /**
     * Resolve and return a transpiler instance of the given class.
     * Implementations should typically be stateless or managed at the file level.
     */
    fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T? {
        @Suppress("UNCHECKED_CAST")
        transpilerCache[transpilerClass]?.let { return it as T }

        val transpiler = instantiateTranspiler(transpilerClass)
        if (transpiler != null) {
            transpilerCache[transpilerClass] = transpiler
        }
        return transpiler
    }

    /**
     * Instantiate a transpiler of the given class.
     * Default implementation checks [transpilerDefaults], then uses reflection to find an `object` instance or call a no-arg constructor.
     */
    protected open fun <T : KtElementTranspiler<*>> instantiateTranspiler(transpilerClass: KClass<T>): T? {
        @Suppress("UNCHECKED_CAST")
        val default = transpilerDefaults[transpilerClass as KClass<out KtElementTranspiler<*>>] as? T
        if (default != null) return default

        return try {
            transpilerClass.objectInstance ?: transpilerClass.java.getDeclaredConstructor().newInstance()
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Find a transpiler override for the given annotated element.
     * Checks for [KtTranspilerOverride] meta-annotations on the element's annotations.
     */
    fun findTranspilerOverride(annotated: KtAnnotated): Pair<KClass<out KtElementTranspiler<*>>, String>? {
        // 1. Check annotations directly on the element (PSI)
        findTranspilerOverrideDirect(annotated)?.let { return it }

        // 2. Check for transitive inheritance (if the element is a class/interface)
        if (annotated is KtClassOrObject) {
            for (superTypeEntry in annotated.superTypeListEntries) {
                val typeRef = superTypeEntry.typeReference ?: continue
                val shortName = typeRef.text.substringBefore("<").substringBefore("(")

                // Try to find the class in the same file set
                val superClass =
                    allFiles
                        .flatMap { it.declarations }
                        .filterIsInstance<KtClassOrObject>()
                        .firstOrNull { it.name == shortName }

                if (superClass != null) {
                    findTranspilerOverrideDirect(superClass)?.let { return it }
                    // Recurse for deep inheritance
                    findTranspilerOverride(superClass)?.let { return it }
                } else {
                    // Try reflection for library classes
                    val fqn = resolveFqn(shortName, annotated.containingKtFile) ?: shortName
                    try {
                        val cls = Class.forName(fqn)
                        findTranspilerOverrideReflection(cls)?.let { return it }
                    } catch (e: Exception) {
                        // ignore
                    }
                }
            }
        }
        return null
    }

    private fun findTranspilerOverrideDirect(
        annotated: KtAnnotated,
    ): Pair<KClass<out KtElementTranspiler<*>>, String>? {
        for (entry in annotated.annotationEntries) {
            val shortName = entry.shortName?.asString() ?: continue

            // Check for @KtTranspilerOverride on the annotation definition
            val fqn = resolveFqn(shortName, annotated.containingKtFile) ?: shortName
            try {
                val annoClass = Class.forName(fqn)
                val meta = annoClass.getAnnotation(KtTranspilerOverride::class.java)
                if (meta != null) {
                    val transpilerClass = meta.transpilerClass
                    val target = meta.target.name
                    return Pair(transpilerClass, target)
                }
            } catch (e: Exception) {
                // Not a class, or not on classpath. Fall back to PSI check for current project.
                val ktAnno =
                    allFiles
                        .flatMap { it.declarations }
                        .filterIsInstance<KtClass>()
                        .firstOrNull { it.isAnnotation() && it.name == shortName }

                if (ktAnno != null) {
                    val metaEntry =
                        ktAnno.annotationEntries.firstOrNull {
                            it.shortName?.asString() == KtTranspilerOverride::class.simpleName
                        }
                    if (metaEntry != null) {
                        val transpilerClass = classArgument<KtElementTranspiler<*>>(metaEntry, 0)
                        val target = enumArgument(metaEntry, 1) ?: "CLASS"
                        if (transpilerClass != null) {
                            return Pair(transpilerClass, target)
                        }
                    }
                }
            }
        }
        return null
    }

    private fun findTranspilerOverrideReflection(
        cls: Class<*>,
    ): Pair<KClass<out KtElementTranspiler<*>>, String>? {
        for (anno in cls.annotations) {
            val meta = anno.annotationClass.java.getAnnotation(KtTranspilerOverride::class.java)
            if (meta != null) {
                return Pair(meta.transpilerClass, meta.target.name)
            }
        }
        // Check superclasses
        cls.superclass?.let { findTranspilerOverrideReflection(it) }?.let { return it }
        // Check interfaces
        for (iface in cls.interfaces) {
            findTranspilerOverrideReflection(iface)?.let { return it }
        }
        return null
    }

    private fun resolveFqn(
        shortName: String,
        file: KtFile,
    ): String? {
        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            if (fqn.endsWith(".$shortName") || fqn == shortName) {
                return fqn
            }
        }
        val pkg = file.packageFqName.asString()
        return if (pkg.isNotEmpty()) "$pkg.$shortName" else shortName
    }

    @Suppress("UNCHECKED_CAST")
    protected fun <T : KtElement, TR : KtElementTranspiler<T>> transpile(
        element: T,
        defaultTranspilerInterface: KClass<TR>,
    ) {
        val transpilerClass =
            (findTranspilerOverride(element as KtAnnotated)?.first as? KClass<TR>)
                ?: defaultTranspilerInterface
        val context = createContextForElement(element)
        val transpiler =
            getTranspiler(transpilerClass)
                ?: throw IllegalStateException("No transpiler found for $transpilerClass")
        transpiler.transpile(element, context)
    }

    /**
     * Transpiles an arbitrary [KtElement] using the registry to find the appropriate transpiler.
     */
    open fun transpileElement(element: KtElement) {
        for ((elementClass, interfaceClass) in elementToTranspilerInterface) {
            if (elementClass.isInstance(element)) {
                @Suppress("UNCHECKED_CAST")
                transpile(
                    element,
                    interfaceClass as KClass<out KtElementTranspiler<KtElement>>,
                )
                return
            }
        }

        if (element is KtNamedDeclaration) {
            val name = element.name ?: "?"
            System.err.println("Warning: unsupported declaration (${element::class.simpleName}): $name")
        }
    }
}
