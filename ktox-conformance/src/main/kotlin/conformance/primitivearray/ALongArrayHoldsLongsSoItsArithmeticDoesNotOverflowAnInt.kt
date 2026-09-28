package conformance.primitivearray.alongarrayholdslongssoitsarithmeticdoesnotoverflowanint

fun probe(): String {
    val xs = longArrayOf(2L, 3L)
    return "" + (xs[0] * 2000000000) + "," + (xs[1] * 2000000000)
}
