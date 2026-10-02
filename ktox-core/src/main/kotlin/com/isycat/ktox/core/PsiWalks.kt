package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.lang.ASTNode
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.impl.source.tree.LeafElement
import org.jetbrains.kotlin.psi.KtElement

/**
 * Every descendant of this element that is a [T] and satisfies [predicate], the element itself included, in
 * the order `org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType` lists them (children before their
 * parent, siblings first to last). The lowering's hundred-odd passes each take this walk over a whole file,
 * and the walk was most of what a large data file paid for ([KtoxLoweringPass.lower], pocket2 2026-10-03).
 *
 * The psiUtil walk is a recursive visitor dispatched on every LEAF of the tree — each token, space and
 * comment — and the leaves outnumber the composites. A [KtElement] is never a leaf, so a walk asking for one
 * steps over the leaves without visiting them; a walk asking for anything else visits every node, as the
 * original does. Same elements, same order: `PsiWalksTest` pins both against the original over the corpus.
 */
inline fun <reified T : PsiElement> PsiElement.collectDescendantsOfType(
    noinline predicate: (T) -> Boolean = { true },
): List<T> {
    val result = ArrayList<T>()
    PsiWalks.postOrder(this, visitLeaves = !KtElement::class.java.isAssignableFrom(T::class.java)) { element ->
        if (element is T && predicate(element)) result.add(element)
    }
    return result
}

object PsiWalks {
    /**
     * Calls [action] on every node under [root], [root] included, children before their parent and siblings
     * first to last; a leaf node only when [visitLeaves].
     */
    fun postOrder(
        root: PsiElement,
        visitLeaves: Boolean,
        action: (PsiElement) -> Unit,
    ) {
        val node = root.node
        if (node == null) {
            action(root)
            return
        }
        walk(node, visitLeaves, action)
    }

    private fun walk(
        node: ASTNode,
        visitLeaves: Boolean,
        action: (PsiElement) -> Unit,
    ) {
        var child = node.firstChildNode
        while (child != null) {
            if (visitLeaves || child !is LeafElement) walk(child, visitLeaves, action)
            child = child.treeNext
        }
        action(node.psi)
    }
}
