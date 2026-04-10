package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtNamedDeclaration

/**
 * Thrown during transpilation when an unsupported Kotlin construct is encountered
 * and [KtFileTranspiler.failOnUnsupported] is `true` (the default).
 *
 * The error message includes:
 * - The PSI node type of the unsupported construct (e.g. `KtCallableReferenceExpression`)
 * - The source text snippet so you can locate the offending code
 * - The source file name and line number
 *
 * To suppress this error and fall back to legacy comment/runtime-error output, set
 * `failOnUnsupported = false` in the language module's Gradle configuration:
 * ```kotlin
 * kotlinToLua {         // or kotlinToJs / kotlinToCpp
 *     failOnUnsupported.set(false)
 * }
 * ```
 */
class KtoxUnsupportedException(message: String) : RuntimeException(message) {
    companion object {
        /**
         * Constructs a [KtoxUnsupportedException] from a PSI element, including its
         * type name, source snippet, file name, and line number in the message.
         */
        fun forElement(element: KtElement): KtoxUnsupportedException {
            val typeName = element::class.simpleName ?: "UnknownElement"
            val snippet =
                element.text
                    .take(120)
                    .replace("\n", "\\n")
                    .replace("\r", "")
                    .trim()
            val fileName = element.containingFile?.name ?: "?"
            val line = runCatching { element.kotlinLine() }.getOrDefault(-1)
            val locationStr = if (line > 0) "$fileName:$line" else fileName
            return KtoxUnsupportedException(
                "ktox: unsupported Kotlin construct: $typeName\n" +
                    "  Location : $locationStr\n" +
                    "  Source   : $snippet\n" +
                    "To suppress this error and keep legacy comment/runtime-error output, set " +
                    "`failOnUnsupported.set(false)` in your language module's Gradle config.",
            )
        }

        /**
         * Constructs a [KtoxUnsupportedException] for an unsupported named declaration,
         * including the declaration's name.
         */
        fun forDeclaration(element: KtNamedDeclaration): KtoxUnsupportedException {
            val typeName = element::class.simpleName ?: "UnknownDeclaration"
            val name = element.name ?: "?"
            val fileName = element.containingFile?.name ?: "?"
            val line = runCatching { element.kotlinLine() }.getOrDefault(-1)
            val locationStr = if (line > 0) "$fileName:$line" else fileName
            return KtoxUnsupportedException(
                "ktox: unsupported Kotlin declaration: $typeName `$name`\n" +
                    "  Location : $locationStr\n" +
                    "To suppress this error and keep legacy warning output, set " +
                    "`failOnUnsupported.set(false)` in your language module's Gradle config.",
            )
        }
    }
}
