package conformance.arraycopy.sorteddescendingonalistanswersanewlist

fun probe(): String {
    val xs = listOf(3, 1, 2)
    val d = xs.sortedDescending()
    return "" + d[0] + d[1] + d[2] + "," + xs[0]
}
