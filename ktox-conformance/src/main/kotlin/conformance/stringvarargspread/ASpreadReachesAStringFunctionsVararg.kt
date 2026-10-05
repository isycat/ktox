package conformance.stringvarargspread.aspreadreachesastringfunctionsvararg

// A text function's vararg takes a spread array's elements as its own - the delimiters a text splits at, the
// characters it trims - beside and in place of ones written out.
fun probe(): String {
    val seps = arrayOf(",", ";")
    val chars = charArrayOf('x', 'y')
    return listOf(
        "a,b;c".split(*seps),
        "a,b;c".split(*seps, limit = 2),
        "a-b_c".split('-', *charArrayOf('_')),
        "xxhiyy".trim(*chars),
        "xxhiyy".trimStart(*chars),
        "xxhiyy".trimEnd(*chars),
    ).joinToString("|")
}
