package com.isycat.ktox.lua.transpiler

import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression

private const val NATIVE_NAME = "NativeName"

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
        ?.nativeNameValue()
}

private fun useSiteMatches(entry: KtAnnotationEntry, expected: String?): Boolean {
    val actual = entry.useSiteTarget
        ?.getAnnotationUseSiteTarget()
        ?.renderName
    return actual == expected
}

private fun KtAnnotationEntry.nativeNameValue(): String? {
    val arg = valueArguments.firstOrNull() ?: return null
    val expr = arg.getArgumentExpression() as? KtStringTemplateExpression ?: return null
    return expr.entries.firstOrNull()?.text
}
