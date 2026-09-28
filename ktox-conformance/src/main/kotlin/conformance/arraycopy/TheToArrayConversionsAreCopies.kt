package conformance.arraycopy.thetoarrayconversionsarecopies

fun probe(): String {
    val l = mutableListOf(1, 2)
    val a = l.toIntArray()
    val t = l.toTypedArray()
    val b = listOf(true, false).toBooleanArray()
    l[0] = 9
    return "" + a[0] + t[0] + a.size + t.size + "," + b[0]
}
