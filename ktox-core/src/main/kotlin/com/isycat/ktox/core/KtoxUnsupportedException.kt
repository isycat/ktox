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
        internal fun locationOf(element: KtElement): String {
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

        /** A construct [element] that one target has no faithful form for, and [why]. */
        fun forTarget(
            element: KtElement,
            why: String,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "$why.\n  At: ${locationOf(element)}",
            )

        /** A `fun interface` conversion ([SamConversion]) of a shape no target can render faithfully. */
        fun forSamConversion(
            element: KtElement,
            why: String,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "fun interface conversion: $why.\n  At: ${locationOf(element)}",
            )

        /**
         * An object-expression member of a shape neither dynamic target can lower — emitting it
         * anyway produced code that ran and answered nil/undefined, silently.
         */
        fun forObjectExpressionMember(
            element: KtElement,
            what: String,
            why: String,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "Object expression: $what — $why.\n  At: ${locationOf(element)}",
            )

        /**
         * An object-expression member body reads a MEMBER of an enclosing declaration. The
         * anonymous object owns its member bodies (that is what makes its OWN members resolve),
         * so an enclosing member would emit as a bare name — a nil global read, and for a write a
         * REAL global write in a shared VM that can clobber an unrelated symbol.
         */
        fun forObjectExpressionCapture(
            element: KtElement,
            name: String,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "Object expression captures enclosing member '$name' — member bodies belong to the " +
                    "anonymous object, so the reference would emit a bare global (and a write would " +
                    "CLOBBER a real global). Copy the value into a local before the object " +
                    "expression, or qualify it explicitly.\n  At: ${locationOf(element)}",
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
         * An instance check (`is`, `as?`, `filterIsInstance<T>()`) names a classifier NOTHING can
         * carry the identity of at runtime — an INTERFACE whose definition is suppressed
         * (`@NativeName` over a host type, `external`), or a VALUE CLASS that erases to a bare
         * primitive-less value. A Kotlin interface has no runtime existence of its own: the only
         * thing that can answer "does this value implement it" is the record the transpiler writes
         * onto implementors, and a suppressed interface has none.
         *
         * So the check answered FALSE for every value, silently. pocket2's `filterIsInstance<PocketMove>()`
         * over engine ability handles passed NOTHING, every unit reported zero moves, and the battle
         * cast Struggle with every unit on the field for a whole play session (KTOX-ISSUES #237).
         */
        fun forUncheckableClassifier(
            element: KtElement,
            construct: String,
            classifier: String,
            because: String,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "ktox: `$construct` cannot be answered at runtime — $because, so nothing carries " +
                    "`$classifier`'s identity and the check would be FALSE for every value. Narrow with a " +
                    "test the runtime can actually make (a member probe on the handle, a contract-backed " +
                    "predicate) instead of an instance check.\n" +
                    "  At: ${locationOf(element)}",
            )

        /**
         * A member left UNBOUND on an extern interface is bound to DIFFERENT engine names by two
         * extern sub-interfaces. The receiver is typed as the base, so nothing at the call site can
         * choose between them, and picking one would ship a call that is wrong for every handle of
         * the other kind — silently, since a wrong engine name on a live handle answers nil.
         */
        fun forAmbiguousExternBinding(
            element: KtElement,
            interfaceName: String,
            memberName: String,
            bindings: Collection<String>,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "`$interfaceName.$memberName` is left unbound on the extern interface and bound to " +
                    "several different native names below it (${bindings.joinToString()}). A call " +
                    "through `$interfaceName` cannot choose between them. Bind the member on ONE " +
                    "extern sub-interface, give the members distinct names, or type the call site " +
                    "as the sub-interface that owns the binding you want.\n" +
                    "  At: ${locationOf(element)}",
            )

        /**
         * `filterIsInstance()` reached the emitters with no classifier at all: neither written down nor
         * recoverable from the frontend. The reified argument IS the filter, so an unknown one leaves
         * the runtime helper to guess — and its guess was "keep everything" (KTOX-ISSUES #237).
         */
        fun forUnknownReifiedType(
            element: KtElement,
            call: String,
        ): KtoxUnsupportedException =
            KtoxUnsupportedException(
                "ktox: `$call` has no resolvable reified type argument, and that argument is the whole " +
                    "filter — without it the emitted call cannot say what to keep. Write the type " +
                    "explicitly (`$call<T>()`).\n" +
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
