package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.BaseTranspilerWriter

/**
 * Indentation-aware string builder for Lua source output.
 *
 * In addition to building Lua text, the writer maintains a **source mapping**:
 * for every Lua line that is written while [sourceLineHint] is non-null, a
 * `(luaLine, kotlinLine)` pair is appended to [sparseMapping].  The mapping is
 * intentionally sparse — lines produced without a hint (blank separator lines,
 * structural `end` keywords, etc.) are omitted and are filled in later by
 * [com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask] using a forward-fill pass.
 *
 * Multi-line text passed to [line] (e.g. an inlined lambda body with embedded
 * `\n`) is handled correctly: every Lua line in the block is attributed to the
 * current hint.
 *
 * @param initialIndent Starting indentation level (default 0). Pass a
 *   non-zero value when building a fragment that will be embedded inside
 *   an already-indented context (e.g. a lambda body).
 */
class LuaWriter(
    indentUnit: String = "    ",
    initialIndent: Int = 0,
) : BaseTranspilerWriter(indentUnit = indentUnit, initialIndent = initialIndent) {
    /** Append an empty line. */
    fun line() = line("")

    /** Override block closing to use "end" by default if no footer is provided. */
    override fun closeBlock(footer: String) {
        val f = footer.ifEmpty { "end" }
        super.closeBlock(f)
    }

    override fun createInnerWriter(): LuaWriter = LuaWriter(indentUnit, indent)
}
