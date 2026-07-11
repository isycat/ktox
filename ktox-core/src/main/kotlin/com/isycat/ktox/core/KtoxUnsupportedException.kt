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
 * - A clickable `file:///absolute/path:line:col` location reference (IntelliJ-compatible)
 *
 * To suppress this error and fall back to legacy comment/runtime-error output, set
 * `failOnUnsupported = false` in the language module's Gradle configuration:
 * ```kotlin
 * kotlinToLua {         // or kotlinToJs / kotlinToCpp
 *     failOnUnsupported.set(false)
 * }
 * ```
 */
class KtoxUnsupportedException(
    message: String,
) : RuntimeException(message) {
    companion object {
        /**
         * Returns an IntelliJ-clickable location string for [element].
         *
         * When the PSI virtual file carries an absolute path (the normal case
         * for files parsed via [KotlinParser.parseFile]), the format is
         * `file:///absolute/path/Foo.kt:line:col`.  When only a bare name is
         * available (e.g. in-memory PSI created by tests), the format falls
         * back to `name:line`.
         */
        private fun locationOf(element: KtElement): String {
            val line = runCatching { element.kotlinLine() }.getOrDefault(-1)
            val col = runCatching { element.kotlinColumn() }.getOrDefault(-1)
            // virtualFile is null for non-physical (light) PSI files; fall back to
            // viewProvider.virtualFile which is always set for KtPsiFactory-created files.
            val virtualPath =
                (
                    element.containingFile?.virtualFile
                        ?: element.containingFile?.viewProvider?.virtualFile
                )?.path
            return when {
                virtualPath != null &&
                    (
                        virtualPath.startsWith("/") ||
                            virtualPath.contains(":\\") ||
                            virtualPath.contains(":/")
                    ) -> {
                    val filePart = "file:///${virtualPath.replace('\\', '/')}".replace("////", "///")
                    if (line > 0 && col > 0) {
                        "$filePart:$line:$col"
                    } else if (line > 0) {
                        "$filePart:$line"
                    } else {
                        filePart
                    }
                }

                else -> {
                    val name = element.containingFile?.name ?: "?"
                    if (line > 0) "$name:$line" else name
                }
            }
        }

        /**
         * A dotted `@NativeName` path on a property (`@NativeName("style.clip")`): a flattened alias for
         * a nested native path misrepresents the API being typed — a Kotlin property maps to ONE native
         * member. Rejected LOUDLY so the type gets fixed at its source: model the intermediate native
         * object faithfully (an object-typed property whose own members carry the leaf names).
         */
        fun forDottedNativeName(
            element: KtElement,
            nativeName: String,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "Dotted @NativeName(\"$nativeName\") is not supported: a property maps to ONE native " +
                    "member. Represent the native API faithfully — an object-typed property whose members " +
                    "carry the leaf names (panel.style.clip, not a flattened styleClip alias). " +
                    "At: ${locationOf(element)}",
            )

        /**
         * Two bodied declarations would emit the SAME name into one scope — the second would
         * silently overwrite the first at load time (and a delegating overload would become a
         * self-recursive call). pocket2 KTOX-ISSUES #9.
         */
        fun forCollidingOverloads(
            element: KtElement,
            emittedName: String,
            other: KtElement,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "Overloads of `$emittedName` would emit COLLIDING definitions in one scope — the " +
                    "second silently overwrites the first at load time. Use default parameters, " +
                    "distinct names, or distinct @NativeName values.\n" +
                    "  At   : ${locationOf(element)}\n" +
                    "  Also : ${locationOf(other)}",
            )

        /**
         * Two classes/objects would emit the SAME flat global name — nested/private scoping is
         * not represented in the dynamic targets, so the second silently clobbers the first at
         * require time. pocket2 KTOX-ISSUES #12.
         */
        fun forCollidingClassNames(
            element: KtElement,
            emittedName: String,
            other: KtElement,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "Class `$emittedName` is declared more than once in the source set — classes emit " +
                    "FLAT globals (nested/private scoping is erased), so the second definition " +
                    "silently clobbers the first at require time. Give every class a unique name.\n" +
                    "  At   : ${locationOf(element)}\n" +
                    "  Also : ${locationOf(other)}",
            )

        /**
         * A call to extension [name] is visible from MORE THAN ONE receiver type whose emitted
         * names differ, and the receiver's type could not be inferred at the call site — picking
         * one silently would dispatch to the wrong function. pocket2 KTOX-ISSUES #16.
         */
        fun forAmbiguousExtension(
            element: KtElement,
            name: String,
            candidates: Collection<String>,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "Extension `$name` is declared on several receiver types visible here " +
                    "(${candidates.joinToString()}) and the receiver's type could not be inferred " +
                    "at this call site. Add an explicit type to the receiver variable, or give the " +
                    "extensions distinct names.\n" +
                    "  At: ${locationOf(element)}",
            )

        /**
         * Constructs a [KtoxUnsupportedException] from a PSI element, including its
         * type name, source snippet, and a clickable file+line+column location.
         */
        fun forElement(element: KtElement): KtoxUnsupportedException {
            val typeName = element::class.simpleName ?: "UnknownElement"
            val snippet =
                element.text
                    .take(120)
                    .replace("\n", "\\n")
                    .replace("\r", "")
                    .trim()
            return KtoxUnsupportedException(
                "ktox: unsupported Kotlin construct: $typeName\n" +
                    "  Location : ${locationOf(element)}\n" +
                    "  Source   : $snippet",
            )
        }

        /**
         * Constructs a [KtoxUnsupportedException] for an unsupported named declaration,
         * including the declaration's name and a clickable file+line+column location.
         */
        fun forDeclaration(element: KtNamedDeclaration): KtoxUnsupportedException {
            val typeName = element::class.simpleName ?: "UnknownDeclaration"
            val name = element.name ?: "?"
            val snippet =
                element.text
                    .take(120)
                    .replace("\n", "\\n")
                    .replace("\r", "")
                    .trim()
            return KtoxUnsupportedException(
                "ktox: unsupported Kotlin declaration: $typeName `$name`\n" +
                    "  Location : ${locationOf(element)}\n" +
                    "  Source   : $snippet",
            )
        }
    }
}
