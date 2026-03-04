package com.isycat.ktox.core

/**
 * Base implementation of [TranspilerWriter] that provides generic source mapping
 * and indentation support.
 *
 * This base class is target-agnostic. It maintains a [sparseMapping] of
 * (output line, source line) pairs, and tracks indentation levels.
 *
 * @param indentUnit The string to use for a single level of indentation (default: 4 spaces).
 * @param initialIndent Starting indentation level (default 0).
 */
abstract class BaseTranspilerWriter(
    protected val indentUnit: String = "    ",
    initialIndent: Int = 0,
) : TranspilerWriter {
    protected val sb = StringBuilder()
    protected var indent = initialIndent

    /**
     * The source line number (from Kotlin) to associate with the next emitted line(s).
     * Set this before calling [line], [beginBlock], or [endBlock].
     * Setting it to `null` disables recording for subsequent lines.
     */
    override var sourceLineHint: Int? = null

    /** Running count of output lines emitted so far (1-based). */
    protected var outputLineCount = 0

    /**
     * Sparse list of `(outputLine, sourceLine)` pairs recorded during output.
     * Only lines emitted while [sourceLineHint] is non-null appear here.
     */
    val sparseMapping: List<Pair<Int, Int>> get() = _sparseMapping
    private val _sparseMapping = mutableListOf<Pair<Int, Int>>()

    /** Total number of output lines emitted. */
    val lineCount: Int get() = outputLineCount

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

    /** Append a complete line (with current indentation + newline). */
    override fun line(text: String) {
        val hint = sourceLineHint
        // text may contain embedded newlines.
        // Count ALL output lines that will be added and record each one.
        val count = text.count { it == '\n' } + 1
        if (hint != null) {
            val start = outputLineCount + 1
            repeat(count) { i -> _sparseMapping.add((start + i) to hint) }
        }
        outputLineCount += count

        if (text.isEmpty()) {
            sb.appendLine()
        } else {
            sb.append(indentUnit.repeat(indent))
            sb.appendLine(text)
        }
    }

    /** Append raw text without indentation or newline. */
    fun raw(text: String) {
        outputLineCount += text.count { it == '\n' }
        sb.append(text)
    }

    /**
     * Start a block with [header].
     *
     * In indentation-based languages like Lua, this writes the [header] and
     * then increases the indentation level.
     *
     * In brace-based languages, this might append the opening brace `{`
     * to the [header] line, and then increase the indentation level.
     */
    override fun beginBlock(header: String) {
        openBlock(header)
    }

    /**
     * End a block with [footer].
     *
     * In indentation-based languages like Lua, this decreases the
     * indentation level and then writes the [footer] (e.g. `end`).
     *
     * In brace-based languages, this might decrease the indentation level
     * and then write the closing brace `}` and the [footer].
     */
    override fun endBlock(footer: String) {
        closeBlock(footer)
    }

    /** Create a new writer of the same type with an increased indentation level. */
    abstract override fun createInnerWriter(): BaseTranspilerWriter

    /**
     * Extension point for language-specific block opening (e.g. adding `{`).
     * Default implementation just writes the header and indents.
     */
    protected open fun openBlock(header: String) {
        if (header.isNotEmpty()) {
            line(header)
        }
        indent()
    }

    /**
     * Extension point for language-specific block closing (e.g. adding `}`).
     * Default implementation just dedents and writes the footer (if not empty).
     */
    protected open fun closeBlock(footer: String) {
        dedent()
        if (footer.isNotEmpty()) {
            line(footer)
        }
    }

    override fun toString(): String = sb.toString()
}
