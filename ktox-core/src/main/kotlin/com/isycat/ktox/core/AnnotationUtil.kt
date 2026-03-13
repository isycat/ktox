package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import kotlin.reflect.KClass

private const val NATIVE_NAME = "NativeName"
private const val REPLACE_REFERENCES_WITH_LITERAL = "ReplaceReferencesWithLiteral"

/**
 * Read the `@NativeName` (or `@get:NativeName` / `@set:NativeName`) value from
 * a PSI element, returning `null` when the annotation is absent.
 *
 * @param useSiteTarget `null` matches un-targeted or function-level; `"get"` /
 *   `"set"` matches property accessor targets.
 */
fun KtAnnotated.nativeName(useSiteTarget: String? = null): String? =
    annotationEntries
        .firstOrNull { entry ->
            entry.shortName?.asString() == NATIVE_NAME &&
                useSiteMatches(entry, useSiteTarget)
        }?.let { stringArgument(it, 0) }

/**
 * Read the `@ReplaceReferencesWithLiteral` value from a PSI element,
 * returning `null` when the annotation is absent.
 */
fun KtAnnotated.replaceReferencesWithLiteral(): String? =
    annotationEntries
        .firstOrNull { it.shortName?.asString() == REPLACE_REFERENCES_WITH_LITERAL }
        ?.let { stringArgument(it, 0) }

private fun useSiteMatches(
    entry: KtAnnotationEntry,
    expected: String?,
): Boolean {
    val actual =
        entry.useSiteTarget
            ?.getAnnotationUseSiteTarget()
            ?.renderName
    return actual == expected
}

/**
 * Returns the value of a string argument from the annotation entry at the given index.
 */
fun stringArgument(
    entry: KtAnnotationEntry,
    index: Int,
): String? {
    val arg = entry.valueArguments.getOrNull(index) ?: return null
    val expression = arg.getArgumentExpression()
    if (expression is KtStringTemplateExpression) {
        return expression.entries.firstOrNull()?.text
    }
    return null
}

/**
 * Returns the value of a class argument (e.g., `SomeClass::class`) from the
 * annotation entry at the given index.
 */
fun <T : Any> classArgument(
    entry: KtAnnotationEntry,
    index: Int,
): KClass<out T>? {
    val arg = entry.valueArguments.getOrNull(index) ?: return null
    val expression = arg.getArgumentExpression() ?: return null
    val shortName = expression.text.removeSuffix("::class")

    // We try to resolve the FQN of the class using the imports in the file.
    val file = entry.containingKtFile
    val fqn = resolveFqn(shortName, file) ?: shortName

    return try {
        @Suppress("UNCHECKED_CAST")
        val cls = Class.forName(fqn)
        cls.kotlin as KClass<out T>
    } catch (e: Exception) {
        null
    }
}

private fun resolveFqn(
    shortName: String,
    file: org.jetbrains.kotlin.psi.KtFile,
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

/**
 * Returns the value of an enum argument (e.g., `AnnotationTarget.CLASS`)
 * from the annotation entry at the given index.
 */
fun enumArgument(
    entry: KtAnnotationEntry,
    index: Int,
): String? {
    val arg = entry.valueArguments.getOrNull(index) ?: return null
    val expression = arg.getArgumentExpression() ?: return null
    return expression.text.substringAfterLast('.')
}
