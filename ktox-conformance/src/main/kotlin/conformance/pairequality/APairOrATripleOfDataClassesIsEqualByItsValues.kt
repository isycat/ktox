package conformance.pairequality.apairoratripleofdataclassesisequalbyitsvalues

// A Pair and a Triple are equal when their values are, by each value's own equals: two data classes of the same values
// are equal, and so are the Pairs and Triples holding them, in a list, a set and a map too.
data class P(val x: Int)

fun probe(): String {
    val a = Pair(1, P(1))
    val b = 1 to P(1)
    val c = Triple("t", P(2), 3)
    val d = Triple("t", P(2), 3)
    return listOf(
        a == b,
        a.equals(b),
        a == (1 to P(2)),
        c == d,
        c.equals(d),
        listOf(a).contains(b),
        setOf(a, b).size,
        mapOf(a to "x")[b],
        listOf(c, d).distinct().size,
    ).joinToString(",")
}
