package com.isycat.ktox.lua.transpiler

/**
 * Indentation-aware string builder for Lua source output.
 */
class LuaWriter {
    private val sb = StringBuilder()
    private var indent = 0
    private val indentUnit = "    "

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
