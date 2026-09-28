package conformance.plusassign.plusassignonavalsetandmapchangestheonetheyhold

fun probe(): String {
    val s = mutableSetOf(1)
    val sAlias = s
    s += 2
    s += 1
    val m = mutableMapOf<String, Int>()
    val mAlias = m
    m += ("a" to 1)
    return "" + s.size + "|" + sAlias.size + "|" + m.size + "|" + mAlias.size + "|" + mAlias["a"]
}
