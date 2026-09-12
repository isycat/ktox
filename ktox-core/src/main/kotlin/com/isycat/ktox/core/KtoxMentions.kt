package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.PsiRecursiveElementWalkingVisitor
import org.jetbrains.kotlin.com.intellij.psi.impl.source.tree.LeafPsiElement
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtPropertyDelegate
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import java.util.Collections
import java.util.WeakHashMap

/**
 * Every name a Kotlin source can be depending on, read off its syntax without resolving anything:
 * each identifier it spells, plus the names Kotlin's operator CONVENTIONS look up without spelling
 * them — `a + b` calls `plus`, `a[i]` calls `get`/`set`, `for (x in xs)` calls `iterator`/`next`/
 * `hasNext`, destructuring calls `componentN`, `by` calls `getValue`/`setValue`/`provideDelegate`, a
 * call on a value calls `invoke`, a string template calls `toString`.
 *
 * A declaration can only be reached from a file through one of these names, so a file that mentions
 * none of a change's names cannot see the change (see [KtoxAffectedFiles]).
 */
object KtoxMentions {
    private class Cached(
        val stamp: Long,
        val names: Set<String>,
    )

    private val cache = Collections.synchronizedMap(WeakHashMap<KtFile, Cached>())

    fun of(file: KtFile): Set<String> {
        val stamp = file.modificationStamp
        cache[file]?.let { if (it.stamp == stamp) return it.names }
        val names = HashSet<String>()
        file.accept(
            object : PsiRecursiveElementWalkingVisitor() {
                override fun visitElement(element: PsiElement) {
                    collect(element, names)
                    super.visitElement(element)
                }
            },
        )
        cache[file] = Cached(stamp, names)
        return names
    }

    /** Identifier tokens of an arbitrary text fragment (a declaration's signature, a script). */
    fun identifiersIn(element: PsiElement?): Set<String> {
        if (element == null) return emptySet()
        val names = HashSet<String>()
        element.accept(
            object : PsiRecursiveElementWalkingVisitor() {
                override fun visitElement(element: PsiElement) {
                    collect(element, names)
                    super.visitElement(element)
                }
            },
        )
        return names
    }

    private fun collect(
        element: PsiElement,
        into: MutableSet<String>,
    ) {
        when (element) {
            is LeafPsiElement ->
                if (element.elementType == KtTokens.IDENTIFIER) into += element.text.removeSurrounding("`")

            is KtOperationReferenceExpression -> CONVENTIONS[element.getReferencedNameElementType()]?.let { into += it }
            is KtArrayAccessExpression -> into += INDEXING
            is KtForExpression -> into += ITERATION
            is KtDestructuringDeclaration -> into += (1..element.entries.size).map { "component$it" }
            is KtParameter ->
                // A destructured lambda parameter `{ (a, b) -> }` destructures too.
                element.destructuringDeclaration?.let { d -> into += (1..d.entries.size).map { "component$it" } }

            is KtPropertyDelegate -> into += DELEGATION
            is KtCallExpression -> into += "invoke"
            is KtStringTemplateExpression -> if (element.hasInterpolation()) into += "toString"
        }
    }

    private val INDEXING = listOf("get", "set")
    private val ITERATION = listOf("iterator", "next", "hasNext")
    private val DELEGATION = listOf("getValue", "setValue", "provideDelegate")

    private val CONVENTIONS: Map<Any, List<String>> =
        mapOf(
            KtTokens.PLUS to listOf("plus", "unaryPlus"),
            KtTokens.MINUS to listOf("minus", "unaryMinus"),
            KtTokens.MUL to listOf("times"),
            KtTokens.DIV to listOf("div"),
            KtTokens.PERC to listOf("rem", "mod"),
            KtTokens.RANGE to listOf("rangeTo"),
            KtTokens.RANGE_UNTIL to listOf("rangeUntil"),
            KtTokens.EXCL to listOf("not"),
            KtTokens.PLUSPLUS to listOf("inc"),
            KtTokens.MINUSMINUS to listOf("dec"),
            KtTokens.PLUSEQ to listOf("plusAssign", "plus"),
            KtTokens.MINUSEQ to listOf("minusAssign", "minus"),
            KtTokens.MULTEQ to listOf("timesAssign", "times"),
            KtTokens.DIVEQ to listOf("divAssign", "div"),
            KtTokens.PERCEQ to listOf("remAssign", "rem"),
            KtTokens.EQEQ to listOf("equals"),
            KtTokens.EXCLEQ to listOf("equals"),
            KtTokens.LT to listOf("compareTo"),
            KtTokens.GT to listOf("compareTo"),
            KtTokens.LTEQ to listOf("compareTo"),
            KtTokens.GTEQ to listOf("compareTo"),
            KtTokens.IN_KEYWORD to listOf("contains"),
            KtTokens.NOT_IN to listOf("contains"),
        )
}
