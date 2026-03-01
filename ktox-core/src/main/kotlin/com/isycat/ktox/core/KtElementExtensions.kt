package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtElement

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
