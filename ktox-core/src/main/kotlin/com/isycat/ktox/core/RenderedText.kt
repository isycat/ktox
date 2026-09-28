package com.isycat.ktox.core

/**
 * Facts about an expression a language module has already RENDERED, for splicing it beside an operator.
 *
 * Kotlin's tree says what an operator applies to; a rendered operand is only text, and text spliced beside an operator
 * re-associates wherever the target binds tighter than the tree did: a mapped `m.containsKey(k)` is C++'s
 * `m.count(k) > 0`, so `!m.containsKey(k)` became `!m.count(k) > 0`, the negation of the count; and `- -d` spliced
 * two minus signs into `--d`, a decrement in C++ and JS and a comment in lua. The rule is one for every target: an
 * operand that is not a single primary expression is grouped.
 */
object RenderedText {
    /**
     * [operand] as the operand of the prefix [operator] (`!`, `-`, `+`, lua's `not `): as it is when it is one primary
     * expression that cannot fuse with the operator, grouped in parentheses otherwise.
     */
    fun prefixOperand(
        operator: String,
        operand: String,
    ): String {
        val fuses = operator.isNotEmpty() && !operator.last().isWhitespace() && operand.isNotEmpty() && isOperatorChar(operand.first())
        return if (fuses || !isPrimary(operand)) "($operand)" else operand
    }

    /**
     * [receiver] as the receiver of a member access or call written after it (`receiver.name()`, lua's
     * `receiver:name()`): grouped unless it is one primary expression that does not start with a unary operator
     * (`-v.unaryMinus()` is the negation of the call) or a number (`1.foo` reads as a decimal).
     */
    fun memberReceiver(receiver: String): String {
        val first = receiver.firstOrNull() ?: return receiver
        return if (!isPrimary(receiver) || isOperatorChar(first) || first.isDigit()) "($receiver)" else receiver
    }

    /**
     * Whether [text] is ONE primary expression: a name, a literal, a call, a member access or index, or a group -
     * nothing outside its brackets and string literals separates two parts of it (every target renders a binary
     * operator, a ternary, a lambda header and `new X` with a space).
     */
    fun isPrimary(text: String): Boolean {
        var depth = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '"' || c == '\'' || c == '`' -> i = skipQuoted(text, i, c)
                // A lua long bracket (`[[...]]`, `[==[...]==]`) is a string whose text is not code.
                c == '[' && i + 1 < text.length && (text[i + 1] == '[' || text[i + 1] == '=') -> i = skipLongBracket(text, i)
                c == '(' || c == '[' || c == '{' -> depth++
                c == ')' || c == ']' || c == '}' -> depth--
                depth == 0 && c.isWhitespace() -> return false
            }
            i++
        }
        return true
    }

    private fun isOperatorChar(c: Char): Boolean = c == '-' || c == '+' || c == '!' || c == '~' || c == '#'

    /** The index of the quote closing the literal opened at [start], backslash escapes skipped. */
    private fun skipQuoted(
        text: String,
        start: Int,
        quote: Char,
    ): Int {
        var i = start + 1
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i++
                quote -> return i
            }
            i++
        }
        return text.length
    }

    /** The index of the last character of the lua long bracket opened at [start] (`[[`, `[=[` ...), or [start] itself. */
    private fun skipLongBracket(
        text: String,
        start: Int,
    ): Int {
        var level = 0
        var i = start + 1
        while (i < text.length && text[i] == '=') {
            level++
            i++
        }
        if (i >= text.length || text[i] != '[') return start
        val close = "]" + "=".repeat(level) + "]"
        val end = text.indexOf(close, i + 1)
        return if (end < 0) text.length else end + close.length - 1
    }
}
