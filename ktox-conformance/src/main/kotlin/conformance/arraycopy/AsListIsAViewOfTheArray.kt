package conformance.arraycopy.aslistisaviewofthearray

fun probe(): String {
    val x = intArrayOf(1, 2, 3)
    val l = x.asList()
    x[0] = 9
    return "" + l[0] + "," + l.size
}
