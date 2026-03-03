package com.isycat.ktox.core

import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.*

/**
 * Returns the 1-based Kotlin source line number of this PSI element by
 * counting newlines before its [KtElement.getTextOffset] in the containing
 * file's raw text.
 *
 * This avoids depending on the IntelliJ Document API, which may not be
 * available when files are parsed via [KtPsiFactory.createFile].
 */
fun KtElement.kotlinLine(): Int {
    val text = containingFile.text ?: return 1
    val offset = textOffset.coerceIn(0, text.length)
    return text.substring(0, offset).count { it == '\n' } + 1
}

/**
 * Returns `true` when [KtCallExpression] has a lambda argument whose first parameter is a
 * destructuring declaration – e.g. `{ (k, v) -> … }`.
 */
val KtCallExpression.hasDestructuringLambdaArg: Boolean
    get() {
        val lambda =
            lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: valueArguments.firstOrNull()?.getArgumentExpression() as? KtLambdaExpression
        return lambda?.valueParameters?.firstOrNull()?.destructuringDeclaration != null
    }

/**
 * Represents a flattened Kotlin null-safe access chain.
 *
 * Given `aaa?.bbb?.replace("a", "b")`:
 *  - [root] = `aaa`
 *  - [steps] = `[bbb, replace("a","b")]`
 *  - [elvisDefault] = `null`
 *
 * Given `aaa?.bbb ?: "x"`:
 *  - [root] = `aaa`
 *  - [steps] = `[bbb]`
 *  - [elvisDefault] = `"x"`
 */
data class NullSafeChain(
    val root: KtExpression,
    val steps: List<KtExpression>,
    val elvisDefault: KtExpression?,
)

/**
 * If [this] is a null-safe chain (optionally wrapped in `?:`), return the
 * flattened [NullSafeChain].  Returns `null` for any other expression shape.
 */
fun KtExpression?.extractNullSafeChain(): NullSafeChain? {
    val (chainExpression, default) =
        when {
            this is KtBinaryExpression && operationToken == KtTokens.ELVIS -> {
                Pair(left ?: return null, right)
            }

            this is KtSafeQualifiedExpression -> {
                Pair(this, null)
            }

            else -> {
                return null
            }
        }
    if (chainExpression !is KtSafeQualifiedExpression) return null
    val steps = mutableListOf<KtExpression>()
    var node: KtExpression = chainExpression
    while (node is KtSafeQualifiedExpression) {
        steps.add(0, node.selectorExpression ?: break)
        node = node.receiverExpression
    }
    return NullSafeChain(node, steps, default)
}

/**
 * Returns `true` when [this] is a direct call to a list/array/set constructor
 * (e.g. `listOf(...)`, `mutableListOf(...)`, `arrayOf(...)`).
 */
val KtExpression?.isListConstructor: Boolean
    get() {
        if (this !is KtCallExpression) return false
        val name = (calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        return name in LIST_CONSTRUCTORS
    }

/**
 * Returns `true` when [this] is a direct call to a map constructor
 * (e.g. `mapOf(...)`, `mutableMapOf(...)`).
 */
val KtExpression?.isMapConstructor: Boolean
    get() {
        if (this !is KtCallExpression) return false
        val name = (calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        return name in MAP_CONSTRUCTORS
    }

/**
 * Kotlin collection / array constructor functions.
 */
val LIST_CONSTRUCTORS: Set<String> =
    setOf(
        "listOf",
        "mutableListOf",
        "setOf",
        "mutableSetOf",
        "arrayOf",
        "arrayListOf",
        "emptyList",
        "emptySet",
        "emptyArray",
    )

/**
 * Kotlin map constructor functions.
 */
val MAP_CONSTRUCTORS: Set<String> =
    setOf(
        "mapOf",
        "mutableMapOf",
        "linkedMapOf",
        "emptyMap",
    )

/**
 * Attempt to resolve the declared type of local variable [varName] visible
 * at [context] by scanning the statements of its enclosing block expressions.
 */
fun KtExpression.resolveLocalVariableType(varName: String): String? {
    var block = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(this, KtBlockExpression::class.java)
    while (block != null) {
        for (stmt in block.statements) {
            val prop = stmt as? KtProperty ?: continue
            if (prop.name != varName) continue
            // Explicit type annotation: val cat: CoolCat = ...
            val typeRef = prop.typeReference
            if (typeRef != null) {
                return typeRef.text
                    .substringBefore("<")
                    .substringBefore("?")
                    .trim()
            }
            // Infer from constructor-call initializer: val cat = CoolCat(...)
            val init = prop.initializer
            if (init is KtCallExpression) {
                return (init.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            }
        }
        block = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(block, KtBlockExpression::class.java)
    }
    return null
}

/**
 * Returns `true` if the first argument of the call is a `Regex` constructor call.
 */
val KtCallExpression.isFirstArgRegex: Boolean
    get() {
        val firstArg = valueArguments.firstOrNull()?.getArgumentExpression()
        if (firstArg is KtCallExpression) {
            val name = (firstArg.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            return name == "Regex"
        }
        return false
    }
