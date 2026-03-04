package com.isycat.ktox.core

/**
 * A target-agnostic interface for emitting code from a transpiler.
 */
interface TranspilerWriter {
    /** The current source line being transpiled. Used for source mapping. */
    var sourceLineHint: Int?

    /** Emit a line of code. If [text] is empty, emits a newline. */
    fun line(text: String = "")

    /**
     * Start a code block with the given header.
     * The writer should handle indentation increase and block delimiters (e.g. braces).
     */
    fun beginBlock(header: String)

    /**
     * Create a new writer for a nested block with an increased indentation level.
     */
    fun createInnerWriter(): BaseTranspilerWriter

    /**
     * End a code block with the given footer.
     * The writer should handle indentation decrease and block delimiters (e.g. braces).
     */
    fun endBlock(footer: String = "")

    /** Manual indentation control. */
    fun indent()

    fun dedent()
}
