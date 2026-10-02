package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.psi.PsiComment
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType as psiUtilDescendantsOfType
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ktox's [collectDescendantsOfType] lists exactly what psiUtil's lists, in its order, for every program of the
 * conformance corpus — asked for the composite types the lowering walks for, for a LEAF type (a comment),
 * and for every node at all.
 */
class PsiWalksTest {
    private lateinit var parser: KotlinParser

    @Before
    fun setUp() {
        parser = KotlinParser()
    }

    @After
    fun tearDown() {
        parser.close()
    }

    @Test
    fun `the walk lists what psiUtil lists in psiUtil's order over the corpus`() {
        val corpus = File("../ktox-conformance/src/main/kotlin/conformance")
        val sources = corpus.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(sources.size > 500, "corpus at ${corpus.absolutePath}: ${sources.size} programs")
        var compared = 0
        for (source in sources) {
            val file = parser.psiFactory.createFile(source.name, source.readText())
            compared += file.compare<PsiElement>()
            compared += file.compare<PsiComment>()
            compared += file.compare<KtExpression>()
            compared += file.compare<KtNameReferenceExpression>()
            compared += file.compare<KtCallExpression>()
            compared += file.compare<KtBinaryExpression>()
            compared += file.compare<KtDotQualifiedExpression>()
            compared += file.compare<KtLambdaExpression>()
            compared += file.compare<KtClassOrObject>()
            compared += file.compare<KtNamedDeclaration>()
            compared += file.compare<KtStringTemplateEntryWithExpression>()
            // A subtree's walk includes the subtree's root, as psiUtil's does.
            for (call in file.psiUtilDescendantsOfType<KtCallExpression>().take(3)) {
                compared += call.compare<KtExpression>()
                compared += call.compare<KtCallExpression>()
            }
            // And a predicate filters the same list.
            val wanted = file.psiUtilDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName().length > 3 }
            val got = file.collectDescendantsOfType<KtNameReferenceExpression> { it.getReferencedName().length > 3 }
            assertSame(source.name, "filtered names", wanted, got)
        }
        assertTrue(compared > 100_000, "nodes compared: $compared")
    }

    private inline fun <reified T : PsiElement> PsiElement.compare(): Int {
        val wanted = psiUtilDescendantsOfType<T>()
        val got = collectDescendantsOfType<T>()
        assertSame((containingFile as KtFile).name, T::class.java.simpleName, wanted, got)
        return wanted.size
    }

    private fun assertSame(
        file: String,
        what: String,
        wanted: List<PsiElement>,
        got: List<PsiElement>,
    ) {
        assertEquals(wanted.size, got.size, "$file: $what count")
        for (i in wanted.indices) {
            assertTrue(wanted[i] === got[i], "$file: $what differs at $i: '${wanted[i].text}' vs '${got[i].text}'")
        }
    }
}
