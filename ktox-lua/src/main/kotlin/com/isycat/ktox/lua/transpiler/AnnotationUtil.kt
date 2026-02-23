package com.isycat.ktox.lua.transpiler

import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression

private const val NATIVE_NAME = "NativeName"
private const val REPLACE_REFERENCES_WITH_LITERAL = "ReplaceReferencesWithLiteral"
private const val DOTA2_CLASS_ANNOTATION = "Dota2Class"

/**
 * Read the `@NativeName` (or `@get:NativeName` / `@set:NativeName`) value from
 * a PSI element, returning `null` when the annotation is absent.
 *
 * @param useSiteTarget `null` matches un-targeted or function-level; `"get"` /
 *   `"set"` matches property accessor targets.
 */
fun KtAnnotated.nativeName(useSiteTarget: String? = null): String? {
    return annotationEntries
        .firstOrNull { entry ->
            entry.shortName?.asString() == NATIVE_NAME &&
                useSiteMatches(entry, useSiteTarget)
        }
        ?.firstStringArgument()
}

/**
 * Read the `@ReplaceReferencesWithLiteral` value from a PSI element,
 * returning `null` when the annotation is absent.
 */
fun KtAnnotated.replaceReferencesWithLiteral(): String? =
    annotationEntries
        .firstOrNull { it.shortName?.asString() == REPLACE_REFERENCES_WITH_LITERAL }
        ?.firstStringArgument()

/**
 * Returns `true` when the element carries a `@Dota2Class` annotation,
 * indicating it should be lowered using the `class({})` idiom rather than
 * the default Lua metatable pattern.
 */
fun KtAnnotated.isDota2Class(): Boolean =
    annotationEntries.any { it.shortName?.asString() == DOTA2_CLASS_ANNOTATION }

private fun useSiteMatches(entry: KtAnnotationEntry, expected: String?): Boolean {
    val actual = entry.useSiteTarget
        ?.getAnnotationUseSiteTarget()
        ?.renderName
    return actual == expected
}

private fun KtAnnotationEntry.firstStringArgument(): String? {
    val arg = valueArguments.firstOrNull() ?: return null
    val expr = arg.getArgumentExpression() as? KtStringTemplateExpression ?: return null
    return expr.entries.firstOrNull()?.text
}
