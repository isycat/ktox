package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.lang.ASTNode
import org.jetbrains.kotlin.com.intellij.openapi.util.Key
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.impl.source.tree.LeafElement
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile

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
 *
 * A whole FILE's walk for a Kotlin element is answered from [PsiWalks.ofType]: the file's elements of that type as
 * they stand at its current modification stamp, walked once per stamp however many passes ask in between.
 */
inline fun <reified T : PsiElement> PsiElement.collectDescendantsOfType(noinline predicate: ((T) -> Boolean)? = null): List<T> {
    if (this is KtFile && KtElement::class.java.isAssignableFrom(T::class.java)) {
        val all = PsiWalks.ofType(this, T::class.java)
        return if (predicate == null) all else all.filter(predicate)
    }
    val result = ArrayList<T>()
    PsiWalks.postOrder(this, visitLeaves = !KtElement::class.java.isAssignableFrom(T::class.java)) { element ->
        if (element is T && (predicate == null || predicate(element))) result.add(element)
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

    /**
     * The elements of [file] that are a [type] (a Kotlin element), in walk order, as the file stands now. Every change
     * to a file's tree advances its modification stamp - a node replaced, added, removed or moved, by the PSI or by its
     * AST alike (ktox makes no raw edit, which would not) - so what was collected at one stamp is the answer for as
     * long as the stamp holds: the file's composite elements are walked once per stamp, and each type is picked from
     * them once. The lowering's stamping passes change nothing, and ran a walk each over the same tree. Safe from the
     * parallel emission workers: a stamp's lists are only read once made, and emission changes no tree.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : PsiElement> ofType(
        file: KtFile,
        type: Class<T>,
    ): List<T> {
        val stamp = file.modificationStamp
        val cache =
            file.getUserData(WALK_CACHE)?.takeIf { it.stamp == stamp }
                ?: synchronized(file) {
                    file.getUserData(WALK_CACHE)?.takeIf { it.stamp == stamp }
                        ?: WalkCache(stamp, file).also { file.putUserData(WALK_CACHE, it) }
                }
        return cache.byType.computeIfAbsent(type) { cache.pick(type) } as List<T>
    }

    /** One stamp's walk of a file: its composite elements in walk order, and each type asked for picked from them. */
    class WalkCache(
        val stamp: Long,
        file: KtFile,
    ) {
        val elements: List<PsiElement> by lazy {
            KtoxTiming.count("PsiWalks.walk") {
                val all = ArrayList<PsiElement>()
                postOrder(file, visitLeaves = false) { all.add(it) }
                all
            }
        }

        /**
         * The elements by their own class, each list in walk order. A type the file holds elements of ONE class of - a
         * final PSI class, `KtCallExpression`, `KtProperty` - is that list; the lowering's passes ask for those far more
         * than for an interface, and filtered the whole walk again for each type at each stamp.
         */
        private val byClass: Map<Class<*>, List<PsiElement>> by lazy {
            KtoxTiming.count("PsiWalks.group") { elements.groupBy { it.javaClass } }
        }

        val byType = java.util.concurrent.ConcurrentHashMap<Class<*>, List<PsiElement>>()

        fun pick(type: Class<*>): List<PsiElement> =
            KtoxTiming.count("PsiWalks.pick") {
                val classes = byClass.keys.filter { type.isAssignableFrom(it) }
                when (classes.size) {
                    0 -> emptyList()
                    1 -> byClass.getValue(classes[0])
                    else -> elements.filter { type.isInstance(it) }
                }
            }
    }

    private val WALK_CACHE: Key<WalkCache> = Key.create("ktox.walkCache")
}
