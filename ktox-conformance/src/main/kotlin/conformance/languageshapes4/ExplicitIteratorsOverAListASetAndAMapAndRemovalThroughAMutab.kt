package conformance.languageshapes4.explicititeratorsoveralistasetandamapandremovalthroughamutab

fun probe(): String {
    val xs = mutableListOf(1, 2, 3, 4, 5, 6)
    val iter = xs.iterator()
    var seen = ""
    while (iter.hasNext()) {
        val v = iter.next()
        if (v % 2 == 0) iter.remove() else seen += v
    }
    val letters = setOf("a", "b", "c")
    val si = letters.iterator()
    var joined = ""
    while (si.hasNext()) joined += si.next()
    val m = mapOf("x" to 1, "y" to 2)
    val mi = m.iterator()
    var entries = ""
    while (mi.hasNext()) {
        val e = mi.next()
        entries += e.key + "=" + e.value + ";"
    }
    return seen + "|" + xs.joinToString(",") + "|" + joined + "|" + entries
}
