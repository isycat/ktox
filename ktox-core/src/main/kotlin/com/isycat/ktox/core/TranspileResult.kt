package com.isycat.ktox.core

/**
 * Result returned by a file transpiler's transpileWithMapping method.
 *
 * @param content     The generated source text.
 * @param mapping     Dense list of `(outputLine, sourceLine)` pairs with full
 *                    coverage: every output line from 1 to the last line is
 *                    present, obtained by forward-filling the sparse mapping
 *                    from the [TranspilerWriter].
 */
data class TranspileResult(
    val content: String,
    val mapping: List<Pair<Int, Int>>,
)
