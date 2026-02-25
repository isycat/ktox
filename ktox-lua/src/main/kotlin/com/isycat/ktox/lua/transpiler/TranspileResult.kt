package com.isycat.ktox.lua.transpiler

import org.jetbrains.kotlin.psi.KtElement

/**
 * Returns the 1-based Kotlin source line number of this PSI element by
 * counting newlines before its [KtElement.getTextOffset] in the containing
 * file's raw text.
 *
 * This avoids depending on the IntelliJ Document API, which may not be
 * available when files are parsed via [KtPsiFactory.createFile].
 */
internal fun KtElement.kotlinLine(): Int {
    val text = containingFile.text ?: return 1
    val offset = textOffset.coerceIn(0, text.length)
    return text.substring(0, offset).count { it == '\n' } + 1
}

/**
 * Result returned by [FileTranspiler.transpileWithMapping] and
 * [KotlinToLuaTranspiler.transpileWithMapping].
 *
 * @param lua        The generated Lua source text.
 * @param mapping    Dense list of `(luaLine, kotlinLine)` pairs with full
 *                   coverage: every Lua line from 1 to the last line is
 *                   present, obtained by forward-filling the sparse mapping
 *                   from [LuaWriter].
 */
data class TranspileResult(
    val lua: String,
    val mapping: List<Pair<Int, Int>>,
)
