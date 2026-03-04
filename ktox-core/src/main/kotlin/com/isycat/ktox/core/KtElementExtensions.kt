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
        return name in KotlinMetadata.LIST_CONSTRUCTORS
    }

/**
 * Returns `true` when [this] is a direct call to a map constructor
 * (e.g. `mapOf(...)`, `mutableMapOf(...)`).
 */
val KtExpression?.isMapConstructor: Boolean
    get() {
        if (this !is KtCallExpression) return false
        val name = (calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        return name in KotlinMetadata.MAP_CONSTRUCTORS
    }

/**
 * Attempt to resolve the declared type of variable [varName] visible
 * at [context] by scanning enclosing blocks, function parameters, and class properties.
 */
fun KtExpression.resolveLocalVariableType(varName: String): String? {
    // 1. Scan enclosing blocks for local properties.
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = this
    while (current != null) {
        if (current is KtBlockExpression) {
            for (stmt in current.statements) {
                if (stmt.textOffset >= textOffset) break
                val prop = stmt as? KtProperty ?: continue
                if (prop.name != varName) continue
                val type = resolveTypeFromProperty(prop)
                if (type != null) return type
            }
        } else if (current is KtNamedFunction) {
            for (param in current.valueParameters) {
                if (param.name == varName) {
                    val typeRef = param.typeReference
                    if (typeRef != null) return typeRef.text.cleanType()
                }
            }
        } else if (current is KtClassOrObject) {
            for (decl in current.declarations) {
                val prop = decl as? KtProperty ?: continue
                if (prop.name == varName) {
                    val type = resolveTypeFromProperty(prop)
                    if (type != null) return type
                }
            }
            if (current is KtClass) {
                for (param in current.primaryConstructorParameters) {
                    if (param.name == varName) {
                        val typeRef = param.typeReference
                        if (typeRef != null) return typeRef.text.cleanType()
                    }
                }
            }
        }
        current = current.parent
    }
    // Fallback: search anywhere in the file for class declarations (too broad but might work for simple tests)
    val file = this.containingFile as? KtFile ?: return null
    for (decl in file.declarations) {
        if (decl is KtProperty && decl.name == varName) {
            val type = resolveTypeFromProperty(decl)
            if (type != null) return type
        }
    }
    return null
}

private fun resolveTypeFromProperty(prop: KtProperty): String? {
    val typeRef = prop.typeReference
    if (typeRef != null) return typeRef.text.cleanType()
    val init = prop.initializer
    if (init is KtCallExpression) {
        val callee = init.calleeExpression
        if (callee is KtNameReferenceExpression) {
            return callee.getReferencedName().cleanType()
        }
    }
    return null
}

private fun String.cleanType(): String =
    this.substringBefore("<")
        .substringBefore("?")
        .trim()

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
