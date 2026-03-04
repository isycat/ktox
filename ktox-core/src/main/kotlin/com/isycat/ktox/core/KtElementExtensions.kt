package com.isycat.ktox.core

import org.jetbrains.kotlin.descriptors.ConstructorDescriptor
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtConstructorCalleeExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.resolve.BindingContext
import org.jetbrains.kotlin.resolve.calls.util.getResolvedCall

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
 * Returns `true` when [this] is a call to a class constructor.
 *
 * The primary check uses the [BindingContext] to resolve the call to a
 * [org.jetbrains.kotlin.descriptors.ConstructorDescriptor].  When the type is
 * not on the analysis classpath (e.g. stdlib or third-party classes compiled
 * with [org.jetbrains.kotlin.load.kotlin.PackagePartProvider.Empty]), resolution
 * returns `null` and we fall back to a structural heuristic: a simple unqualified
 * name reference whose first character is uppercase and that has no explicit type
 * arguments is treated as a constructor call.
 */
fun KtCallExpression.isConstructorCall(ctx: BindingContext): Boolean {
    val rc = getResolvedCall(ctx)
    if (rc != null) return rc.resultingDescriptor is ConstructorDescriptor
    // Heuristic fallback for types not on the analysis classpath.
    val ref = calleeExpression as? KtNameReferenceExpression ?: return false
    return ref.getReferencedName().firstOrNull()?.isUpperCase() == true && typeArguments.isEmpty()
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

/**
 * Resolves the type of the receiver of an array access expression.
 * Handles local variables, 'this', and properties on 'this'.
 */
fun KtArrayAccessExpression.resolveArrayReceiverType(ownerClass: KtClassOrObject?): String? {
    val arrayExpr = arrayExpression ?: return null
    val varType =
        (arrayExpr as? KtNameReferenceExpression)?.let { ref ->
            ref.resolveLocalVariableType(ref.getReferencedName())
        } ?: (arrayExpr as? KtThisExpression)?.let { "this" }

    if (varType != null) return varType

    // If we can't resolve the variable type directly, check if it's a property on 'this'
    if (arrayExpr is KtNameReferenceExpression && ownerClass != null) {
        val propertyName = arrayExpr.getReferencedName()
        ownerClass.declarations
            .filterIsInstance<KtProperty>()
            .find { it.name == propertyName }
            ?.let { prop ->
                return resolveTypeFromProperty(prop)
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

/**
 * Collect a map of class name -> set of operator method names
 * for every class in the file that defines any operator overloads.
 *
 * This includes both member functions and top-level extension functions.
 */
fun KtFile.collectOperatorOverloadClasses(): Map<String, Set<String>> {
    val result = mutableMapOf<String, Set<String>>()

    // Classes in this file
    declarations
        .filterIsInstance<KtClassOrObject>()
        .forEach { cls ->
            val ops =
                cls.body
                    ?.declarations
                    ?.filterIsInstance<KtNamedFunction>()
                    ?.filter { func ->
                        func.hasModifier(KtTokens.OPERATOR_KEYWORD) &&
                            func.name in KotlinMetadata.OPERATOR_METHOD_NAMES
                    }?.mapNotNull { it.name }
                    ?.toSet()
            if (!ops.isNullOrEmpty()) {
                cls.name?.let {
                    result[it] = ops
                }
            }
        }

    // Also look at top-level functions in this file that are operators
    // (extensions)
    declarations
        .filterIsInstance<KtNamedFunction>()
        .filter { it.hasModifier(KtTokens.OPERATOR_KEYWORD) }
        .forEach { func ->
            val receiverType =
                func.receiverTypeReference
                    ?.text
                    ?.substringBefore("<")
                    ?.substringBefore("?")
                    ?.trim()
            val opName = func.name
            if (receiverType != null && opName != null && opName in KotlinMetadata.OPERATOR_METHOD_NAMES) {
                val existing = result[receiverType] ?: emptySet()
                result[receiverType] = existing + opName
            }
        }

    return result
}

private fun String.cleanType(): String =
    this
        .substringBefore("<")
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
