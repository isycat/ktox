package com.isycat.ktox.lua.transpiler

/**
 * Indentation-aware string builder for Lua source output.
 *
 * @param initialIndent Starting indentation level (default 0). Pass a
 *   non-zero value when building a fragment that will be embedded inside
 *   an already-indented context (e.g. a lambda body).
 */
class LuaWriter(initialIndent: Int = 0) {
    private val sb = StringBuilder()
    private var indent = initialIndent
    private val indentUnit = "    "

    /** The current indentation depth. */
    val currentIndent: Int get() = indent

    /** Return the whitespace prefix for [level] indentation steps. */
    fun indentOf(level: Int): String = indentUnit.repeat(level)

    fun indent() { indent++ }
    fun dedent() { if (indent > 0) indent-- }

    /** Append a complete line (with current indentation + newline). */
    fun line(text: String = "") {
        if (text.isEmpty()) {
            sb.appendLine()
        } else {
            sb.append(indentUnit.repeat(indent))
            sb.appendLine(text)
        }
    }

    /** Append raw text without indentation or newline. */
    fun raw(text: String) { sb.append(text) }

    /** Open a block with [header], increase indent. */
    fun beginBlock(header: String) {
        line(header)
        indent()
    }

    /** Decrease indent and write [footer]. */
    fun endBlock(footer: String = "end") {
        dedent()
        line(footer)
    }

    override fun toString(): String = sb.toString()
}
