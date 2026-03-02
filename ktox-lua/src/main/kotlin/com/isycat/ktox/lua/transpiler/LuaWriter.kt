package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.TranspilerWriter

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
    initialIndent: Int = 0,
) : TranspilerWriter {
    private val sb = StringBuilder()
    private var indent = initialIndent
    private val indentUnit = "    "

    // -------------------------------------------------------------------------
    // Source mapping
    // -------------------------------------------------------------------------

    /**
     * The Kotlin source line number to associate with the next emitted Lua
     * line(s).  Set by [ExpressionTranspiler] and [KtToLuaFileTranspiler] before each
     * call to [line] / [beginBlock] / [endBlock].  Retains its value between
     * calls; setting it to `null` disables recording until the next assignment.
     */
    override var sourceLineHint: Int? = null

    /** Running count of Lua output lines emitted so far (1-based). */
    private var luaLineCount = 0

    /**
     * Sparse list of `(luaLine, kotlinLine)` pairs recorded during output.
     * Only lines emitted while [sourceLineHint] is non-null appear here.
     * Use [com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask] (or a caller) to forward-fill gaps and
     * obtain a dense mapping.
     */
    val sparseMapping: List<Pair<Int, Int>> get() = _sparseMapping
    private val _sparseMapping = mutableListOf<Pair<Int, Int>>()

    /** Total number of Lua lines emitted (equals the last line's number). */
    val lineCount: Int get() = luaLineCount

    // -------------------------------------------------------------------------
    // Indentation helpers
    // -------------------------------------------------------------------------

    /** The current indentation depth. */
    val currentIndent: Int get() = indent

    /** Return the whitespace prefix for [level] indentation steps. */
    fun indentOf(level: Int): String = indentUnit.repeat(level)

    override fun indent() {
        indent++
    }

    override fun dedent() {
        if (indent > 0) indent--
    }

    // -------------------------------------------------------------------------
    // Output methods
    // -------------------------------------------------------------------------

    /** Append a complete line (with current indentation + newline). */
    override fun line(text: String) {
        val hint = sourceLineHint
        // text may contain embedded newlines (e.g. inlined lambda bodies).
        // Count ALL Lua lines that will be added and record each one.
        val lineCount = text.count { it == '\n' } + 1 // +1 for the appendLine '\n'
        if (hint != null) {
            val start = luaLineCount + 1
            repeat(lineCount) { i -> _sparseMapping.add((start + i) to hint) }
        }
        luaLineCount += lineCount

        if (text.isEmpty()) {
            sb.appendLine()
        } else {
            sb.append(indentUnit.repeat(indent))
            sb.appendLine(text)
        }
    }

    /** Append an empty line. */
    fun line() = line("")

    /** Append raw text without indentation or newline. */
    fun raw(text: String) {
        luaLineCount += text.count { it == '\n' }
        sb.append(text)
    }

    /** Open a block with [header], increase indent. */
    override fun beginBlock(header: String) {
        line(header)
        indent()
    }

    /** Decrease indent and write [footer]. */
    override fun endBlock(footer: String) {
        dedent()
        line(footer)
    }

    /** Decrease indent and write default Lua "end" footer. */
    fun endBlock() = endBlock("end")

    override fun toString(): String = sb.toString()
}
