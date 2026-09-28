package conformance.arraycopy.sortedarrayandsortedarraydescendinganswernewsortedarrays

fun probe(): String {
    val x = intArrayOf(3, 1, 2)
    val s = x.sortedArray()
    val d = x.sortedArrayDescending()
    return "" + s[0] + s[2] + "," + d[0] + d[2] + "," + x[0]
}
