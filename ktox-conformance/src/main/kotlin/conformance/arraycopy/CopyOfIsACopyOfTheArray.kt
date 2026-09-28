package conformance.arraycopy.copyofisacopyofthearray

fun probe(): String {
    val x = intArrayOf(1, 2)
    val y = x.copyOf()
    x[0] = 9
    return "" + y[0] + "," + y.size
}
